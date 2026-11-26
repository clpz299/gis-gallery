// 淹没分析模块状态编排
import { markRaw, reactive } from 'vue'
import { buildScenario } from '../data/scenario.js'
import {
  buildSyntheticTerrain,
  estimateWaterLevel,
  sampleTerrainGrid,
  simulateFlood
} from '../engine/floodModel.js'
import {
  buildRoadGraph,
  computeEvacuationZones,
  planEvacuationRoutes,
  planRouteAlternatives
} from '../engine/routePlanner.js'

// 场景基础设定
export const SCENE = Object.freeze({
  name: '西安 · 大雁塔片区',
  center: { lon: 108.9594, lat: 34.2196 },
  halfExtent: 1600, // 研究范围半边长（米）
  gridSize: 96, // 推演网格分辨率（格）
  tiltUrl: 'https://data.mars3d.cn/3dtiles/qx-dyt/tileset.json',
  terrainUrl:
    'https://elevation3d.arcgis.com/arcgis/rest/services/WorldElevation3D/Terrain3D/ImageServer'
})

// 重现期情景（设计降雨量，毫米）
export const RETURN_PERIODS = [
  { key: 'R5', label: '5 年一遇', rainfallMm: 26 },
  { key: 'R10', label: '10 年一遇', rainfallMm: 40 },
  { key: 'R20', label: '20 年一遇', rainfallMm: 52 },
  { key: 'R50', label: '50 年一遇', rainfallMm: 68 },
  { key: 'R100', label: '100 年一遇', rainfallMm: 86 }
]

export const floodStore = reactive({
  scene: { ...SCENE, center: { ...SCENE.center } },
  config: {
    rainfallMm: 40, // 设计降雨量
    autoWaterLevel: true, // 自动由降雨量推水位
    manualWaterLevel: 420, // 手动水位（关闭自动时生效）
    riskDepth: 0.5, // 风险评估水深（路径代价权重基准）
    blockDepth: 0.8, // 疏散通行阻断水深
    returnPeriod: 'R10' // 当前重现期情景
  },
  render: {
    showTilt: true,
    showFlood: true,
    showRoads: true,
    showShelters: true,
    showRoutes: true,
    showPoints: true,
    showZones: false, // 疏散分区
    showRain: true, // 雨幕 / 雷电特效
    flow: true, // 水面流向流场
    bloom: true // 后处理泛光
  },
  timeline: {
    active: false, // 是否启用时间轴演进（水位上涨）
    playing: false,
    progress: 0, // 0 → 1
    speed: 1
  },
  runtime: {
    loading: false,
    status: '待推演',
    error: '',
    terrainSource: '',
    viewerReady: false
  },
  data: {
    scenario: null,
    terrain: null,
    terrainProvider: null,
    waterLevel: null,
    flood: null,
    graph: null,
    routes: [],
    routeAlternatives: [], // 选中点的备选疏散方案
    zoneGrid: null, // 疏散分区栅格（Int16Array）
    zoneShelters: [],
    zones: [],
    comparison: [] // 重现期情景对比
  },
  picked: null, // 三维点选拾取结果
  selectedPointId: null,
  selectedAlternativeMode: null, // 当前对比选中的备选模式
  viewer: null
})

export function setViewer(viewer) {
  // Cesium 对象绝不能进入 Vue 响应式代理：对 Viewer / TerrainProvider 做深层 Proxy
  // 会破坏 TileAvailability 内部按引用比较的节点遍历（node !== stopNode），
  // 进而在地形瓦片加载时抛 “Cannot read properties of undefined (reading 'rectangles')”。
  floodStore.viewer = viewer ? markRaw(viewer) : null
  floodStore.runtime.viewerReady = Boolean(viewer)
}

export function setTerrainProvider(terrainProvider) {
  floodStore.data.terrainProvider = terrainProvider ? markRaw(terrainProvider) : null
}

export function setSceneCenter(center) {
  if (!center || !Number.isFinite(center.lon) || !Number.isFinite(center.lat)) return
  floodStore.scene.center = { lon: center.lon, lat: center.lat }
}

export function ensureScenario() {
  if (floodStore.data.scenario) return floodStore.data.scenario
  const scenario = buildScenario({
    center: floodStore.scene.center,
    halfExtent: floodStore.scene.halfExtent
  })
  floodStore.data.scenario = scenario
  return scenario
}

export function selectedPoint() {
  const points = floodStore.data.flood?.points || []
  return points.find((p) => p.id === floodStore.selectedPointId) || null
}

export function selectedRoute() {
  const routes = floodStore.data.routes || []
  return routes.find((r) => r.pointId === floodStore.selectedPointId) || null
}

// 依据当前选中点与图，重算三种备选疏散方案
function refreshAlternatives() {
  const graph = floodStore.data.graph
  const point = selectedPoint()
  if (!graph || !point) {
    floodStore.data.routeAlternatives = []
    return
  }
  floodStore.data.routeAlternatives = planRouteAlternatives({
    graph,
    point,
    riskDepth: floodStore.config.riskDepth,
    blockDepth: floodStore.config.blockDepth
  })
}

export function selectPoint(id) {
  floodStore.selectedPointId = id
  floodStore.selectedAlternativeMode = null
  refreshAlternatives()
}

// 切换对比的备选方案（再次点击同一模式则取消）
export function setAlternativeMode(mode) {
  floodStore.selectedAlternativeMode = floodStore.selectedAlternativeMode === mode ? null : mode
}

// 疏散分区：基于当前路网与阻断情况计算责任区栅格
export function computeZones() {
  const graph = floodStore.data.graph
  const scenario = floodStore.data.scenario
  if (!graph || !scenario) return
  const size = floodStore.scene.gridSize
  const res = computeEvacuationZones({ graph, bbox: scenario.bbox, size })
  floodStore.data.zoneGrid = res.zoneGrid
  floodStore.data.zoneShelters = res.shelters
  floodStore.data.zones = res.zones
}

export function setRender(key, value) {
  if (!(key in floodStore.render)) return
  floodStore.render[key] = value
  if (key === 'showZones' && value) computeZones()
}

// —— 水位解析 ——
function resolvePeakLevel(terrain) {
  if (!floodStore.config.autoWaterLevel) {
    const manual = Number(floodStore.config.manualWaterLevel)
    return Number.isFinite(manual) ? manual : terrain.min
  }
  const { waterLevel } = estimateWaterLevel({
    heights: terrain.heights,
    rainfallMm: floodStore.config.rainfallMm,
    maxRiseRatio: 0.4
  })
  return waterLevel
}

// 时间轴启用时，水位由最低（不淹没）到峰值线性演进
function resolveWaterLevel(terrain) {
  const peak = resolvePeakLevel(terrain)
  if (!floodStore.timeline.active) return peak
  const low = terrain.min
  const t = Math.min(1, Math.max(0, floodStore.timeline.progress))
  return low + (peak - low) * t
}

// 基于已采样地形重新推演：水位 → 淹没 → 疏散路径（不重复采样地形，可交互调参）
export function refreshSimulation() {
  const terrain = floodStore.data.terrain
  const scenario = floodStore.data.scenario
  if (!terrain || !scenario) return
  const { config } = floodStore
  const size = floodStore.scene.gridSize

  const waterLevel = resolveWaterLevel(terrain)
  floodStore.data.waterLevel = waterLevel
  const flood = simulateFlood({ heights: terrain.heights, size, bbox: scenario.bbox, waterLevel })
  floodStore.data.flood = flood

  const ids = flood.points.map((p) => p.id)
  if (!ids.includes(floodStore.selectedPointId)) {
    floodStore.selectedPointId = ids[0] ?? null
    floodStore.selectedAlternativeMode = null
  }

  const graph = buildRoadGraph({
    roads: scenario.roads,
    shelters: scenario.shelters,
    depth: flood.depth,
    size,
    bbox: scenario.bbox,
    blockDepth: config.blockDepth
  })
  floodStore.data.graph = graph
  floodStore.data.routes = planEvacuationRoutes({
    graph,
    points: flood.points,
    riskDepth: config.riskDepth,
    blockDepth: config.blockDepth,
    limit: 8
  })
  refreshAlternatives()

  if (floodStore.render.showZones) computeZones()
}

export function setRainfallMm(value) {
  floodStore.config.rainfallMm = Math.max(0, Number(value) || 0)
  if (floodStore.config.autoWaterLevel) refreshSimulation()
}

export function setManualWaterLevel(value) {
  floodStore.config.manualWaterLevel = Number(value)
  if (!floodStore.config.autoWaterLevel) refreshSimulation()
}

export function setAutoWaterLevel(value) {
  floodStore.config.autoWaterLevel = Boolean(value)
  refreshSimulation()
}

export function setRiskDepth(value) {
  floodStore.config.riskDepth = Math.max(0.05, Number(value) || 0.05)
  refreshSimulation()
}

export function setBlockDepth(value) {
  floodStore.config.blockDepth = Math.max(0.05, Number(value) || 0.05)
  refreshSimulation()
}

// 切换重现期情景：同步设计降雨量并重推演
export function setReturnPeriod(key) {
  const rp = RETURN_PERIODS.find((r) => r.key === key)
  if (!rp) return
  floodStore.config.returnPeriod = rp.key
  floodStore.config.rainfallMm = rp.rainfallMm
  floodStore.config.autoWaterLevel = true
  refreshSimulation()
}

// 重现期情景对比：用同一地形快速推演各重现期的淹没指标
export function refreshComparison() {
  const terrain = floodStore.data.terrain
  const scenario = floodStore.data.scenario
  if (!terrain || !scenario) {
    floodStore.data.comparison = []
    return
  }
  const size = floodStore.scene.gridSize
  floodStore.data.comparison = RETURN_PERIODS.map((rp) => {
    const { waterLevel } = estimateWaterLevel({
      heights: terrain.heights,
      rainfallMm: rp.rainfallMm,
      maxRiseRatio: 0.4
    })
    const flood = simulateFlood({ heights: terrain.heights, size, bbox: scenario.bbox, waterLevel })
    return {
      key: rp.key,
      label: rp.label,
      rainfallMm: rp.rainfallMm,
      waterLevel: Number(waterLevel.toFixed(2)),
      areaHa: flood.stats.inundationAreaHa,
      maxDepth: flood.stats.maxDepth,
      pondCount: flood.stats.pondCount
    }
  })
}

// —— 时间轴演进（水位上涨动画） ——
let timelineRaf = null
let timelineLastTs = 0
let timelineLastRefresh = 0

function applyTimelineFrame(force) {
  const now = typeof performance !== 'undefined' ? performance.now() : Date.now()
  if (force || now - timelineLastRefresh >= 90) {
    timelineLastRefresh = now
    refreshSimulation()
  }
}

function timelineTick(ts) {
  timelineRaf = null
  if (!floodStore.timeline.playing) return
  const dt = timelineLastTs ? Math.min(0.1, (ts - timelineLastTs) / 1000) : 0
  timelineLastTs = ts
  const duration = 12 / Math.max(0.25, floodStore.timeline.speed)
  let p = floodStore.timeline.progress + dt / duration
  let done = false
  if (p >= 1) {
    p = 1
    done = true
  }
  floodStore.timeline.progress = p
  applyTimelineFrame(done)
  if (done) {
    floodStore.timeline.playing = false
    return
  }
  timelineRaf = requestAnimationFrame(timelineTick)
}

function stopTimelineRaf() {
  if (timelineRaf) {
    cancelAnimationFrame(timelineRaf)
    timelineRaf = null
  }
}

export function setTimelineActive(value) {
  floodStore.timeline.active = Boolean(value)
  if (!floodStore.timeline.active) {
    floodStore.timeline.playing = false
    stopTimelineRaf()
  }
  refreshSimulation()
}

export function setTimelineProgress(value) {
  floodStore.timeline.progress = Math.min(1, Math.max(0, Number(value) || 0))
  applyTimelineFrame(true)
}

export function setTimelineSpeed(value) {
  floodStore.timeline.speed = Math.max(0.25, Math.min(4, Number(value) || 1))
}

export function toggleTimelinePlay() {
  if (!floodStore.timeline.active) {
    floodStore.timeline.active = true
    floodStore.timeline.progress = 0
  }
  floodStore.timeline.playing = !floodStore.timeline.playing
  if (floodStore.timeline.playing) {
    if (floodStore.timeline.progress >= 1) floodStore.timeline.progress = 0
    timelineLastTs = 0
    if (!timelineRaf) timelineRaf = requestAnimationFrame(timelineTick)
  } else {
    stopTimelineRaf()
  }
  refreshSimulation()
}

// 三维点选拾取结果
export function setPicked(picked) {
  floodStore.picked = picked || null
}

// 完整流程：地形采样（一次）→ 淹没推演 → 疏散路径规划 → 情景对比
export async function runAnalysis() {
  const { scene } = floodStore
  floodStore.runtime.loading = true
  floodStore.runtime.error = ''
  floodStore.runtime.status = '开源地形采样中…'
  try {
    const scenario = ensureScenario()
    const size = scene.gridSize

    let terrain = null
    const provider = floodStore.data.terrainProvider
    if (provider) {
      try {
        const sampled = await sampleTerrainGrid({ terrainProvider: provider, bbox: scenario.bbox, size })
        terrain = { ...sampled, source: 'terrain' }
      } catch (e) {
        terrain = null
      }
    }
    if (!terrain) {
      terrain = { ...buildSyntheticTerrain({ size }), source: 'synthetic' }
    }
    floodStore.data.terrain = terrain
    floodStore.runtime.terrainSource = terrain.source

    floodStore.runtime.status = '淹没范围推演中…'
    refreshSimulation()
    floodStore.runtime.status = '生成情景对比…'
    refreshComparison()
    floodStore.runtime.status = '推演完成'
  } catch (e) {
    floodStore.runtime.error = String(e?.message || e)
    floodStore.runtime.status = '推演失败'
  } finally {
    floodStore.runtime.loading = false
  }
}
