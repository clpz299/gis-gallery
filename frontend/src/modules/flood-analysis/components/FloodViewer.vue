<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  ArcGISTiledElevationTerrainProvider,
  CallbackProperty,
  Cartesian2,
  Cartesian3,
  Cartographic,
  Cesium3DTileset,
  Color,
  ColorGeometryInstanceAttribute,
  ConstantProperty,
  CustomDataSource,
  Event,
  GeometryInstance,
  GroundPrimitive,
  HeightReference,
  ImageryLayer,
  LabelStyle,
  Math as CesiumMath,
  Material,
  PerInstanceColorAppearance,
  PolylineDashMaterialProperty,
  PolylineGlowMaterialProperty,
  Primitive,
  Property,
  Rectangle,
  RectangleGeometry,
  ScreenSpaceEventHandler,
  ScreenSpaceEventType,
  UrlTemplateImageryProvider,
  VerticalOrigin,
  Viewer
} from 'cesium'
import {
  ensureScenario,
  floodStore,
  selectPoint,
  setPicked,
  setSceneCenter,
  setTerrainProvider,
  setViewer
} from '../state/floodStore.js'
import {
  bilinear,
  cellCenterLonLat,
  haversineMeters,
  lonLatToUnit,
  metersPerDegLon
} from '../utils/geo.js'
import { depthRgb, severityOf } from '../utils/palette.js'

const emit = defineEmits(['ready'])

const containerRef = ref(null)
const rainRef = ref(null)

let viewer = null
let tileset = null
let floodPrimitive = null
let zonePrimitive = null
let roadsDs = null
let shelterDs = null
let pointDs = null
let routeDs = null
let flowDs = null
let pickDs = null
let bloomStage = null
let clickHandler = null
let flownToFloodCenter = false
let tiltFailedTiles = 0
const TILT_FAILURE_LIMIT = 8

// 疏散分区配色（按避难场所序号循环）
const ZONE_COLORS = ['#f97316', '#22d3ee', '#a3e635', '#e879f9', '#facc15', '#38bdf8']

// —— 程序化生成路径素材（canvas 纹理，无需外部资源） ——
let arrowTextureCache = null
let ringTextureCache = null
let dotTextureCache = null

// 方向箭头纹理：一个指向 +s 方向的雪佛龙，两侧留透明留白以便平铺
function arrowTexture() {
  if (arrowTextureCache) return arrowTextureCache
  const w = 64
  const h = 32
  const canvas = document.createElement('canvas')
  canvas.width = w
  canvas.height = h
  const ctx = canvas.getContext('2d')
  ctx.clearRect(0, 0, w, h)
  ctx.lineCap = 'round'
  ctx.lineJoin = 'round'
  const chevron = (lineWidth, style, blur) => {
    ctx.beginPath()
    ctx.moveTo(20, 26)
    ctx.lineTo(46, 16)
    ctx.lineTo(20, 6)
    ctx.lineWidth = lineWidth
    ctx.strokeStyle = style
    ctx.shadowColor = '#ffffff'
    ctx.shadowBlur = blur
    ctx.stroke()
  }
  chevron(11, 'rgba(255,255,255,0.30)', 12)
  chevron(5, 'rgba(255,255,255,1)', 7)
  arrowTextureCache = canvas.toDataURL()
  return arrowTextureCache
}

// 脉冲光环纹理：中心透空的发光圆环
function ringTexture() {
  if (ringTextureCache) return ringTextureCache
  const s = 128
  const canvas = document.createElement('canvas')
  canvas.width = s
  canvas.height = s
  const ctx = canvas.getContext('2d')
  ctx.clearRect(0, 0, s, s)
  ctx.strokeStyle = 'rgba(255,255,255,1)'
  ctx.lineWidth = 8
  ctx.shadowColor = '#ffffff'
  ctx.shadowBlur = 18
  ctx.beginPath()
  ctx.arc(s / 2, s / 2, s / 2 - 20, 0, Math.PI * 2)
  ctx.stroke()
  ringTextureCache = canvas.toDataURL()
  return ringTextureCache
}

// 柔和光点纹理：用于水面流向流场粒子
function dotTexture() {
  if (dotTextureCache) return dotTextureCache
  const s = 64
  const canvas = document.createElement('canvas')
  canvas.width = s
  canvas.height = s
  const ctx = canvas.getContext('2d')
  const g = ctx.createRadialGradient(s / 2, s / 2, 0, s / 2, s / 2, s / 2)
  g.addColorStop(0, 'rgba(255,255,255,1)')
  g.addColorStop(0.4, 'rgba(186,230,253,0.7)')
  g.addColorStop(1, 'rgba(56,189,248,0)')
  ctx.fillStyle = g
  ctx.fillRect(0, 0, s, s)
  dotTextureCache = canvas.toDataURL()
  return dotTextureCache
}

// 流光箭头材质：沿路径循环流动的箭头/流光
let trailMaterialReady = false
class PolylineTrailMaterialProperty {
  constructor(options = {}) {
    this._definitionChanged = new Event()
    this._color = new ConstantProperty(options.color ?? Color.WHITE)
    this._image = options.image
    this._repeat = options.repeat ?? 20
    this._duration = options.duration ?? 3200
    this._start = typeof performance !== 'undefined' ? performance.now() : Date.now()
  }

  get isConstant() {
    return false
  }

  get definitionChanged() {
    return this._definitionChanged
  }

  getType() {
    return 'PolylineTrail'
  }

  getValue(time, result) {
    const out = result ?? {}
    out.color = Property.getValueOrClonedDefault(this._color, time, Color.WHITE, out.color)
    out.image = this._image
    out.repeat = this._repeat
    const now = typeof performance !== 'undefined' ? performance.now() : Date.now()
    out.time = ((now - this._start) % this._duration) / this._duration
    return out
  }

  equals(other) {
    return (
      this === other ||
      (other instanceof PolylineTrailMaterialProperty &&
        Property.equals(this._color, other._color) &&
        this._image === other._image &&
        this._repeat === other._repeat &&
        this._duration === other._duration)
    )
  }
}

function ensureTrailMaterial() {
  if (trailMaterialReady) return
  trailMaterialReady = true
  const fabric = {
    type: 'PolylineTrail',
    uniforms: {
      color: new Color(1, 1, 1, 0.9),
      image: arrowTexture(),
      repeat: 20,
      time: 0
    },
    source: `
      czm_material czm_getMaterial(czm_materialInput materialInput) {
        czm_material material = czm_getDefaultMaterial(materialInput);
        vec2 st = materialInput.st;
        vec4 colorImage = texture(image, vec2(fract(st.s * repeat - time), st.t));
        material.alpha = colorImage.a * color.a;
        material.diffuse = colorImage.rgb * color.rgb;
        return material;
      }
    `
  }
  Material.PolylineTrailType = 'PolylineTrail'
  // 注册自定义材质类型，供 MaterialProperty 按类型名引用
  Material._materialCache.addMaterial('PolylineTrail', {
    fabric,
    translucent: () => true
  })
}

// 脉冲光环 billboard：不断放大并淡出
function pulsingRing(image, cssColor, period = 2200) {
  const start = typeof performance !== 'undefined' ? performance.now() : Date.now()
  const phase = () => {
    const now = typeof performance !== 'undefined' ? performance.now() : Date.now()
    return (((now - start) % period) + period) % period / period
  }
  return {
    image,
    scale: new CallbackProperty(() => 0.55 + phase() * 1.2, false),
    color: new CallbackProperty(() => Color.fromCssColorString(cssColor).withAlpha((1 - phase()) * 0.85), false),
    verticalOrigin: VerticalOrigin.CENTER,
    disableDepthTestDistance: Number.POSITIVE_INFINITY
  }
}

// 依据地形高程 + 淹没水位计算路径贴地高度，保证既高于地面又高于水面
function routeHeightArray(coords, offset) {
  const terrain = floodStore.data.terrain
  const scenario = floodStore.data.scenario
  const size = floodStore.scene.gridSize
  const wl = Number(floodStore.data.waterLevel)
  const base = Number.isFinite(wl) ? wl : 0
  return coords.map(([lon, lat]) => {
    let h = base
    if (terrain && scenario) {
      const [u, v] = lonLatToUnit(scenario.bbox, lon, lat)
      const th = bilinear(terrain.heights, size, u, v)
      if (Number.isFinite(th)) h = Math.max(h, th)
    }
    return h + offset
  })
}

function gridDepth(lon, lat) {
  const flood = floodStore.data.flood
  const scenario = floodStore.data.scenario
  if (!flood || !scenario) return 0
  const size = floodStore.scene.gridSize
  const [u, v] = lonLatToUnit(scenario.bbox, lon, lat)
  const d = bilinear(flood.depth, size, u, v)
  return Number.isFinite(d) && d > 0 ? d : 0
}

function pathDepth(a, b) {
  const mid = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2]
  return Math.max(
    gridDepth(a[0], a[1]),
    gridDepth(b[0], b[1]),
    gridDepth(mid[0], mid[1])
  )
}

// 逐行游程扫描：连续淹没格合并为一条矩形，减少图元数量
function collectFloodRuns(flood, size) {
  const { label, depth } = flood
  const runs = []
  for (let r = 0; r < size; r += 1) {
    let c = 0
    while (c < size) {
      if (label[r * size + c] === -1) {
        c += 1
        continue
      }
      let c1 = c
      let sum = 0
      let count = 0
      while (c1 < size && label[r * size + c1] !== -1) {
        sum += depth[r * size + c1]
        count += 1
        c1 += 1
      }
      runs.push({ r, c0: c, c1: c1 - 1, depth: sum / count })
      c = c1
    }
  }
  return runs
}

function removeFloodPrimitive() {
  if (floodPrimitive && viewer) viewer.scene.primitives.remove(floodPrimitive)
  floodPrimitive = null
}

function buildFloodSurface() {
  if (!viewer) return
  removeFloodPrimitive()
  const flood = floodStore.data.flood
  const scenario = floodStore.data.scenario
  const waterLevel = floodStore.data.waterLevel
  if (!flood || !scenario || !Number.isFinite(waterLevel)) return

  const size = floodStore.scene.gridSize
  const runs = collectFloodRuns(flood, size)
  if (!runs.length) return

  const { bbox } = scenario
  const cellLon = (bbox.east - bbox.west) / size
  const cellLat = (bbox.north - bbox.south) / size

  const instances = runs.map((run, i) => {
    const west = bbox.west + run.c0 * cellLon
    const east = bbox.west + (run.c1 + 1) * cellLon
    const south = bbox.south + run.r * cellLat
    const north = bbox.south + (run.r + 1) * cellLat
    const [r, g, b] = depthRgb(run.depth)
    return new GeometryInstance({
      id: `flood-run-${i}`,
      geometry: new RectangleGeometry({
        rectangle: Rectangle.fromDegrees(west, south, east, north),
        height: waterLevel,
        vertexFormat: PerInstanceColorAppearance.VERTEX_FORMAT
      }),
      attributes: {
        color: ColorGeometryInstanceAttribute.fromColor(
          new Color(r / 255, g / 255, b / 255, 0.78)
        )
      }
    })
  })

  floodPrimitive = new Primitive({
    geometryInstances: instances,
    appearance: new PerInstanceColorAppearance({ translucent: true, closed: false, flat: true }),
    asynchronous: true,
    allowPicking: false
  })
  floodPrimitive.show = floodStore.render.showFlood
  viewer.scene.primitives.add(floodPrimitive)
}

// —— 疏散分区图层（责任区栅格，贴合地形） ——
function removeZones() {
  if (zonePrimitive && viewer) viewer.scene.groundPrimitives.remove(zonePrimitive)
  zonePrimitive = null
}

function buildZones() {
  if (!viewer) return
  removeZones()
  const zoneGrid = floodStore.data.zoneGrid
  const scenario = floodStore.data.scenario
  if (!zoneGrid || !scenario) return
  const size = floodStore.scene.gridSize
  const { bbox } = scenario
  const cellLon = (bbox.east - bbox.west) / size
  const cellLat = (bbox.north - bbox.south) / size

  const instances = []
  let k = 0
  for (let r = 0; r < size; r += 1) {
    let c = 0
    while (c < size) {
      const z = zoneGrid[r * size + c]
      if (z < 0) {
        c += 1
        continue
      }
      let c1 = c
      while (c1 < size && zoneGrid[r * size + c1] === z) c1 += 1
      const west = bbox.west + c * cellLon
      const east = bbox.west + c1 * cellLon
      const south = bbox.south + r * cellLat
      const north = bbox.south + (r + 1) * cellLat
      const col = Color.fromCssColorString(ZONE_COLORS[z % ZONE_COLORS.length]).withAlpha(0.3)
      instances.push(
        new GeometryInstance({
          id: `zone-${k}`,
          geometry: new RectangleGeometry({
            rectangle: Rectangle.fromDegrees(west, south, east, north),
            vertexFormat: PerInstanceColorAppearance.VERTEX_FORMAT
          }),
          attributes: { color: ColorGeometryInstanceAttribute.fromColor(col) }
        })
      )
      k += 1
      c = c1
    }
  }
  if (!instances.length) return
  zonePrimitive = new GroundPrimitive({
    geometryInstances: instances,
    appearance: new PerInstanceColorAppearance({ flat: true, translucent: true, closed: false }),
    asynchronous: true
  })
  zonePrimitive.show = floodStore.render.showZones
  viewer.scene.groundPrimitives.add(zonePrimitive)
}

// —— 水面流向流场（依据地形梯度漂移的粒子 + 扩散波纹） ——
let flowParticles = []
let flowCells = []
let flowRaf = null
let flowLastTs = 0

function collectFlowCells() {
  const flood = floodStore.data.flood
  const terrain = floodStore.data.terrain
  const scenario = floodStore.data.scenario
  const size = floodStore.scene.gridSize
  const cells = []
  if (!flood || !scenario) return cells
  const { label } = flood
  for (let r = 0; r < size; r += 1) {
    for (let c = 0; c < size; c += 1) {
      if (label[r * size + c] === -1) continue
      let dirE
      let dirN
      let ok = false
      if (terrain) {
        const hL = terrain.heights[r * size + Math.max(0, c - 1)]
        const hR = terrain.heights[r * size + Math.min(size - 1, c + 1)]
        const hD = terrain.heights[Math.max(0, r - 1) * size + c]
        const hU = terrain.heights[Math.min(size - 1, r + 1) * size + c]
        dirE = hL - hR
        dirN = hD - hU
        ok = Math.abs(dirE) + Math.abs(dirN) > 1e-6
      }
      if (!ok) {
        const a = Math.random() * Math.PI * 2
        dirE = Math.cos(a)
        dirN = Math.sin(a)
      }
      const len = Math.hypot(dirE, dirN) || 1
      const [lon, lat] = cellCenterLonLat(scenario.bbox, size, r, c)
      cells.push({ lon, lat, dirE: dirE / len, dirN: dirN / len })
    }
  }
  return cells
}

function respawnParticle(p) {
  if (!flowCells.length) {
    p.active = false
    return
  }
  const cell = flowCells[(Math.random() * flowCells.length) | 0]
  p.lon = cell.lon
  p.lat = cell.lat
  p.dirE = cell.dirE
  p.dirN = cell.dirN
  p.life = 2 + Math.random() * 4
  p.active = true
}

function createFlowEntities() {
  if (!flowDs) return
  flowDs.entities.removeAll()
  const image = dotTexture()
  const COUNT = Math.min(320, Math.max(60, Math.round(flowCells.length / 2.5)))
  for (let i = 0; i < COUNT; i += 1) {
    const p = { lon: 0, lat: 0, dirE: 0, dirN: 0, life: 0, active: false }
    respawnParticle(p)
    if (!p.active) continue
    p.life = Math.random() * 6
    flowParticles.push(p)
    flowDs.entities.add({
      id: `flow-${i}`,
      position: new CallbackProperty(() => {
        const wl = Number(floodStore.data.waterLevel) || 0
        return Cartesian3.fromDegrees(p.lon, p.lat, wl + 0.7)
      }, false),
      billboard: {
        image,
        scale: 0.32,
        color: Color.fromCssColorString('#e0f2fe').withAlpha(0.9),
        disableDepthTestDistance: Number.POSITIVE_INFINITY
      }
    })
  }
  // 水面波纹：在积水区随机布设扩散光环
  const rippleCount = Math.min(24, Math.max(6, Math.round(flowCells.length / 28)))
  for (let i = 0; i < rippleCount; i += 1) {
    const cell = flowCells[(Math.random() * flowCells.length) | 0]
    flowDs.entities.add({
      id: `ripple-${i}`,
      position: new CallbackProperty(() => {
        const wl = Number(floodStore.data.waterLevel) || 0
        return Cartesian3.fromDegrees(cell.lon, cell.lat, wl + 0.5)
      }, false),
      billboard: { ...pulsingRing(ringTexture(), '#7dd3fc', 2600 + i * 140) }
    })
  }
}

function startFlow() {
  if (flowRaf || !flowParticles.length) return
  flowLastTs = 0
  flowRaf = requestAnimationFrame(stepFlow)
}

function stopFlow() {
  if (flowRaf) {
    cancelAnimationFrame(flowRaf)
    flowRaf = null
  }
}

function stepFlow(ts) {
  flowRaf = null
  if (!flowParticles.length) return
  const dt = flowLastTs ? Math.min(0.06, (ts - flowLastTs) / 1000) : 0.016
  flowLastTs = ts
  const mLon = metersPerDegLon(floodStore.scene.center.lat) || 1
  const mLat = 111320
  const FLOW_MPS = 1.6
  for (const p of flowParticles) {
    p.life -= dt
    const step = FLOW_MPS * dt
    p.lon += (p.dirE * step) / mLon
    p.lat += (p.dirN * step) / mLat
    const d = gridDepth(p.lon, p.lat)
    if (p.life <= 0 || d <= 0.02) respawnParticle(p)
  }
  flowRaf = requestAnimationFrame(stepFlow)
}

function updateFlowField() {
  flowCells = collectFlowCells()
  if (flowDs && flowDs.entities.values.length === 0 && flowCells.length) createFlowEntities()
  if (flowDs) flowDs.show = floodStore.render.flow
  if (floodStore.render.flow) startFlow()
  else stopFlow()
}

// —— 雨幕 + 雷电（canvas 叠加层） ——
let rainDrops = []
let rainRaf = null
let rainLastTs = 0
let rainFlash = 0
let rainNextStrike = 0

function resizeRain() {
  const canvas = rainRef.value
  if (!canvas) return
  const rect = canvas.getBoundingClientRect()
  const dpr = Math.min(2, window.devicePixelRatio || 1)
  canvas.width = Math.max(1, Math.floor(rect.width * dpr))
  canvas.height = Math.max(1, Math.floor(rect.height * dpr))
}

function seedRain() {
  const canvas = rainRef.value
  const w = canvas?.width || 1200
  const h = canvas?.height || 800
  const count = Math.min(320, Math.max(120, Math.round(w / 5)))
  rainDrops = Array.from({ length: count }, () => ({
    x: Math.random() * w,
    y: Math.random() * h,
    len: 14 + Math.random() * 30,
    speed: 900 + Math.random() * 900,
    alpha: 0.14 + Math.random() * 0.3
  }))
}

function stepRain(ts) {
  rainRaf = null
  const canvas = rainRef.value
  if (!canvas) return
  const ctx = canvas.getContext('2d')
  const w = canvas.width
  const h = canvas.height
  const dt = rainLastTs ? Math.min(0.05, (ts - rainLastTs) / 1000) : 0.016
  rainLastTs = ts

  ctx.clearRect(0, 0, w, h)

  // 雷电闪光
  if (ts > rainNextStrike) {
    rainNextStrike = ts + 5000 + Math.random() * 9000
    rainFlash = 0.5 + Math.random() * 0.3
  }
  if (rainFlash > 0) {
    ctx.fillStyle = `rgba(214, 236, 255, ${rainFlash})`
    ctx.fillRect(0, 0, w, h)
    rainFlash = Math.max(0, rainFlash - dt * 2.6)
  }

  ctx.lineWidth = 1.3
  ctx.strokeStyle = 'rgba(186, 230, 253, 0.6)'
  ctx.beginPath()
  const slant = 0.18
  for (const d of rainDrops) {
    d.y += d.speed * dt
    d.x += d.speed * slant * dt
    if (d.y > h) {
      d.y = -d.len
      d.x = Math.random() * w
    }
    if (d.x > w) d.x -= w
    ctx.globalAlpha = d.alpha
    ctx.moveTo(d.x, d.y)
    ctx.lineTo(d.x - d.len * slant, d.y + d.len)
  }
  ctx.stroke()
  ctx.globalAlpha = 1

  rainRaf = requestAnimationFrame(stepRain)
}

function startRain() {
  if (rainRaf) return
  rainLastTs = 0
  rainNextStrike = 0
  // 等待 v-show 应用后再读取尺寸，避免 canvas 停留在 1×1
  rainRaf = requestAnimationFrame((ts) => {
    rainRaf = null
    resizeRain()
    seedRain()
    stepRain(ts)
  })
}

function stopRain() {
  if (rainRaf) {
    cancelAnimationFrame(rainRaf)
    rainRaf = null
  }
  const canvas = rainRef.value
  if (canvas) {
    const ctx = canvas.getContext('2d')
    ctx.clearRect(0, 0, canvas.width, canvas.height)
  }
}

function onWindowResize() {
  if (floodStore.render.showRain) {
    resizeRain()
    seedRain()
  }
}

// —— 后处理泛光 ——
// Cesium 场景内置了名为 czm_bloom 的泛光复合阶段（默认关闭），
// 直接复用它可以避免 createBloomStage() 造成的重名冲突。
function setupBloom() {
  bloomStage = viewer.scene.postProcessStages.bloom
  if (!bloomStage) return
  bloomStage.enabled = floodStore.render.bloom
  try {
    if (bloomStage.uniforms) {
      bloomStage.uniforms.contrast = 128
      bloomStage.uniforms.brightness = -0.3
      bloomStage.uniforms.delta = 1.0
      bloomStage.uniforms.sigma = 2.5
      bloomStage.uniforms.stepSize = 1.5
    }
  } catch (e) {
    // 部分版本不支持直接改写 composite uniforms，忽略即可
  }
}

// —— 三维点选拾取 ——
function updatePickMarker() {
  if (!pickDs) return
  pickDs.entities.removeAll()
  const p = floodStore.picked
  if (!p) return
  pickDs.entities.add({
    id: 'picked',
    position: Cartesian3.fromDegrees(p.lon, p.lat, 0),
    point: {
      pixelSize: 12,
      color: Color.fromCssColorString('#f472b6'),
      outlineColor: Color.WHITE,
      outlineWidth: 2,
      heightReference: HeightReference.CLAMP_TO_GROUND,
      disableDepthTestDistance: Number.POSITIVE_INFINITY
    },
    label: {
      text: `拾取 ${Number(p.depth).toFixed(2)} m`,
      font: '600 12px "PingFang SC", sans-serif',
      fillColor: Color.fromCssColorString('#fce7f3'),
      outlineColor: Color.fromCssColorString('#500724'),
      outlineWidth: 3,
      style: LabelStyle.FILL_AND_OUTLINE,
      verticalOrigin: VerticalOrigin.BOTTOM,
      pixelOffset: new Cartesian2(0, -16),
      disableDepthTestDistance: Number.POSITIVE_INFINITY
    }
  })
}

function handleClick(movement) {
  const picked = viewer.scene.pick(movement.position)
  const entity = picked && picked.id
  if (entity && typeof entity.id === 'string' && entity.id.startsWith('fp-')) {
    selectPoint(entity.id)
    return
  }
  const ray = viewer.camera.getPickRay(movement.position)
  const cartesian = ray ? viewer.scene.globe.pick(ray, viewer.scene) : null
  if (!cartesian) return
  const carto = Cartographic.fromCartesian(cartesian)
  const lon = CesiumMath.toDegrees(carto.longitude)
  const lat = CesiumMath.toDegrees(carto.latitude)
  setPicked({
    lon,
    lat,
    depth: Number(gridDepth(lon, lat).toFixed(2)),
    terrain: Number(carto.height.toFixed(1))
  })
}

function setupPicking() {
  clickHandler = new ScreenSpaceEventHandler(viewer.scene.canvas)
  clickHandler.setInputAction(handleClick, ScreenSpaceEventType.LEFT_CLICK)
}

function createLayerSources() {
  roadsDs = new CustomDataSource('flood-roads')
  shelterDs = new CustomDataSource('flood-shelters')
  pointDs = new CustomDataSource('flood-points')
  routeDs = new CustomDataSource('flood-routes')
  flowDs = new CustomDataSource('flood-flow')
  pickDs = new CustomDataSource('flood-pick')
  viewer.dataSources.add(roadsDs)
  viewer.dataSources.add(shelterDs)
  viewer.dataSources.add(pointDs)
  viewer.dataSources.add(routeDs)
  viewer.dataSources.add(flowDs)
  viewer.dataSources.add(pickDs)
  roadsDs.show = floodStore.render.showRoads
  shelterDs.show = floodStore.render.showShelters
  pointDs.show = floodStore.render.showPoints
  routeDs.show = floodStore.render.showRoutes
  flowDs.show = floodStore.render.flow
}

function buildRoads() {
  if (!roadsDs) return
  roadsDs.entities.removeAll()
  const scenario = floodStore.data.scenario
  if (!scenario) return
  const { blockDepth, riskDepth } = floodStore.config
  for (const road of scenario.roads) {
    for (let i = 0; i < road.coords.length - 1; i += 1) {
      const a = road.coords[i]
      const b = road.coords[i + 1]
      const depth = pathDepth(a, b)
      const blocked = depth > blockDepth
      const risky = depth > riskDepth
      const css = blocked ? '#ef4444' : risky ? '#f59e0b' : '#38bdf8'
      roadsDs.entities.add({
        id: `${road.id}-${i}`,
        polyline: {
          positions: Cartesian3.fromDegreesArray([a[0], a[1], b[0], b[1]]),
          clampToGround: true,
          width: blocked ? 5.5 : 3,
          material: new PolylineGlowMaterialProperty({
            glowPower: 0.16,
            color: Color.fromCssColorString(css).withAlpha(0.92)
          })
        }
      })
    }
  }
}

function buildShelters() {
  if (!shelterDs) return
  shelterDs.entities.removeAll()
  const scenario = floodStore.data.scenario
  if (!scenario) return
  for (const s of scenario.shelters) {
    shelterDs.entities.add({
      id: s.id,
      position: Cartesian3.fromDegrees(s.lon, s.lat, 0),
      point: {
        pixelSize: 12,
        color: Color.fromCssColorString('#22c55e'),
        outlineColor: Color.WHITE,
        outlineWidth: 2,
        heightReference: HeightReference.CLAMP_TO_GROUND,
        disableDepthTestDistance: Number.POSITIVE_INFINITY
      },
      label: {
        text: s.name,
        font: '600 12px "PingFang SC", sans-serif',
        fillColor: Color.fromCssColorString('#dcfce7'),
        outlineColor: Color.fromCssColorString('#064e3b'),
        outlineWidth: 3,
        style: LabelStyle.FILL_AND_OUTLINE,
        verticalOrigin: VerticalOrigin.BOTTOM,
        pixelOffset: new Cartesian2(0, -16),
        disableDepthTestDistance: Number.POSITIVE_INFINITY
      }
    })
  }
}

function buildPoints() {
  if (!pointDs) return
  pointDs.entities.removeAll()
  const flood = floodStore.data.flood
  if (!flood) return
  for (const p of flood.points) {
    const selected = p.id === floodStore.selectedPointId
    const sev = severityOf(p.maxDepth)
    pointDs.entities.add({
      id: p.id,
      position: Cartesian3.fromDegrees(p.lon, p.lat, 0),
      point: {
        pixelSize: (selected ? 16 : 10) + Math.min(10, Number(p.maxDepth) * 6),
        color: Color.fromCssColorString(sev.color),
        outlineColor: Color.fromCssColorString(selected ? '#ffffff' : '#0f172a'),
        outlineWidth: selected ? 3 : 2,
        heightReference: HeightReference.CLAMP_TO_GROUND,
        disableDepthTestDistance: Number.POSITIVE_INFINITY
      },
      label: {
        text: `${p.name} · ${Number(p.maxDepth).toFixed(2)}m`,
        font: selected ? '700 13px "PingFang SC", sans-serif' : '600 12px "PingFang SC", sans-serif',
        fillColor: Color.fromCssColorString(selected ? '#ffffff' : '#e2e8f0'),
        outlineColor: Color.fromCssColorString('#020617'),
        outlineWidth: 3,
        style: LabelStyle.FILL_AND_OUTLINE,
        verticalOrigin: VerticalOrigin.BOTTOM,
        pixelOffset: new Cartesian2(0, -16),
        disableDepthTestDistance: Number.POSITIVE_INFINITY
      }
    })
  }
}

function buildRoutes() {
  if (!routeDs) return
  routeDs.entities.removeAll()
  const routes = floodStore.data.routes || []
  if (!routes.length) return
  ensureTrailMaterial()
  const arrowTex = arrowTexture()
  const ringTex = ringTexture()
  const altMode = floodStore.selectedAlternativeMode
  const alternatives = floodStore.data.routeAlternatives || []

  for (const r of routes) {
    const selected = r.pointId === floodStore.selectedPointId

    // 选中点若指定了备选方案，则用该方案替代主路径高亮展示
    let coordinates = r.coordinates
    let distanceMeters = r.distanceMeters
    let shelter = r.shelter
    let reachable = r.reachable
    let isAlt = false
    if (selected && altMode) {
      const alt = alternatives.find((a) => a.mode === altMode)
      if (alt) {
        coordinates = alt.coordinates
        distanceMeters = alt.distanceMeters
        shelter = alt.shelter
        reachable = alt.reachable
        isAlt = true
      }
    }
    if (!coordinates || coordinates.length < 2) continue

    const css = !reachable
      ? '#ef4444'
      : selected
        ? isAlt
          ? '#f472b6'
          : '#22d3ee'
        : '#a3e635'
    const color = Color.fromCssColorString(css)

    const toPositions = (offset) => {
      const heights = routeHeightArray(coordinates, offset)
      const flat = []
      coordinates.forEach(([lon, lat], i) => flat.push(lon, lat, heights[i]))
      return Cartesian3.fromDegreesArrayHeights(flat)
    }

    // 半透明路径廊道（底衬）
    routeDs.entities.add({
      id: `route-corridor-${r.pointId}`,
      polyline: {
        positions: toPositions(1.0),
        width: selected ? 20 : 15,
        material: new PolylineGlowMaterialProperty({
          glowPower: 0.14,
          color: color.withAlpha(selected ? 0.32 : 0.18)
        })
      }
    })

    if (reachable) {
      // 流光 + 方向箭头（流动方向为易涝点 → 避难场所）
      const repeat = Math.max(3, Math.min(400, Math.round((distanceMeters || 600) / 26)))
      routeDs.entities.add({
        id: `route-flow-${r.pointId}`,
        polyline: {
          positions: toPositions(1.9),
          width: selected ? 8 : 6,
          material: new PolylineTrailMaterialProperty({
            color: color.withAlpha(selected ? 0.98 : 0.86),
            image: arrowTex,
            repeat,
            duration: selected ? 2400 : 3400
          })
        }
      })
    } else {
      // 不可达：红色虚线，明确区分
      routeDs.entities.add({
        id: `route-flow-${r.pointId}`,
        polyline: {
          positions: toPositions(1.9),
          width: 4,
          material: new PolylineDashMaterialProperty({
            color,
            dashLength: 18,
            dashPattern: 255
          })
        }
      })
    }

    if (selected && r.coordinates.length >= 2) {
      // 起点脉冲光环（易涝点）
      routeDs.entities.add({
        id: `route-start-${r.pointId}`,
        position: Cartesian3.fromDegrees(r.start[0], r.start[1], 0),
        billboard: {
          ...pulsingRing(ringTex, isAlt ? '#f472b6' : '#22d3ee', 2200),
          heightReference: HeightReference.CLAMP_TO_GROUND
        }
      })
      // 终点到达光环（避难场所）
      if (shelter) {
        routeDs.entities.add({
          id: `route-end-${r.pointId}`,
          position: Cartesian3.fromDegrees(shelter.lon, shelter.lat, 0),
          billboard: {
            ...pulsingRing(ringTex, '#a3e635', 2200),
            heightReference: HeightReference.CLAMP_TO_GROUND
          }
        })
      }
    }
  }
}

async function loadTerrain() {
  try {
    const terrainProvider = await ArcGISTiledElevationTerrainProvider.fromUrl(
      floodStore.scene.terrainUrl
    )
    viewer.terrainProvider = terrainProvider
    setTerrainProvider(terrainProvider)
  } catch (e) {
    setTerrainProvider(null)
  }
}

// 倾斜实景不可用时：移除图层、关闭开关、提示一次，避免反复请求刷屏报错
function disableTilt(message) {
  if (tileset) {
    viewer.scene.primitives.remove(tileset)
    tileset = null
  }
  if (floodStore.render.showTilt) floodStore.render.showTilt = false
  floodStore.runtime.error = message
}

async function loadTilt() {
  if (!floodStore.scene.tiltUrl) return
  try {
    tileset = await Cesium3DTileset.fromUrl(floodStore.scene.tiltUrl)
    tileset.show = floodStore.render.showTilt
    tileset.maximumScreenSpaceError = 20
    tileset.tileFailed.addEventListener(() => {
      tiltFailedTiles += 1
      if (tiltFailedTiles >= TILT_FAILURE_LIMIT) {
        disableTilt('倾斜实景数据源不可达，已自动关闭该图层')
      }
    })
    viewer.scene.primitives.add(tileset)
    if (!floodStore.data.scenario) {
      const carto = Cartographic.fromCartesian(tileset.boundingSphere.center)
      setSceneCenter({
        lon: CesiumMath.toDegrees(carto.longitude),
        lat: CesiumMath.toDegrees(carto.latitude)
      })
    }
  } catch (e) {
    tileset = null
    disableTilt('倾斜实景数据源不可达，已自动关闭该图层')
  }
}

function flyToScenario() {
  if (!viewer) return
  const { center, halfExtent } = floodStore.scene
  // 相机置于目标南侧并俯视，保证研究范围落在视野中央
  const dist = halfExtent * 0.95
  const height = halfExtent * 0.85
  const dLat = dist / 111320
  viewer.camera.flyTo({
    destination: Cartesian3.fromDegrees(center.lon, center.lat - dLat, height),
    orientation: {
      heading: 0,
      pitch: -Math.atan2(height, dist),
      roll: 0
    },
    duration: 1.2
  })
}

// 易涝点几何中心（以最大水深加权，更贴近主导积水区）
function floodCenter() {
  const points = floodStore.data.flood?.points || []
  if (!points.length) return null
  let sumLon = 0
  let sumLat = 0
  let sumW = 0
  for (const p of points) {
    const w = Math.max(0.05, Number(p.maxDepth) || 0)
    sumLon += p.lon * w
    sumLat += p.lat * w
    sumW += w
  }
  return { lon: sumLon / sumW, lat: sumLat / sumW }
}

// 初始化视角定位到易涝点中心
function flyToFloodCenter(duration = 1.4) {
  if (!viewer) return false
  const c = floodCenter()
  if (!c) return false
  const points = floodStore.data.flood.points
  // 依据易涝点分布范围自适应视高
  let span = 0
  for (const p of points) {
    span = Math.max(span, haversineMeters(p.lon, p.lat, c.lon, c.lat))
  }
  const height = Math.max(floodStore.scene.halfExtent * 0.9, span * 2.4)
  // 相机退至目标南侧并俯视，使易涝点中心落在视野中央
  const dist = height * 1.18
  const camHeight = height
  const dLat = dist / 111320
  viewer.camera.flyTo({
    destination: Cartesian3.fromDegrees(c.lon, c.lat - dLat, camHeight),
    orientation: {
      heading: 0,
      pitch: -Math.atan2(camHeight, dist),
      roll: 0
    },
    duration
  })
  return true
}

function dumpCamera() {
  if (!viewer) return null
  const cam = viewer.camera
  const carto = Cartographic.fromCartesian(cam.positionWC)
  return {
    destination: {
      lon: CesiumMath.toDegrees(carto.longitude),
      lat: CesiumMath.toDegrees(carto.latitude),
      height: carto.height
    },
    orientation: { heading: cam.heading, pitch: cam.pitch, roll: cam.roll }
  }
}

onMounted(async () => {
  if (!containerRef.value) return

  const imageryProvider = new UrlTemplateImageryProvider({
    url: 'https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'
  })

  viewer = new Viewer(containerRef.value, {
    animation: false,
    timeline: false,
    baseLayerPicker: false,
    geocoder: false,
    homeButton: false,
    sceneModePicker: false,
    navigationHelpButton: false,
    infoBox: false,
    selectionIndicator: false,
    fullscreenButton: false,
    baseLayer: new ImageryLayer(imageryProvider)
  })

  viewer.scene.globe.depthTestAgainstTerrain = true
  viewer.scene.globe.enableLighting = false
  viewer.scene.skyAtmosphere.show = true
  viewer.scene.fog.enabled = false
  viewer.scene.highDynamicRange = true
  viewer.scene.screenSpaceCameraController.minimumZoomDistance = 80
  viewer.scene.globe.tileCacheSize = 512

  setViewer(viewer)
  createLayerSources()
  setupBloom()
  setupPicking()
  window.addEventListener('resize', onWindowResize)
  if (floodStore.render.showRain) startRain()

  await loadTerrain()
  await loadTilt()

  ensureScenario()
  buildRoads()
  buildShelters()
  flyToScenario()

  window.__floodCesium = {
    flyToScenario,
    flyToFloodCenter,
    dumpCamera,
    get viewer() {
      return viewer
    }
  }

  emit('ready')
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', onWindowResize)
  stopRain()
  stopFlow()
  if (clickHandler) {
    clickHandler.destroy()
    clickHandler = null
  }
  if (viewer) {
    if (tileset) viewer.scene.primitives.remove(tileset)
    removeFloodPrimitive()
    removeZones()
    viewer.destroy()
  }
  viewer = null
  tileset = null
  setViewer(null)
  if (window.__floodCesium) delete window.__floodCesium
})

watch(
  () => floodStore.render.showTilt,
  (v) => {
    if (tileset) tileset.show = v
  }
)
watch(
  () => floodStore.render.showFlood,
  (v) => {
    if (floodPrimitive) floodPrimitive.show = v
  }
)
watch(
  () => floodStore.render.showRoads,
  (v) => {
    if (roadsDs) roadsDs.show = v
  }
)
watch(
  () => floodStore.render.showShelters,
  (v) => {
    if (shelterDs) shelterDs.show = v
  }
)
watch(
  () => floodStore.render.showPoints,
  (v) => {
    if (pointDs) pointDs.show = v
  }
)
watch(
  () => floodStore.render.showRoutes,
  (v) => {
    if (routeDs) routeDs.show = v
  }
)
watch(
  () => floodStore.render.showZones,
  (v) => {
    if (zonePrimitive) zonePrimitive.show = v
    if (v) buildZones()
  }
)
watch(
  () => floodStore.render.flow,
  (v) => {
    if (flowDs) flowDs.show = v
    if (v) startFlow()
    else stopFlow()
  }
)
watch(
  () => floodStore.render.bloom,
  (v) => {
    if (bloomStage) bloomStage.enabled = v
  }
)
watch(
  () => floodStore.render.showRain,
  (v) => {
    if (v) startRain()
    else stopRain()
  }
)
watch(
  () => floodStore.data.zoneGrid,
  () => {
    if (floodStore.render.showZones && !floodStore.timeline.playing) buildZones()
  }
)
watch(
  () => floodStore.timeline.playing,
  (v) => {
    if (!v && floodStore.render.showZones) buildZones()
  }
)
watch(
  () => floodStore.picked,
  () => updatePickMarker()
)
watch(
  () => floodStore.data.scenario,
  () => {
    buildRoads()
    buildShelters()
  }
)
watch(
  () => floodStore.data.flood,
  (flood) => {
    buildFloodSurface()
    buildRoads()
    buildPoints()
    updateFlowField()
    if (floodStore.render.showZones && !floodStore.timeline.playing) buildZones()
    // 首次产生淹没结果时，将视角定位到易涝点中心
    if (flood && !flownToFloodCenter) {
      flownToFloodCenter = flyToFloodCenter()
    }
  }
)
watch(
  () => floodStore.data.routes,
  () => buildRoutes()
)
watch(
  () => floodStore.data.routeAlternatives,
  () => buildRoutes()
)
watch(
  () => floodStore.selectedAlternativeMode,
  () => buildRoutes()
)
watch(
  () => floodStore.selectedPointId,
  () => {
    buildPoints()
    buildRoutes()
  }
)
</script>

<template>
  <div class="flood-viewer">
    <div ref="containerRef" class="cesium-host"></div>
    <canvas v-show="floodStore.render.showRain" ref="rainRef" class="rain-layer" aria-hidden="true"></canvas>
    <div class="hud-scan" aria-hidden="true"></div>
    <div v-if="floodStore.runtime.loading" class="loading">
      <div class="loading-card">
        <div class="spinner"></div>
        <div class="loading-text">{{ floodStore.runtime.status }}</div>
      </div>
    </div>
    <div class="source-tag">
      <span class="dot"></span>
      地形：{{ floodStore.runtime.terrainSource === 'synthetic' ? '解析式兜底' : '开源地形服务' }}
      · 网格 {{ floodStore.scene.gridSize }}×{{ floodStore.scene.gridSize }}
    </div>
  </div>
</template>

<style scoped>
.flood-viewer {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: linear-gradient(180deg, rgba(2, 6, 23, 0.2), rgba(2, 6, 23, 0.5));
}

.cesium-host {
  width: 100%;
  height: 100%;
}

.rain-layer {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  z-index: 15;
  pointer-events: none;
  mix-blend-mode: screen;
  opacity: 0.72;
}

.hud-scan {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background: repeating-linear-gradient(
    180deg,
    rgba(148, 163, 184, 0.05) 0,
    rgba(148, 163, 184, 0.05) 1px,
    transparent 1px,
    transparent 11px
  );
  mix-blend-mode: screen;
  opacity: 0.5;
}

.loading {
  position: absolute;
  inset: 0;
  z-index: 40;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(2, 6, 23, 0.42);
  backdrop-filter: blur(3px);
}

.loading-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 20px;
  border-radius: 10px;
  border: 1px solid rgba(56, 189, 248, 0.35);
  background: rgba(8, 16, 32, 0.86);
  box-shadow: 0 18px 40px rgba(2, 6, 23, 0.4);
}

.spinner {
  width: 18px;
  height: 18px;
  border-radius: 999px;
  border: 2px solid rgba(56, 189, 248, 0.28);
  border-top-color: #38bdf8;
  animation: spin 0.9s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.loading-text {
  font-size: 13px;
  color: #bae6fd;
  letter-spacing: 0.04em;
}

.source-tag {
  position: absolute;
  right: 12px;
  top: 12px;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.24);
  background: rgba(2, 6, 23, 0.72);
  font-size: 11px;
  color: rgba(186, 230, 253, 0.9);
  backdrop-filter: blur(10px);
}

.source-tag .dot {
  width: 7px;
  height: 7px;
  border-radius: 999px;
  background: #34d399;
  box-shadow: 0 0 10px #34d399;
}
</style>
