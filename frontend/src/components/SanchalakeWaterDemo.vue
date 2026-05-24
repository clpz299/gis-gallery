<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch, watchEffect } from 'vue'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { simulationState } from '../state/simulationState'

const containerRef = ref(null)

const ui = reactive({
  loading: false,
  loadingText: '数据处理中，请稍候',
  error: '',
  fps: 0,
  waterTech: {
    mode: 'webgl-heightfield',
    activeMode: 'webgl-heightfield',
    simPasses: 2,
    meshProfile: '',
    fallbackReason: ''
  },
  meta: null,
  actions: [],
  pollution: {
    sources: [],
    lastStability: ''
  }
})

let renderer
let scene
let camera
let controls
let rafId
let terrainMesh
let waterMesh
let onResize
let terrainMaterial
let imageryTexture
let loadedImageryKey = ''
let waterHeightFieldTexture
let waterHeightFieldData
let terrainHeightData
let defaultFlowTexture
let smoothWaterMaskTexture
let shorelineHighlightTexture
let waterSimScene
let waterSimCamera
let waterSimQuad
let waterSimMaterial
let waterSimTargets = []
let waterSimIndex = 0
let waterSimLastTime = 0
let waterSceneColorTargets = []
let waterSceneColorIndex = 0
let waterSceneColorFrame = 0
let waterNormalsTexture
let waterGeometryProfileKey = ''
let waterLodRebuildLocked = false
let onControlsEnd

let pollutionTexture
let pollutionInitTexture
let pollutionSourceTextures = []
let pollutionSimTargets = []
let pollutionSimScene
let pollutionSimCamera
let pollutionSimQuad
let pollutionSimAdvectMaterial
let pollutionSimDiffuseMaterial
let pollutionSimIndex = 0
let pollutionSimLastTime = 0
let pollutionSimResolution = 0
let terrainHeightTexture
let fillLight
let sunLight

const TERRAIN_EXAGGERATION = 3.2
const WATER_ALPHA = 0.6
const WATER_DEPTH_MAX = 48.0
const WATER_DEPTH_SOFTNESS = 2.0
const WATER_GRID_RESOLUTION = 512
const WATER_HEIGHT_FIELD_RESOLUTION = 512
const WATER_SIM_RESOLUTION = 256
const WATER_SIM_PASSES = 2
const WATER_REFLECTION_INTERVAL = 1
const WATER_REFLECTION_RESOLUTION_SCALE = 0.7
const WATER_REFLECTION_MAX_SAMPLES = 4

const terrainRenderState = {
  min: 0,
  max: 1,
  crs: '',
  minX: 0,
  minY: 0,
  maxX: 0,
  maxY: 0,
  width: 0,
  height: 0,
  cellSize: 30,
  sizeX: 0,
  sizeY: 0
}

const exaggerateElevation = (elevation) =>
  terrainRenderState.min + (elevation - terrainRenderState.min) * TERRAIN_EXAGGERATION

const waterUniforms = {
  uTime: { value: 0 },
  uFlowTex: { value: null },
  uMaskTex: { value: null },
  uPollutionTex: { value: null },
  uTerrainHeightTex: { value: null },
  uHeightFieldTex: { value: null },
  uDynamicHeightTex: { value: null },
  uSmoothMaskTex: { value: null },
  uShorelineTex: { value: null },
  uHeightFieldTexel: { value: new THREE.Vector2(1 / WATER_HEIGHT_FIELD_RESOLUTION, 1 / WATER_HEIGHT_FIELD_RESOLUTION) },
  uSimTexel: { value: new THREE.Vector2(1 / WATER_SIM_RESOLUTION, 1 / WATER_SIM_RESOLUTION) },
  uHasPollution: { value: 0 },
  uUseMask: { value: simulationState.render.useWaterMask ? 1 : 0 },
  uShowFlowEffect: { value: simulationState.render.showFlowEffect ? 1 : 0 },
  uShowPollutionOverlay: { value: simulationState.render.showPollutionOverlay ? 1 : 0 },
  uFlowSpeed: { value: simulationState.hydro.flowSpeedMS },
  uWaveAmp: { value: simulationState.render.waveAmpM },
  uWaveLen: { value: simulationState.render.waveLenM },
  uWaveSpeed: { value: simulationState.render.waveSpeed },
  uWaterColor: { value: new THREE.Color('#2a6f86') },
  uPollutionStrength: { value: simulationState.render.pollutionStrength },
  uPollutionMapMode: { value: simulationState.pollution.mapMode === 'pow' ? 0 : 1 },
  uPollutionMapParam: { value: simulationState.pollution.mapParam },
  uPollutionClampMax: { value: simulationState.pollution.clampMax },
  uPollutionAlphaMin: { value: 0.3 },
  uPollutionAlphaMax: { value: 0.9 },
  uSunDir: { value: new THREE.Vector3(0.6, 1.0, 0.25).normalize() },
  uSunIntensity: { value: 1.0 },
  uAmbientIntensity: { value: 0.35 },
  uElevationMin: { value: 0 },
  uElevationMax: { value: 1 },
  uTerrainExaggeration: { value: TERRAIN_EXAGGERATION },
  uWaterLevel: { value: 0 },
  uHeightFieldAmplitude: { value: 1.0 },
  uDynamicWaveAmp: { value: 1.2 },
  uDepthMax: { value: WATER_DEPTH_MAX },
  uDepthSoftness: { value: WATER_DEPTH_SOFTNESS },
  uShorelineGlow: { value: 0.34 },
  uWaterNormalTex: { value: null },
  uSceneColorTex: { value: null },
  uPrevSceneColorTex: { value: null },
  uSceneTexSize: { value: new THREE.Vector2(1, 1) }
}
const imageryZoomEnabled = computed(() => Number(simulationState.data.imageryZoom) >= 16)
const canDownloadImagery = computed(() => !ui.loading && !!simulationState.scenarioId && imageryZoomEnabled.value)
const imageryAvailable = computed(() => !ui.actions.includes('IMAGERY_DOWNLOAD'))
const imageryAssetUrl = computed(() => {
  const sid = simulationState.scenarioId
  if (!sid) return ''
  const params = new URLSearchParams()
  params.set('scenarioId', sid)
  params.set('zoom', String(simulationState.data.imageryZoom))
  params.set('format', String(simulationState.data.imageryFormat || 'png'))
  return `/api/dem/sanchalake/assets/imagery?${params.toString()}`
})
const imageryMetaUrl = computed(() => {
  const sid = simulationState.scenarioId
  if (!sid) return ''
  const params = new URLSearchParams()
  params.set('scenarioId', sid)
  params.set('zoom', String(simulationState.data.imageryZoom))
  return `/api/dem/sanchalake/assets/imagery-meta?${params.toString()}`
})
const imageryCanPreview = computed(() => {
  const f = String(simulationState.data.imageryFormat || 'png').toLowerCase()
  return imageryAvailable.value && imageryZoomEnabled.value && imageryAssetUrl.value && f !== 'tif' && f !== 'tiff'
})
const currentImageryKey = computed(
  () => `${simulationState.scenarioId}|${simulationState.data.imageryZoom}|${simulationState.data.imageryFormat || 'png'}`
)
const activeWaterBackendLabel = computed(() => `WebGL Heightfield ${WATER_SIM_RESOLUTION}^2`)

const logLine = (msg) => {
  const t = new Date().toISOString()
  simulationState.debug.logs.unshift(`[${t}] ${msg}`)
  if (simulationState.debug.logs.length > 200) simulationState.debug.logs.length = 200
}

const resolveWaterPipelineMode = () => {
  ui.waterTech.mode = 'webgl-heightfield'
  ui.waterTech.activeMode = 'webgl-heightfield'
  ui.waterTech.fallbackReason = ''
  return 'webgl-heightfield'
}

const withLoading = async (fn) => {
  if (ui.loading) return
  ui.loading = true
  ui.error = ''
  const timeoutMs = 5 * 60 * 1000
  try {
    await Promise.race([
      fn(),
      new Promise((_, reject) => setTimeout(() => reject(new Error('请求超时')), timeoutMs))
    ])
  } catch (e) {
    ui.error = e?.message || String(e)
    logLine(`error: ${ui.error}`)
    throw e
  } finally {
    ui.loading = false
  }
}

const apiJson = async (method, url, body) => {
  const res = await fetch(url, {
    method,
    headers: {
      'Content-Type': 'application/json'
    },
    body: body ? JSON.stringify(body) : undefined
  })
  const j = await res.json()
  if (j.code !== 200) {
    throw new Error(j.message || `HTTP ${res.status}`)
  }
  return j
}

const refreshMeta = async () => {
  await withLoading(async () => {
    const j = await apiJson('GET', '/api/dem/sanchalake/meta')
    ui.meta = j.data
    ui.actions = j.actions || []
    simulationState.scenarioId = j.data?.scenarioId || ''
    const bb = j.data?.bbox4326
    if (bb) {
      simulationState.bbox.applied = [bb.minLon, bb.minLat, bb.maxLon, bb.maxLat]
    }
    logLine(`meta scenarioId=${simulationState.scenarioId}`)
  })
  await refreshDemMetaAndRebuild()
}

const refreshDemMetaAndRebuild = async () => {
  if (!ui.meta?.assets?.demMeta) return
  if (ui.actions.includes('STEP1_HEIGHTMAP')) return
  try {
    const r = await fetch(ui.meta.assets.demMeta)
    if (!r.ok) return
    const demMeta = await r.json()
    if (demMeta && demMeta.elevationMin !== undefined && demMeta.elevationMax !== undefined) {
      if (!Number.isFinite(simulationState.hydro.waterLevelM) || simulationState.hydro.waterLevelM === 0) {
        simulationState.hydro.waterLevelM = demMeta.elevationMin + (demMeta.elevationMax - demMeta.elevationMin) * 0.22
      }
    }
  } catch {
  }
  await rebuildSceneIfReady()
}

const applyTerrainVisibility = () => {
  if (terrainMesh) {
    terrainMesh.visible = !!simulationState.render.showTerrain
  }
}

const applyImageryOverlay = () => {
  if (!terrainMaterial) return
  const shouldShowImagery =
    !!simulationState.render.showImagery &&
    imageryZoomEnabled.value &&
    !!imageryTexture &&
    loadedImageryKey === currentImageryKey.value
  if (terrainMaterial.map !== (shouldShowImagery ? imageryTexture : null)) {
    terrainMaterial.map = shouldShowImagery ? imageryTexture : null
    terrainMaterial.needsUpdate = true
  }
}

const applyWaterVisibility = () => {
  if (waterMesh) {
    waterMesh.visible = !!simulationState.render.showWater
  }
}

const step1 = async () => {
  await withLoading(async () => {
    const j = await apiJson('POST', '/api/dem/sanchalake/step1', {
      localGeoTiffPath: simulationState.data.localGeoTiffPath || undefined
    })
    ui.actions = j.actions || []
    logLine('step1 ok')
  })
  await refreshMeta()
}

const step2 = async () => {
  await withLoading(async () => {
    const j = await apiJson('POST', '/api/dem/sanchalake/step2', {})
    ui.actions = j.actions || []
    logLine('step2 ok')
  })
  await refreshMeta()
}

const prepareImageryDefaultZ16 = async () => {
  simulationState.data.imageryZoom = 16
  simulationState.data.imageryFormat = simulationState.data.imageryFormat || 'png'
  await prepareImagery()
}

const prepareImagery = async () => {
  if (!imageryZoomEnabled.value) {
    ui.error = '影像 zoom 仅在 16 级及以上启用'
    logLine('imagery skipped: zoom below 16')
    return
  }
  await withLoading(async () => {
    const j = await apiJson('POST', '/api/dem/sanchalake/imagery/prepare', {
      imageryZoom: simulationState.data.imageryZoom,
      imageryFormat: simulationState.data.imageryFormat,
      imageryUrl: simulationState.data.imageryTileUrl || undefined
    })
    ui.actions = j.actions || []
    logLine('imagery ok')
  })
  await refreshMeta()
}

const step3 = async () => {
  await withLoading(async () => {
    const j = await apiJson('POST', '/api/dem/sanchalake/step3', {
      flowModel: simulationState.data.flowModel
    })
    ui.actions = j.actions || []
    logLine(`step3 ok model=${j.data?.model || simulationState.data.flowModel}`)
  })
  await refreshMeta()
}

const step4 = async () => {
  const parseLonLat = (text) =>
    (text || '')
      .split('\n')
      .map((s) => s.trim())
      .filter(Boolean)
      .map((s) => {
        const [lon, lat] = s.split(',').map((v) => Number(v.trim()))
        return { lon, lat }
      })
      .filter((p) => Number.isFinite(p.lon) && Number.isFinite(p.lat))

  await withLoading(async () => {
    const inlets = parseLonLat(simulationState.debug.inletsText || '104.40,30.56')
    const outlets = parseLonLat(simulationState.debug.outletsText || '104.29,30.40')
    const j = await apiJson('POST', '/api/dem/sanchalake/step4', {
      inlets,
      outlets,
      sigmaMeters: 1500,
      weight: 1.0,
      blend: 0.35
    })
    ui.actions = j.actions || []
    logLine('step4 ok')
  })
  await refreshMeta()
}

const parseSources = (text) =>
  (text || '')
    .split('\n')
    .map((s) => s.trim())
    .filter(Boolean)
    .map((s) => {
      const [lon, lat, rate] = s.split(',').map((v) => Number(v.trim()))
      return { lon, lat, rate: Number.isFinite(rate) ? rate : 1.0 }
    })
    .filter((p) => Number.isFinite(p.lon) && Number.isFinite(p.lat))

const webMercatorProject = (lon, lat) => {
  const r = 6378137.0
  const x = (lon * Math.PI * r) / 180.0
  const clampedLat = Math.max(-85.05112878, Math.min(85.05112878, lat))
  const y = r * Math.log(Math.tan(Math.PI / 4.0 + (clampedLat * Math.PI) / 360.0))
  return { x, y }
}

const webMercatorUnproject = (x, y) => {
  const r = 6378137.0
  const lon = (x * 180.0) / (Math.PI * r)
  const lat = (Math.atan(Math.exp(y / r)) * 360.0) / Math.PI - 90.0
  return { lon, lat }
}

const utmProjectWgs84 = (lon, lat, zone) => {
  const a = 6378137.0
  const f = 1.0 / 298.257223563
  const e2 = f * (2.0 - f)
  const ep2 = e2 / (1.0 - e2)
  const k0 = 0.9996
  const phi = (lat * Math.PI) / 180.0
  const lambda = (lon * Math.PI) / 180.0
  const lambda0 = (((zone - 1) * 6 - 180 + 3) * Math.PI) / 180.0
  const sinPhi = Math.sin(phi)
  const cosPhi = Math.cos(phi)
  const tanPhi = Math.tan(phi)
  const N = a / Math.sqrt(1.0 - e2 * sinPhi * sinPhi)
  const T = tanPhi * tanPhi
  const C = ep2 * cosPhi * cosPhi
  const A = cosPhi * (lambda - lambda0)
  const e4 = e2 * e2
  const e6 = e4 * e2
  const M =
    a *
    ((1.0 - e2 / 4.0 - (3.0 * e4) / 64.0 - (5.0 * e6) / 256.0) * phi -
      ((3.0 * e2) / 8.0 + (3.0 * e4) / 32.0 + (45.0 * e6) / 1024.0) * Math.sin(2.0 * phi) +
      ((15.0 * e4) / 256.0 + (45.0 * e6) / 1024.0) * Math.sin(4.0 * phi) -
      ((35.0 * e6) / 3072.0) * Math.sin(6.0 * phi))
  const x =
    k0 *
      N *
      (A +
        ((1.0 - T + C) * Math.pow(A, 3)) / 6.0 +
        ((5.0 - 18.0 * T + T * T + 72.0 * C - 58.0 * ep2) * Math.pow(A, 5)) / 120.0) +
    500000.0
  let y =
    k0 *
    (M +
      N *
        tanPhi *
        ((A * A) / 2.0 +
          ((5.0 - T + 9.0 * C + 4.0 * C * C) * Math.pow(A, 4)) / 24.0 +
          ((61.0 - 58.0 * T + T * T + 600.0 * C - 330.0 * ep2) * Math.pow(A, 6)) / 720.0))
  if (lat < 0) y += 10000000.0
  return { x, y }
}

const projectLonLatToCrs = (lon, lat, crs) => {
  const s = String(crs || '').toUpperCase()
  if (s === 'EPSG:3857' || s === 'EPSG:900913') return webMercatorProject(lon, lat)
  if (s.startsWith('EPSG:326')) {
    const zone = Number(s.slice('EPSG:326'.length))
    if (Number.isFinite(zone) && zone >= 1 && zone <= 60) return utmProjectWgs84(lon, lat, zone)
  }
  return webMercatorProject(lon, lat)
}

const clamp01 = (v) => Math.max(0, Math.min(1, v))

const computePollutionSourceMappings = (sources) => {
  const originX = terrainRenderState.minX
  const originY = terrainRenderState.minY
  const worldW = terrainRenderState.sizeX
  const worldH = terrainRenderState.sizeY
  if (!Number.isFinite(originX) || !Number.isFinite(originY) || worldW <= 0 || worldH <= 0) return []

  return sources.map((s) => {
    const p = projectLonLatToCrs(s.lon, s.lat, terrainRenderState.crs)
    const localX = p.x - originX
    const localY = p.y - originY
    const u = localX / worldW
    const v = localY / worldH
    const uu = clamp01(u)
    const vv = clamp01(v)
    const uvError = Math.hypot(u - uu, v - vv)
    let projErrorM = 0
    if (String(terrainRenderState.crs || '').toUpperCase() === 'EPSG:3857') {
      const back = webMercatorUnproject(p.x, p.y)
      const round = webMercatorProject(back.lon, back.lat)
      projErrorM = Math.hypot(round.x - p.x, round.y - p.y)
    }
    return {
      lon: s.lon,
      lat: s.lat,
      rate: s.rate,
      projX: p.x,
      projY: p.y,
      localX,
      localY,
      u,
      v,
      uClamped: uu,
      vClamped: vv,
      uvError,
      projErrorM
    }
  })
}

const createGaussianTextureForSource = (res, worldW, worldH, source, sigmaMeters, peak) => {
  const sigma = Math.max(0.01, Number(sigmaMeters) || 1.0)
  const inv2s2 = 1.0 / (2.0 * sigma * sigma)
  const peakVal = Math.max(0, Number(peak) || 0)
  const data = new Float32Array(res * res * 4)

  for (let y = 0; y < res; y++) {
    const wy = ((y + 0.5) / res) * worldH
    const dy = wy - source.localY
    for (let x = 0; x < res; x++) {
      const wx = ((x + 0.5) / res) * worldW
      const dx = wx - source.localX
      const r2 = dx * dx + dy * dy
      const c = peakVal * Math.exp(-r2 * inv2s2)
      const i = (y * res + x) * 4
      data[i] = c
      data[i + 3] = 1
    }
  }

  const tex = new THREE.DataTexture(data, res, res, THREE.RGBAFormat, THREE.FloatType)
  tex.wrapS = THREE.ClampToEdgeWrapping
  tex.wrapT = THREE.ClampToEdgeWrapping
  tex.flipY = true
  tex.minFilter = THREE.NearestFilter
  tex.magFilter = THREE.NearestFilter
  tex.generateMipmaps = false
  tex.colorSpace = THREE.NoColorSpace
  tex.needsUpdate = true
  return tex
}

const createAdditiveCompositeTexture = (res, sources, clampMax) => {
  const maxV = Math.max(0.000001, Number(clampMax) || 1.0)
  const out = new Float32Array(res * res * 4)
  for (const tex of sources) {
    const d = tex?.image?.data
    if (!d) continue
    for (let i = 0; i < out.length; i += 4) {
      out[i] = Math.min(maxV, out[i] + d[i])
      out[i + 3] = 1
    }
  }
  const t = new THREE.DataTexture(out, res, res, THREE.RGBAFormat, THREE.FloatType)
  t.wrapS = THREE.ClampToEdgeWrapping
  t.wrapT = THREE.ClampToEdgeWrapping
  t.flipY = true
  t.minFilter = THREE.NearestFilter
  t.magFilter = THREE.NearestFilter
  t.generateMipmaps = false
  t.colorSpace = THREE.NoColorSpace
  t.needsUpdate = true
  return t
}

const createPollutionSimRenderTarget = (res) => {
  const rt = new THREE.WebGLRenderTarget(res, res, {
    minFilter: THREE.NearestFilter,
    magFilter: THREE.NearestFilter,
    format: THREE.RGBAFormat,
    type: THREE.FloatType,
    depthBuffer: false,
    stencilBuffer: false
  })
  rt.texture.wrapS = THREE.ClampToEdgeWrapping
  rt.texture.wrapT = THREE.ClampToEdgeWrapping
  rt.texture.flipY = false
  rt.texture.generateMipmaps = false
  rt.texture.colorSpace = THREE.NoColorSpace
  return rt
}

const disposePollutionSimulation = () => {
  for (const rt of pollutionSimTargets) rt?.dispose?.()
  pollutionSimTargets = []
  if (pollutionSimAdvectMaterial) pollutionSimAdvectMaterial.dispose()
  if (pollutionSimDiffuseMaterial) pollutionSimDiffuseMaterial.dispose()
  pollutionSimAdvectMaterial = null
  pollutionSimDiffuseMaterial = null
  if (pollutionSimQuad) pollutionSimQuad.geometry?.dispose?.()
  pollutionSimQuad = null
  pollutionSimScene = null
  pollutionSimCamera = null
  pollutionSimIndex = 0
  pollutionSimLastTime = 0
  pollutionSimResolution = 0
  if (pollutionInitTexture) pollutionInitTexture.dispose()
  pollutionInitTexture = null
  for (const t of pollutionSourceTextures) t?.dispose?.()
  pollutionSourceTextures = []
  if (pollutionTexture) pollutionTexture.dispose()
  pollutionTexture = null
  waterUniforms.uPollutionTex.value = null
  waterUniforms.uHasPollution.value = 0
}

const initPollutionSimulation = (initTex, flowTex, maskTex, res) => {
  if (!renderer || !initTex || !flowTex || !maskTex) return
  pollutionSimResolution = res
  pollutionSimTargets = [createPollutionSimRenderTarget(res), createPollutionSimRenderTarget(res)]
  pollutionSimScene = new THREE.Scene()
  pollutionSimCamera = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1)

  const simplex = `
    vec3 mod289(vec3 x){return x - floor(x * (1.0 / 289.0)) * 289.0;}
    vec4 mod289(vec4 x){return x - floor(x * (1.0 / 289.0)) * 289.0;}
    vec4 permute(vec4 x){return mod289(((x*34.0)+1.0)*x);}
    vec4 taylorInvSqrt(vec4 r){return 1.79284291400159 - 0.85373472095314 * r;}
    float snoise(vec3 v){
      const vec2  C = vec2(1.0/6.0, 1.0/3.0) ;
      const vec4  D = vec4(0.0, 0.5, 1.0, 2.0);
      vec3 i  = floor(v + dot(v, C.yyy) );
      vec3 x0 =   v - i + dot(i, C.xxx) ;
      vec3 g = step(x0.yzx, x0.xyz);
      vec3 l = 1.0 - g;
      vec3 i1 = min( g.xyz, l.zxy );
      vec3 i2 = max( g.xyz, l.zxy );
      vec3 x1 = x0 - i1 + C.xxx;
      vec3 x2 = x0 - i2 + C.yyy;
      vec3 x3 = x0 - D.yyy;
      i = mod289(i);
      vec4 p = permute( permute( permute(
                i.z + vec4(0.0, i1.z, i2.z, 1.0 ))
              + i.y + vec4(0.0, i1.y, i2.y, 1.0 ))
              + i.x + vec4(0.0, i1.x, i2.x, 1.0 ));
      float n_ = 0.142857142857;
      vec3  ns = n_ * D.wyz - D.xzx;
      vec4 j = p - 49.0 * floor(p * ns.z * ns.z);
      vec4 x_ = floor(j * ns.z);
      vec4 y_ = floor(j - 7.0 * x_ );
      vec4 x = x_ *ns.x + ns.yyyy;
      vec4 y = y_ *ns.x + ns.yyyy;
      vec4 h = 1.0 - abs(x) - abs(y);
      vec4 b0 = vec4( x.xy, y.xy );
      vec4 b1 = vec4( x.zw, y.zw );
      vec4 s0 = floor(b0)*2.0 + 1.0;
      vec4 s1 = floor(b1)*2.0 + 1.0;
      vec4 sh = -step(h, vec4(0.0));
      vec4 a0 = b0.xzyw + s0.xzyw*sh.xxyy ;
      vec4 a1 = b1.xzyw + s1.xzyw*sh.zzww ;
      vec3 p0 = vec3(a0.xy,h.x);
      vec3 p1 = vec3(a0.zw,h.y);
      vec3 p2 = vec3(a1.xy,h.z);
      vec3 p3 = vec3(a1.zw,h.w);
      vec4 norm = taylorInvSqrt(vec4(dot(p0,p0), dot(p1,p1), dot(p2,p2), dot(p3,p3)));
      p0 *= norm.x;
      p1 *= norm.y;
      p2 *= norm.z;
      p3 *= norm.w;
      vec4 m = max(0.6 - vec4(dot(x0,x0), dot(x1,x1), dot(x2,x2), dot(x3,x3)), 0.0);
      m = m * m;
      return 42.0 * dot( m*m, vec4( dot(p0,x0), dot(p1,x1),
                                    dot(p2,x2), dot(p3,x3) ) );
    }
  `

  const sampleBilinear = `
    float sampleConcBilinear(sampler2D tex, vec2 uv, vec2 texel) {
      uv = fract(uv);
      vec2 p = uv / texel - 0.5;
      vec2 i = floor(p);
      vec2 f = fract(p);
      vec2 uv00 = fract((i + vec2(0.5, 0.5)) * texel);
      vec2 uv10 = fract((i + vec2(1.5, 0.5)) * texel);
      vec2 uv01 = fract((i + vec2(0.5, 1.5)) * texel);
      vec2 uv11 = fract((i + vec2(1.5, 1.5)) * texel);
      float c00 = texture2D(tex, uv00).r;
      float c10 = texture2D(tex, uv10).r;
      float c01 = texture2D(tex, uv01).r;
      float c11 = texture2D(tex, uv11).r;
      float cx0 = mix(c00, c10, f.x);
      float cx1 = mix(c01, c11, f.x);
      return mix(cx0, cx1, f.y);
    }
  `

  pollutionSimAdvectMaterial = new THREE.ShaderMaterial({
    uniforms: {
      uPrevTex: { value: pollutionSimTargets[0].texture },
      uSourcesTex: { value: initTex },
      uFlowTex: { value: flowTex },
      uMaskTex: { value: maskTex },
      uTexel: { value: new THREE.Vector2(1 / res, 1 / res) },
      uWorldSize: { value: new THREE.Vector2(Math.max(1, terrainRenderState.sizeX), Math.max(1, terrainRenderState.sizeY)) },
      uDt: { value: 0.1 },
      uTime: { value: 0 },
      uFlowSpeed: { value: simulationState.hydro.flowSpeedMS },
      uDecay: { value: simulationState.pollution.decay },
      uClampMax: { value: simulationState.pollution.clampMax },
      uNoiseStrength: { value: simulationState.pollution.noiseStrength }
    },
    vertexShader: `
      varying vec2 vUv;
      void main() {
        vUv = uv;
        gl_Position = vec4(position.xy, 0.0, 1.0);
      }
    `,
    fragmentShader: `
      varying vec2 vUv;
      uniform sampler2D uPrevTex;
      uniform sampler2D uSourcesTex;
      uniform sampler2D uFlowTex;
      uniform sampler2D uMaskTex;
      uniform vec2 uTexel;
      uniform vec2 uWorldSize;
      uniform float uDt;
      uniform float uTime;
      uniform float uFlowSpeed;
      uniform float uDecay;
      uniform float uClampMax;
      uniform float uNoiseStrength;
      ${simplex}
      ${sampleBilinear}
      void main() {
        float mask = texture2D(uMaskTex, vUv).a;
        if (mask < 0.01) {
          gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
          return;
        }
        vec2 flow = texture2D(uFlowTex, vUv).rg * 2.0 - 1.0;
        float n1 = snoise(vec3(vUv * 7.0, uTime * 0.12));
        float n2 = snoise(vec3(vUv * 7.0 + vec2(17.3, 31.1), uTime * 0.12));
        vec2 jitter = vec2(n1, n2) * (0.01 * clamp(uNoiseStrength, 0.0, 1.0));
        flow += jitter * 4.0;
        vec2 duv = (flow * uFlowSpeed * uDt) / max(uWorldSize, vec2(1.0));
        vec2 prevUv = fract(vUv - duv + jitter);
        float c = sampleConcBilinear(uPrevTex, prevUv, uTexel);
        float src = texture2D(uSourcesTex, vUv).r;
        c += src * uDt;
        c *= exp(-max(0.0, uDecay) * uDt);
        c = clamp(c, 0.0, uClampMax);
        gl_FragColor = vec4(c, c, c, 1.0);
      }
    `,
    depthWrite: false,
    depthTest: false
  })

  pollutionSimDiffuseMaterial = new THREE.ShaderMaterial({
    uniforms: {
      uCurrTex: { value: pollutionSimTargets[0].texture },
      uMaskTex: { value: maskTex },
      uTexel: { value: new THREE.Vector2(1 / res, 1 / res) },
      uAlphaX: { value: 0.0 },
      uAlphaY: { value: 0.0 },
      uClampMax: { value: simulationState.pollution.clampMax }
    },
    vertexShader: `
      varying vec2 vUv;
      void main() {
        vUv = uv;
        gl_Position = vec4(position.xy, 0.0, 1.0);
      }
    `,
    fragmentShader: `
      varying vec2 vUv;
      uniform sampler2D uCurrTex;
      uniform sampler2D uMaskTex;
      uniform vec2 uTexel;
      uniform float uAlphaX;
      uniform float uAlphaY;
      uniform float uClampMax;
      void main() {
        float mask = texture2D(uMaskTex, vUv).a;
        if (mask < 0.01) {
          gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
          return;
        }
        vec2 uvN = fract(vUv + vec2(0.0, uTexel.y));
        vec2 uvS = fract(vUv - vec2(0.0, uTexel.y));
        vec2 uvE = fract(vUv + vec2(uTexel.x, 0.0));
        vec2 uvW = fract(vUv - vec2(uTexel.x, 0.0));
        float c = texture2D(uCurrTex, vUv).r;
        float n = texture2D(uCurrTex, uvN).r;
        float s = texture2D(uCurrTex, uvS).r;
        float e = texture2D(uCurrTex, uvE).r;
        float w = texture2D(uCurrTex, uvW).r;
        float outC = c + uAlphaX * (e + w - 2.0 * c) + uAlphaY * (n + s - 2.0 * c);
        outC = clamp(outC, 0.0, uClampMax);
        gl_FragColor = vec4(outC, outC, outC, 1.0);
      }
    `,
    depthWrite: false,
    depthTest: false
  })

  pollutionSimQuad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), pollutionSimAdvectMaterial)
  pollutionSimScene.add(pollutionSimQuad)

  const prevTarget = renderer.getRenderTarget()
  const prevColor = renderer.getClearColor(new THREE.Color())
  const prevAlpha = renderer.getClearAlpha()
  renderer.setClearColor(0x000000, 1)
  for (const rt of pollutionSimTargets) {
    renderer.setRenderTarget(rt)
    renderer.clear(true, false, false)
  }
  renderer.setRenderTarget(prevTarget)
  renderer.setClearColor(prevColor, prevAlpha)

  pollutionSimIndex = 0
  pollutionSimLastTime = 0
  pollutionTexture = pollutionSimTargets[pollutionSimIndex]?.texture || null
  waterUniforms.uPollutionTex.value = pollutionTexture
  waterUniforms.uHasPollution.value = pollutionTexture ? 1 : 0
}

const runPollution = async () => {
  const flowTex = waterUniforms.uFlowTex.value
  const maskTex = waterUniforms.uMaskTex.value
  if (!renderer || !flowTex || !maskTex || !terrainRenderState.sizeX || !terrainRenderState.sizeY) {
    ui.error = '污染模拟启动失败：水体资源未就绪（需先生成 DEM/水域 mask/流场并构建水面）'
    return
  }

  const sources = parseSources(simulationState.pollution.sourcesText)
  const mapped = computePollutionSourceMappings(sources)
  ui.pollution.sources = mapped
  for (const s of mapped) {
    logLine(
      `source lon=${s.lon.toFixed(6)} lat=${s.lat.toFixed(6)} local=(${s.localX.toFixed(2)},${s.localY.toFixed(
        2
      )})m uv=(${s.u.toFixed(4)},${s.v.toFixed(4)}) projErr=${s.projErrorM.toFixed(6)}m uvErr=${s.uvError.toFixed(6)}`
    )
  }

  const targetRes = Number(simulationState.pollution.resolution) >= 1536 ? 2048 : 1024
  const sigmaMeters = simulationState.pollution.sigmaMeters
  const peak = simulationState.pollution.peak
  const clampMax = simulationState.pollution.clampMax
  const worldW = terrainRenderState.sizeX
  const worldH = terrainRenderState.sizeY

  await withLoading(async () => {
    disposePollutionSimulation()
    for (const t of pollutionSourceTextures) t?.dispose?.()
    pollutionSourceTextures = mapped.map((s) =>
      createGaussianTextureForSource(targetRes, worldW, worldH, s, sigmaMeters, peak * (Number(s.rate) || 1.0))
    )
    if (pollutionInitTexture) pollutionInitTexture.dispose()
    pollutionInitTexture = createAdditiveCompositeTexture(targetRes, pollutionSourceTextures, clampMax)
    initPollutionSimulation(pollutionInitTexture, flowTex, maskTex, targetRes)
    logLine(`pollution gpu sim started res=${targetRes} sigma=${sigmaMeters} peak=${peak} clampMax=${clampMax}`)
  })
}

const updatePollutionSimulation = (timeSec) => {
  if (
    !renderer ||
    !pollutionSimAdvectMaterial ||
    !pollutionSimDiffuseMaterial ||
    !pollutionSimQuad ||
    !pollutionSimScene ||
    !pollutionSimCamera ||
    pollutionSimTargets.length !== 2
  ) {
    return
  }

  const deltaReal =
    pollutionSimLastTime > 0 ? Math.min(0.05, Math.max(1 / 240, timeSec - pollutionSimLastTime)) : 1 / 60
  pollutionSimLastTime = timeSec

  let dt = deltaReal * Math.max(0.001, Number(simulationState.hydro.dtSeconds) || 1)
  dt = Math.min(5.0, dt)

  const res = pollutionSimResolution || pollutionSimTargets[0]?.width || 1024
  const worldW = Math.max(1, terrainRenderState.sizeX)
  const worldH = Math.max(1, terrainRenderState.sizeY)
  const dx = worldW / res
  const dy = worldH / res
  const D = Math.max(0, Number(simulationState.pollution.diffusion) || 0)

  let alphaX = 0.0
  let alphaY = 0.0
  let stability = ''

  if (D > 0.0) {
    const inv = 1.0 / (dx * dx) + 1.0 / (dy * dy)
    const dtMax = inv > 0 ? 1.0 / (2.0 * D * inv) : dt
    if (dt > dtMax) {
      dt = Math.max(0.0, dtMax * 0.95)
      stability = `dt clamp ${dtMax.toFixed(4)}s`
    }
    alphaX = (D * dt) / (dx * dx)
    alphaY = (D * dt) / (dy * dy)
    const sum = alphaX + alphaY
    if (sum > 0.5) {
      const k = 0.5 / sum
      alphaX *= k
      alphaY *= k
      stability = stability ? `${stability}; alpha clamp` : 'alpha clamp'
    }
  }
  ui.pollution.lastStability = stability

  const prevTarget = renderer.getRenderTarget()

  const curr = pollutionSimTargets[pollutionSimIndex]
  const next = pollutionSimTargets[1 - pollutionSimIndex]
  pollutionSimQuad.material = pollutionSimAdvectMaterial
  pollutionSimAdvectMaterial.uniforms.uPrevTex.value = curr.texture
  pollutionSimAdvectMaterial.uniforms.uSourcesTex.value = pollutionInitTexture
  pollutionSimAdvectMaterial.uniforms.uWorldSize.value.set(worldW, worldH)
  pollutionSimAdvectMaterial.uniforms.uDt.value = dt
  pollutionSimAdvectMaterial.uniforms.uTime.value = timeSec
  pollutionSimAdvectMaterial.uniforms.uFlowSpeed.value = simulationState.hydro.flowSpeedMS
  pollutionSimAdvectMaterial.uniforms.uDecay.value = simulationState.pollution.decay
  pollutionSimAdvectMaterial.uniforms.uClampMax.value = simulationState.pollution.clampMax
  pollutionSimAdvectMaterial.uniforms.uNoiseStrength.value = simulationState.pollution.noiseStrength
  renderer.setRenderTarget(next)
  renderer.render(pollutionSimScene, pollutionSimCamera)
  pollutionSimIndex = 1 - pollutionSimIndex

  const curr2 = pollutionSimTargets[pollutionSimIndex]
  const next2 = pollutionSimTargets[1 - pollutionSimIndex]
  pollutionSimQuad.material = pollutionSimDiffuseMaterial
  pollutionSimDiffuseMaterial.uniforms.uCurrTex.value = curr2.texture
  pollutionSimDiffuseMaterial.uniforms.uAlphaX.value = alphaX
  pollutionSimDiffuseMaterial.uniforms.uAlphaY.value = alphaY
  pollutionSimDiffuseMaterial.uniforms.uClampMax.value = simulationState.pollution.clampMax
  renderer.setRenderTarget(next2)
  renderer.render(pollutionSimScene, pollutionSimCamera)
  pollutionSimIndex = 1 - pollutionSimIndex

  renderer.setRenderTarget(prevTarget)

  pollutionTexture = pollutionSimTargets[pollutionSimIndex]?.texture || null
  waterUniforms.uPollutionTex.value = pollutionTexture
  waterUniforms.uHasPollution.value = pollutionTexture ? 1 : 0
}

const loadTexture = (url, opts = {}) =>
  new Promise((resolve, reject) => {
    const loader = new THREE.TextureLoader()
    loader.load(
      url,
      (t) => {
        t.wrapS = THREE.ClampToEdgeWrapping
        t.wrapT = THREE.ClampToEdgeWrapping
        t.flipY = opts.flipY ?? true
        if (opts.kind === 'mask') {
          t.minFilter = THREE.NearestFilter
          t.magFilter = THREE.NearestFilter
          t.generateMipmaps = false
          t.colorSpace = THREE.NoColorSpace
        } else if (opts.kind === 'color') {
          const w = t.image?.width || 0
          const h = t.image?.height || 0
          const pot = THREE.MathUtils.isPowerOfTwo(w) && THREE.MathUtils.isPowerOfTwo(h)
          t.minFilter = pot ? THREE.LinearMipmapLinearFilter : THREE.LinearFilter
          t.magFilter = THREE.LinearFilter
          t.generateMipmaps = pot
          t.colorSpace = THREE.SRGBColorSpace
          const maxA = renderer?.capabilities?.getMaxAnisotropy?.() || 1
          t.anisotropy = Math.max(1, maxA)
        } else {
          t.minFilter = THREE.LinearFilter
          t.magFilter = THREE.LinearFilter
          t.generateMipmaps = false
          t.colorSpace = THREE.NoColorSpace
        }
        resolve(t)
      },
      undefined,
      reject
    )
  })

const loadImagePixels = async (url) => {
  const image = await new Promise((resolve, reject) => {
    const img = new Image()
    img.crossOrigin = 'anonymous'
    img.onload = () => resolve(img)
    img.onerror = reject
    img.src = url
  })
  const canvas = document.createElement('canvas')
  canvas.width = image.width
  canvas.height = image.height
  const ctx = canvas.getContext('2d')
  ctx.drawImage(image, 0, 0)
  return {
    width: image.width,
    height: image.height,
    pixels: ctx.getImageData(0, 0, image.width, image.height).data
  }
}

const buildWaterHeightFieldTexture = async (maskUrl) => {
  if (!terrainHeightData || !terrainRenderState.width || !terrainRenderState.height) return null
  const { width: maskW, height: maskH, pixels: maskPixels } = await loadImagePixels(maskUrl)
  const res = WATER_HEIGHT_FIELD_RESOLUTION
  const terrainW = terrainRenderState.width
  const terrainH = terrainRenderState.height
  const terrainMin = exaggerateElevation(terrainRenderState.min)
  const terrainMax = exaggerateElevation(terrainRenderState.max)
  const terrainRange = Math.max(1e-6, terrainMax - terrainMin)
  const field = new Float32Array(res * res)

  for (let y = 0; y < res; y++) {
    const v = y / Math.max(1, res - 1)
    const ty = Math.min(terrainH - 1, Math.round(v * (terrainH - 1)))
    const my = Math.min(maskH - 1, Math.round(v * (maskH - 1)))
    for (let x = 0; x < res; x++) {
      const u = x / Math.max(1, res - 1)
      const tx = Math.min(terrainW - 1, Math.round(u * (terrainW - 1)))
      const mx = Math.min(maskW - 1, Math.round(u * (maskW - 1)))
      const terrainIdx = ty * terrainW + tx
      const maskIdx = (my * maskW + mx) * 4
      const mask = (maskPixels[maskIdx + 3] || maskPixels[maskIdx] || 0) / 255
      const terrainNorm = (terrainHeightData[terrainIdx] - terrainMin) / terrainRange
      const basin = THREE.MathUtils.clamp(1.0 - terrainNorm, 0, 1)
      field[y * res + x] = mask * (0.18 + basin * 0.82)
    }
  }

  for (let pass = 0; pass < 2; pass++) {
    const src = field.slice()
    for (let y = 0; y < res; y++) {
      for (let x = 0; x < res; x++) {
        let sum = 0
        let count = 0
        for (let oy = -1; oy <= 1; oy++) {
          const yy = THREE.MathUtils.clamp(y + oy, 0, res - 1)
          for (let ox = -1; ox <= 1; ox++) {
            const xx = THREE.MathUtils.clamp(x + ox, 0, res - 1)
            sum += src[yy * res + xx]
            count++
          }
        }
        field[y * res + x] = sum / count
      }
    }
  }

  const data = new Uint8Array(res * res * 4)
  for (let i = 0; i < field.length; i++) {
    const q = Math.round(THREE.MathUtils.clamp(field[i], 0, 1) * 255)
    const o = i * 4
    data[o] = q
    data[o + 1] = q
    data[o + 2] = q
    data[o + 3] = 255
  }

  const tex = new THREE.DataTexture(data, res, res, THREE.RGBAFormat)
  waterHeightFieldData = field
  tex.flipY = true
  tex.wrapS = THREE.ClampToEdgeWrapping
  tex.wrapT = THREE.ClampToEdgeWrapping
  tex.minFilter = THREE.LinearFilter
  tex.magFilter = THREE.LinearFilter
  tex.generateMipmaps = false
  tex.colorSpace = THREE.NoColorSpace
  tex.needsUpdate = true
  return tex
}

const boundaryKey = (x, y) => `${x},${y}`

const extractBoundaryLoops = (mask, width, height) => {
  const boundarySet = new Set()
  const dirs = [
    [1, 0], [1, 1], [0, 1], [-1, 1],
    [-1, 0], [-1, -1], [0, -1], [1, -1]
  ]

  const inBounds = (x, y) => x >= 0 && y >= 0 && x < width && y < height
  const isInside = (x, y) => inBounds(x, y) && mask[y * width + x] > 0

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      if (!isInside(x, y)) continue
      let edge = false
      for (const [dx, dy] of dirs) {
        if (!isInside(x + dx, y + dy)) {
          edge = true
          break
        }
      }
      if (edge) boundarySet.add(boundaryKey(x, y))
    }
  }

  const visited = new Set()
  const loops = []

  const getNeighbors = (x, y) => {
    const arr = []
    for (const [dx, dy] of dirs) {
      const nx = x + dx
      const ny = y + dy
      if (boundarySet.has(boundaryKey(nx, ny))) {
        arr.push({ x: nx, y: ny })
      }
    }
    return arr
  }

  for (const key of boundarySet) {
    if (visited.has(key)) continue
    const [sx, sy] = key.split(',').map(Number)
    let current = { x: sx, y: sy }
    let previous = null
    const loop = []

    for (let step = 0; step < boundarySet.size; step++) {
      const ck = boundaryKey(current.x, current.y)
      if (visited.has(ck) && loop.length > 8 && current.x === sx && current.y === sy) break
      visited.add(ck)
      loop.push({ x: current.x + 0.5, y: current.y + 0.5 })

      const neighbors = getNeighbors(current.x, current.y)
      if (!neighbors.length) break

      let next = null
      let bestScore = -Infinity
      for (const candidate of neighbors) {
        const nk = boundaryKey(candidate.x, candidate.y)
        const closing = candidate.x === sx && candidate.y === sy && loop.length > 10
        if (!closing && visited.has(nk)) continue
        let score = 0
        if (previous) {
          const vx = current.x - previous.x
          const vy = current.y - previous.y
          const wx = candidate.x - current.x
          const wy = candidate.y - current.y
          score += vx * wx + vy * wy
        }
        const dxs = candidate.x - sx
        const dys = candidate.y - sy
        score -= Math.hypot(dxs, dys) * 0.01
        if (closing) score += 10
        if (score > bestScore) {
          bestScore = score
          next = candidate
        }
      }

      if (!next) break
      previous = current
      current = next
      if (current.x === sx && current.y === sy && loop.length > 10) {
        loop.push({ x: sx + 0.5, y: sy + 0.5 })
        break
      }
    }

    if (loop.length > 12) loops.push(loop)
  }

  return loops
}

const simplifyLoop = (points, stride = 4) => {
  if (!points || points.length <= 12) return points || []
  const out = []
  for (let i = 0; i < points.length; i += stride) {
    out.push(points[i])
  }
  if (out.length < 3) return points
  const first = out[0]
  const last = out[out.length - 1]
  if (first.x !== last.x || first.y !== last.y) out.push({ ...first })
  return out
}

const drawBezierLoop = (ctx, points, scaleX, scaleY, closePath = true) => {
  if (!points || points.length < 3) return
  const scaled = points.map((p) => ({ x: p.x * scaleX, y: p.y * scaleY }))
  const loop = closePath ? [...scaled] : scaled
  if (closePath && (loop[0].x !== loop[loop.length - 1].x || loop[0].y !== loop[loop.length - 1].y)) {
    loop.push({ ...loop[0] })
  }
  const firstMid = {
    x: (loop[0].x + loop[1].x) * 0.5,
    y: (loop[0].y + loop[1].y) * 0.5
  }
  ctx.beginPath()
  ctx.moveTo(firstMid.x, firstMid.y)
  for (let i = 1; i < loop.length - 1; i++) {
    const current = loop[i]
    const next = loop[i + 1]
    const mid = { x: (current.x + next.x) * 0.5, y: (current.y + next.y) * 0.5 }
    ctx.quadraticCurveTo(current.x, current.y, mid.x, mid.y)
  }
  if (closePath) ctx.closePath()
}

const createTextureFromCanvas = (canvas, colorSpace = THREE.NoColorSpace) => {
  const tex = new THREE.CanvasTexture(canvas)
  tex.flipY = true
  tex.wrapS = THREE.ClampToEdgeWrapping
  tex.wrapT = THREE.ClampToEdgeWrapping
  tex.minFilter = THREE.LinearFilter
  tex.magFilter = THREE.LinearFilter
  tex.generateMipmaps = false
  tex.colorSpace = colorSpace
  tex.needsUpdate = true
  return tex
}

const createProceduralWaterNormalsTexture = () => {
  const size = 512
  const canvas = document.createElement('canvas')
  canvas.width = size
  canvas.height = size
  const ctx = canvas.getContext('2d')
  const img = ctx.createImageData(size, size)
  const data = img.data
  const latticeSize = 64
  const fract = (v) => v - Math.floor(v)
  const hash = (ix, iy) => fract(Math.sin(ix * 127.1 + iy * 311.7) * 43758.5453123)
  const smooth = (t) => t * t * (3.0 - 2.0 * t)
  const tileNoise = (x, y, scale = 1) => {
    const sx = x * scale
    const sy = y * scale
    const x0 = Math.floor(sx) % latticeSize
    const y0 = Math.floor(sy) % latticeSize
    const x1 = (x0 + 1) % latticeSize
    const y1 = (y0 + 1) % latticeSize
    const tx = smooth(fract(sx))
    const ty = smooth(fract(sy))
    const a = THREE.MathUtils.lerp(hash(x0, y0), hash(x1, y0), tx)
    const b = THREE.MathUtils.lerp(hash(x0, y1), hash(x1, y1), tx)
    return THREE.MathUtils.lerp(a, b, ty)
  }
  const sampleHeight = (u, v) => {
    const x = u * latticeSize
    const y = v * latticeSize
    const n1 = tileNoise(x, y, 1.0)
    const n2 = tileNoise(x, y, 2.0) * 0.55
    const n3 = tileNoise(x, y, 4.0) * 0.25
    return (n1 + n2 + n3) / 1.8
  }
  const step = 1 / size
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      const i = (y * size + x) * 4
      const u = x / size
      const v = y / size
      const hL = sampleHeight(u - step, v)
      const hR = sampleHeight(u + step, v)
      const hD = sampleHeight(u, v - step)
      const hU = sampleHeight(u, v + step)
      const nx = (hL - hR) * 1.35
      const ny = (hD - hU) * 1.35
      const nz = Math.sqrt(Math.max(0.0, 1.0 - nx * nx - ny * ny))
      data[i] = Math.round((nx * 0.5 + 0.5) * 255)
      data[i + 1] = Math.round((ny * 0.5 + 0.5) * 255)
      data[i + 2] = Math.round((nz * 0.5 + 0.5) * 255)
      data[i + 3] = 255
    }
  }
  ctx.putImageData(img, 0, 0)
  const tex = new THREE.CanvasTexture(canvas)
  tex.wrapS = THREE.RepeatWrapping
  tex.wrapT = THREE.RepeatWrapping
  tex.colorSpace = THREE.NoColorSpace
  tex.generateMipmaps = true
  tex.needsUpdate = true
  return tex
}

const sampleScalarGrid = (data, width, height, u, v) => {
  if (!data || !width || !height) return 0
  const x = THREE.MathUtils.clamp(u, 0, 1) * Math.max(0, width - 1)
  const y = THREE.MathUtils.clamp(v, 0, 1) * Math.max(0, height - 1)
  const x0 = Math.floor(x)
  const y0 = Math.floor(y)
  const x1 = Math.min(width - 1, x0 + 1)
  const y1 = Math.min(height - 1, y0 + 1)
  const tx = x - x0
  const ty = y - y0
  const i00 = y0 * width + x0
  const i10 = y0 * width + x1
  const i01 = y1 * width + x0
  const i11 = y1 * width + x1
  const a = THREE.MathUtils.lerp(data[i00] || 0, data[i10] || 0, tx)
  const b = THREE.MathUtils.lerp(data[i01] || 0, data[i11] || 0, tx)
  return THREE.MathUtils.lerp(a, b, ty)
}

const smoothstepValue = (edge0, edge1, x) => {
  const t = THREE.MathUtils.clamp((x - edge0) / Math.max(1e-6, edge1 - edge0), 0, 1)
  return t * t * (3 - 2 * t)
}

const sampleWaterFieldSmoothed = (u, v) => {
  const texelX = 1 / Math.max(1, WATER_HEIGHT_FIELD_RESOLUTION)
  const texelY = 1 / Math.max(1, WATER_HEIGHT_FIELD_RESOLUTION)
  const center = sampleScalarGrid(waterHeightFieldData, WATER_HEIGHT_FIELD_RESOLUTION, WATER_HEIGHT_FIELD_RESOLUTION, u, v)
  const left = sampleScalarGrid(waterHeightFieldData, WATER_HEIGHT_FIELD_RESOLUTION, WATER_HEIGHT_FIELD_RESOLUTION, u - texelX, v)
  const right = sampleScalarGrid(waterHeightFieldData, WATER_HEIGHT_FIELD_RESOLUTION, WATER_HEIGHT_FIELD_RESOLUTION, u + texelX, v)
  const down = sampleScalarGrid(waterHeightFieldData, WATER_HEIGHT_FIELD_RESOLUTION, WATER_HEIGHT_FIELD_RESOLUTION, u, v - texelY)
  const up = sampleScalarGrid(waterHeightFieldData, WATER_HEIGHT_FIELD_RESOLUTION, WATER_HEIGHT_FIELD_RESOLUTION, u, v + texelY)
  const blur = center * 0.42 + (left + right + down + up) * 0.145
  return THREE.MathUtils.lerp(center, blur, 0.72)
}

const sampleWaterSurfaceInfo = (u, v) => {
  const terrainH = sampleScalarGrid(terrainHeightData, terrainRenderState.width, terrainRenderState.height, u, v)
  const field = sampleWaterFieldSmoothed(u, v)
  const waterSurfaceY = exaggerateElevation(simulationState.hydro.waterLevelM)
  const fieldAmp = waterUniforms.uHeightFieldAmplitude.value
  const shorelineBlend = smoothstepValue(0.05, 0.9, field)
  const shorelineFeather = smoothstepValue(0.0, 0.22, field) * (1.0 - smoothstepValue(0.72, 0.98, field))
  const baseSurface = Math.max(waterSurfaceY, terrainH + field * fieldAmp)
  const weldedSurface = THREE.MathUtils.lerp(
    terrainH + 0.015,
    baseSurface + 0.065 - shorelineFeather * 0.018,
    shorelineBlend
  )
  return {
    terrainH,
    field,
    waterSurfaceY,
    weldedSurface
  }
}

const getWaterViewTarget = () => {
  const sizeX = terrainRenderState.width * terrainRenderState.cellSize
  const sizeY = terrainRenderState.height * terrainRenderState.cellSize
  const target = controls?.target || new THREE.Vector3(0, 0, 0)
  return {
    x: THREE.MathUtils.clamp((target.x / Math.max(sizeX, 1)) + 0.5, 0, 1),
    y: THREE.MathUtils.clamp(0.5 - (target.z / Math.max(sizeY, 1)), 0, 1)
  }
}

const getWaterGeometryProfile = (mode = 'webgl') => {
  const sizeX = terrainRenderState.width * terrainRenderState.cellSize
  const sizeY = terrainRenderState.height * terrainRenderState.cellSize
  const diag = Math.sqrt(sizeX * sizeX + sizeY * sizeY)
  const distance = camera ? camera.position.length() : diag * 1.8
  const ratio = distance / Math.max(diag, 1)
  let tier = 'far'
  let base = mode === 'webgpu' ? 156 : 288
  if (ratio < 1.2) {
    tier = 'near'
    base = mode === 'webgpu' ? 272 : 416
  } else if (ratio < 1.85) {
    tier = 'mid'
    base = mode === 'webgpu' ? 224 : 336
  }
  const aspect = Math.max(terrainRenderState.width, terrainRenderState.height, 1)
  const segX = Math.max(24, Math.round((terrainRenderState.width / aspect) * base))
  const segY = Math.max(24, Math.round((terrainRenderState.height / aspect) * base))
  return {
    tier,
    segX,
    segY,
    key: `${tier}:${segX}x${segY}`,
    label: `${mode === 'webgpu' ? 'WebGPU' : 'WebGL'} ${tier} ${segX}x${segY}`
  }
}

const buildAdaptiveAxisCoords = (segments, focus, strength) => {
  const coords = new Float32Array(segments + 1)
  const weights = new Float32Array(segments)
  const sigma = 0.18
  let sum = 0
  for (let i = 0; i < segments; i++) {
    const mid = (i + 0.5) / segments
    const bias = Math.exp(-Math.pow(mid - focus, 2) / (2 * sigma * sigma))
    const importance = 1.0 + strength * bias
    const step = 1.0 / importance
    weights[i] = step
    sum += step
  }
  let acc = 0
  coords[0] = 0
  for (let i = 0; i < segments; i++) {
    acc += weights[i] / sum
    coords[i + 1] = i === segments - 1 ? 1 : acc
  }
  return coords
}

const createAdaptiveWaterGeometry = ({ staticSurface = false } = {}) => {
  const sizeX = terrainRenderState.width * terrainRenderState.cellSize
  const sizeY = terrainRenderState.height * terrainRenderState.cellSize
  const profile = getWaterGeometryProfile(staticSurface ? 'webgpu' : 'webgl')
  const vertexCount = (profile.segX + 1) * (profile.segY + 1)
  const positions = new Float32Array(vertexCount * 3)
  const uvs = new Float32Array(vertexCount * 2)
  const indexCount = profile.segX * profile.segY * 6
  const indices = vertexCount > 65535 ? new Uint32Array(indexCount) : new Uint16Array(indexCount)
  let ptr = 0
  let uvPtr = 0
  for (let iy = 0; iy <= profile.segY; iy++) {
    const v = iy / Math.max(1, profile.segY)
    const z = (0.5 - v) * sizeY
    for (let ix = 0; ix <= profile.segX; ix++) {
      const u = ix / Math.max(1, profile.segX)
      const x = (u - 0.5) * sizeX
      const surface = staticSurface ? sampleWaterSurfaceInfo(u, v).weldedSurface : 0
      positions[ptr++] = x
      positions[ptr++] = surface
      positions[ptr++] = z
      uvs[uvPtr++] = u
      uvs[uvPtr++] = v
    }
  }
  let indexPtr = 0
  for (let iy = 0; iy < profile.segY; iy++) {
    for (let ix = 0; ix < profile.segX; ix++) {
      const a = iy * (profile.segX + 1) + ix
      const b = a + 1
      const c = a + profile.segX + 1
      const d = c + 1
      indices[indexPtr++] = a
      indices[indexPtr++] = b
      indices[indexPtr++] = c
      indices[indexPtr++] = b
      indices[indexPtr++] = d
      indices[indexPtr++] = c
    }
  }
  const geom = new THREE.BufferGeometry()
  geom.setAttribute('position', new THREE.BufferAttribute(positions, 3))
  geom.setAttribute('uv', new THREE.BufferAttribute(uvs, 2))
  geom.setIndex(new THREE.BufferAttribute(indices, 1))
  geom.computeVertexNormals()
  geom.userData.waterSurfaceY = exaggerateElevation(simulationState.hydro.waterLevelM)
  geom.userData.profile = profile
  return geom
}

const createWebGpuWaterGeometry = () => createAdaptiveWaterGeometry({ staticSurface: true })

const syncWebGpuCamera = () => {
  if (!camera || !webgpuCamera) return
  webgpuCamera.copy(camera)
  webgpuCamera.position.copy(camera.position)
  webgpuCamera.quaternion.copy(camera.quaternion)
  webgpuCamera.scale.copy(camera.scale)
  webgpuCamera.projectionMatrix.copy(camera.projectionMatrix)
  webgpuCamera.projectionMatrixInverse.copy(camera.projectionMatrixInverse)
  webgpuCamera.updateMatrixWorld(true)
}

const resizeWebGpuOverlay = () => {
  if (!webgpuRenderer || !webgpuCamera || !containerRef.value) return
  const w = containerRef.value.clientWidth
  const h = containerRef.value.clientHeight
  webgpuRenderer.setPixelRatio(webgpuOverlayPixelRatioApplied || ui.waterTech.overlayPixelRatio || 1)
  webgpuRenderer.setSize(w, h)
  webgpuCamera.aspect = w / Math.max(1, h)
  webgpuCamera.updateProjectionMatrix()
}

const getAdaptiveWebGpuOverlayPixelRatio = () => {
  const dpr = typeof window === 'undefined' ? 1 : (window.devicePixelRatio || 1)
  const fps = Number(ui.fps || 0)
  let pixelRatio = Math.min(dpr, WEBGPU_OVERLAY_MAX_PIXEL_RATIO)
  if (!simulationState.render.showFlowEffect) pixelRatio -= 0.08
  if (fps > 0 && fps < 30) pixelRatio -= 0.12
  if (fps > 0 && fps < 20) pixelRatio -= 0.16
  if (fps > 0 && fps < 12) pixelRatio -= 0.18
  return THREE.MathUtils.clamp(pixelRatio, WEBGPU_OVERLAY_MIN_PIXEL_RATIO, WEBGPU_OVERLAY_MAX_PIXEL_RATIO)
}

const getAdaptiveWebGpuOverlayInterval = () => {
  if (!simulationState.render.showWater) return Number.POSITIVE_INFINITY
  const fps = Number(ui.fps || 0)
  let interval = WEBGPU_OVERLAY_RENDER_INTERVAL
  if (fps > 0 && fps < 28) interval += 1
  if (fps > 0 && fps < 18) interval += 1
  if (fps > 0 && fps < 12) interval += 1
  return Math.max(1, interval)
}

const syncWebGpuOverlayQuality = (force = false) => {
  const nextPixelRatio = getAdaptiveWebGpuOverlayPixelRatio()
  const nextInterval = getAdaptiveWebGpuOverlayInterval()
  ui.waterTech.overlayRenderInterval = Number.isFinite(nextInterval) ? nextInterval : 0
  ui.waterTech.overlayPixelRatio = nextPixelRatio
  if (!webgpuRenderer || !containerRef.value) return
  if (!force && Math.abs(nextPixelRatio - webgpuOverlayPixelRatioApplied) < 0.05) return
  webgpuOverlayPixelRatioApplied = nextPixelRatio
  resizeWebGpuOverlay()
}

const createWaterSceneColorTarget = (width, height) => {
  const rt = new THREE.WebGLRenderTarget(width, height, {
    depthBuffer: true,
    stencilBuffer: false,
    minFilter: THREE.LinearFilter,
    magFilter: THREE.LinearFilter,
    wrapS: THREE.ClampToEdgeWrapping,
    wrapT: THREE.ClampToEdgeWrapping
  })
  rt.texture.generateMipmaps = false
  rt.texture.colorSpace = THREE.SRGBColorSpace
  if (renderer?.capabilities?.isWebGL2) {
    rt.samples = WATER_REFLECTION_MAX_SAMPLES
  }
  return rt
}

const getAdaptiveWaterReflectionScale = () => {
  const fps = Number(ui.fps || 0)
  let scale = WATER_REFLECTION_RESOLUTION_SCALE
  if (fps > 0 && fps < 30) scale -= 0.08
  if (fps > 0 && fps < 20) scale -= 0.1
  return THREE.MathUtils.clamp(scale, 0.42, WATER_REFLECTION_RESOLUTION_SCALE)
}

const getAdaptiveWaterReflectionInterval = () => {
  const fps = Number(ui.fps || 0)
  let interval = WATER_REFLECTION_INTERVAL
  if (fps > 0 && fps < 28) interval += 1
  if (fps > 0 && fps < 18) interval += 1
  return Math.max(1, interval)
}

const ensureWaterSceneColorTargets = () => {
  if (!renderer || !containerRef.value) return
  const scale = getAdaptiveWaterReflectionScale()
  const width = Math.max(2, Math.round(containerRef.value.clientWidth * scale))
  const height = Math.max(2, Math.round(containerRef.value.clientHeight * scale))
  const needsResize = waterSceneColorTargets.length !== 2
    || waterSceneColorTargets[0].width !== width
    || waterSceneColorTargets[0].height !== height
  if (!needsResize) return
  disposeWaterSceneColorTargets()
  waterSceneColorTargets = [createWaterSceneColorTarget(width, height), createWaterSceneColorTarget(width, height)]
  waterSceneColorIndex = 0
  waterSceneColorFrame = 0
  waterUniforms.uSceneColorTex.value = waterSceneColorTargets[0].texture
  waterUniforms.uPrevSceneColorTex.value = waterSceneColorTargets[1].texture
  waterUniforms.uSceneTexSize.value.set(width, height)
}

const disposeWaterSceneColorTargets = () => {
  for (const rt of waterSceneColorTargets) rt?.dispose?.()
  waterSceneColorTargets = []
  waterSceneColorIndex = 0
  waterSceneColorFrame = 0
  waterUniforms.uSceneColorTex.value = null
  waterUniforms.uPrevSceneColorTex.value = null
  waterUniforms.uSceneTexSize.value.set(1, 1)
}

const renderWaterSceneReflections = () => {
  if (!renderer || !scene || !camera || !waterMesh || ui.waterTech.activeMode !== 'webgl-heightfield') return
  ensureWaterSceneColorTargets()
  if (waterSceneColorTargets.length !== 2) return
  waterSceneColorFrame += 1
  const interval = getAdaptiveWaterReflectionInterval()
  if (waterSceneColorFrame % interval !== 0) return
  const currentIndex = waterSceneColorIndex
  const prevIndex = (waterSceneColorIndex + 1) % 2
  const target = waterSceneColorTargets[currentIndex]
  const prevTarget = renderer.getRenderTarget()
  const wasVisible = waterMesh.visible
  waterMesh.visible = false
  renderer.setRenderTarget(target)
  renderer.clear(true, true, true)
  renderer.render(scene, camera)
  renderer.setRenderTarget(prevTarget)
  waterMesh.visible = wasVisible
  waterUniforms.uSceneColorTex.value = target.texture
  waterUniforms.uPrevSceneColorTex.value = waterSceneColorTargets[prevIndex].texture
  waterUniforms.uSceneTexSize.value.set(target.width, target.height)
  waterSceneColorIndex = prevIndex
}

const getAdaptiveWaterSimulationPasses = () => {
  if (!simulationState.render.showWater) return 0
  const fps = Number(ui.fps || 0)
  if (fps > 0 && fps < 16) return 1
  return WATER_SIM_PASSES
}

const createWaterSimRenderTarget = () => {
  const rt = new THREE.WebGLRenderTarget(WATER_SIM_RESOLUTION, WATER_SIM_RESOLUTION, {
    depthBuffer: false,
    stencilBuffer: false,
    minFilter: THREE.LinearFilter,
    magFilter: THREE.LinearFilter,
    wrapS: THREE.ClampToEdgeWrapping,
    wrapT: THREE.ClampToEdgeWrapping,
    format: THREE.RGBAFormat,
    type: THREE.UnsignedByteType
  })
  rt.texture.generateMipmaps = false
  rt.texture.colorSpace = THREE.NoColorSpace
  return rt
}

const resetWaterSimulationTargets = () => {
  if (!renderer || !waterSimTargets.length) return
  const prevTarget = renderer.getRenderTarget()
  const prevColor = renderer.getClearColor(new THREE.Color())
  const prevAlpha = renderer.getClearAlpha()
  renderer.setClearColor(0x808080, 1)
  for (const rt of waterSimTargets) {
    renderer.setRenderTarget(rt)
    renderer.clear(true, false, false)
  }
  renderer.setRenderTarget(prevTarget)
  renderer.setClearColor(prevColor, prevAlpha)
  waterSimIndex = 0
  waterUniforms.uDynamicHeightTex.value = waterSimTargets[waterSimIndex]?.texture || null
}

const disposeWaterSimulation = () => {
  for (const rt of waterSimTargets) rt?.dispose?.()
  waterSimTargets = []
  if (waterSimMaterial) waterSimMaterial.dispose()
  if (waterSimQuad) waterSimQuad.geometry?.dispose?.()
  waterSimMaterial = null
  waterSimQuad = null
  waterSimScene = null
  waterSimCamera = null
  waterSimIndex = 0
  waterSimLastTime = 0
  waterUniforms.uDynamicHeightTex.value = null
}

const initWaterSimulation = (baseFieldTex, flowTex) => {
  if (!renderer || !baseFieldTex || !flowTex) return
  disposeWaterSimulation()

  waterSimTargets = [createWaterSimRenderTarget(), createWaterSimRenderTarget()]
  waterSimScene = new THREE.Scene()
  waterSimCamera = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1)
  waterSimMaterial = new THREE.ShaderMaterial({
    uniforms: {
      uCurrTex: { value: waterSimTargets[0].texture },
      uBaseFieldTex: { value: baseFieldTex },
      uFlowTex: { value: flowTex },
      uTexel: { value: new THREE.Vector2(1 / WATER_SIM_RESOLUTION, 1 / WATER_SIM_RESOLUTION) },
      uTime: { value: 0 },
      uDelta: { value: 1 / 60 },
      uFlowSpeed: { value: simulationState.hydro.flowSpeedMS }
    },
    vertexShader: `
      varying vec2 vUv;
      void main() {
        vUv = uv;
        gl_Position = vec4(position.xy, 0.0, 1.0);
      }
    `,
    fragmentShader: `
      varying vec2 vUv;
      uniform sampler2D uCurrTex;
      uniform sampler2D uBaseFieldTex;
      uniform sampler2D uFlowTex;
      uniform vec2 uTexel;
      uniform float uTime;
      uniform float uDelta;
      uniform float uFlowSpeed;

      float decodeWave(sampler2D tex, vec2 uv) {
        return texture2D(tex, uv).r * 2.0 - 1.0;
      }

      void main() {
        float mask = texture2D(uBaseFieldTex, vUv).r;
        if (mask < 0.01) {
          gl_FragColor = vec4(0.5, 0.5, 0.5, 1.0);
          return;
        }

        float center = decodeWave(uCurrTex, vUv);
        float north = decodeWave(uCurrTex, vUv + vec2(0.0, uTexel.y));
        float south = decodeWave(uCurrTex, vUv - vec2(0.0, uTexel.y));
        float east = decodeWave(uCurrTex, vUv + vec2(uTexel.x, 0.0));
        float west = decodeWave(uCurrTex, vUv - vec2(uTexel.x, 0.0));
        vec2 flow = texture2D(uFlowTex, vUv).rg * 2.0 - 1.0;
        float flowStrength = clamp(length(flow), 0.0, 1.0);
        vec2 flowDir = flowStrength > 0.0001 ? normalize(flow) : vec2(0.0, 1.0);
        float lap = (north + south + east + west - 4.0 * center);
        float next = center * 0.985 + lap * (0.22 + flowStrength * 0.12);
        float disturbance = sin(dot(vUv * vec2(260.0, 260.0), flowDir) - uTime * (1.8 + flowStrength * 4.5) * max(0.5, uFlowSpeed));
        float cross = sin(dot(vUv * vec2(180.0, 220.0), vec2(-flowDir.y, flowDir.x)) + uTime * (1.2 + flowStrength * 2.4));
        next += disturbance * cross * 0.010 * mask * (0.35 + flowStrength * 0.65);
        next *= mix(0.86, 0.985, mask);
        next = clamp(next, -1.0, 1.0);
        float encoded = next * 0.5 + 0.5;
        gl_FragColor = vec4(encoded, encoded, encoded, 1.0);
      }
    `,
    depthWrite: false,
    depthTest: false
  })

  waterSimQuad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), waterSimMaterial)
  waterSimScene.add(waterSimQuad)
  resetWaterSimulationTargets()
}

const updateWaterSimulation = (timeSec) => {
  if (!renderer || !waterSimMaterial || waterSimTargets.length !== 2) return
  const simPasses = getAdaptiveWaterSimulationPasses()
  ui.waterTech.simPasses = simPasses
  if (simPasses <= 0) return
  const delta = waterSimLastTime > 0 ? Math.min(0.05, Math.max(1 / 240, timeSec - waterSimLastTime)) : 1 / 60
  waterSimLastTime = timeSec
  const prevTarget = renderer.getRenderTarget()
  const passDelta = delta / simPasses
  for (let pass = 0; pass < simPasses; pass++) {
    const curr = waterSimTargets[waterSimIndex]
    const next = waterSimTargets[1 - waterSimIndex]
    waterSimMaterial.uniforms.uCurrTex.value = curr.texture
    waterSimMaterial.uniforms.uTime.value = timeSec + pass * passDelta
    waterSimMaterial.uniforms.uDelta.value = passDelta
    waterSimMaterial.uniforms.uFlowSpeed.value = simulationState.hydro.flowSpeedMS
    renderer.setRenderTarget(next)
    renderer.render(waterSimScene, waterSimCamera)
    waterSimIndex = 1 - waterSimIndex
  }
  renderer.setRenderTarget(prevTarget)
  waterUniforms.uDynamicHeightTex.value = waterSimTargets[waterSimIndex].texture
}

const buildBezierShoreTextures = async (maskUrl) => {
  const { width, height, pixels } = await loadImagePixels(maskUrl)
  const mask = new Uint8Array(width * height)
  for (let i = 0; i < mask.length; i++) {
    const alpha = pixels[i * 4 + 3] || pixels[i * 4]
    mask[i] = alpha >= 128 ? 1 : 0
  }

  const loops = extractBoundaryLoops(mask, width, height)
    .map((loop) => simplifyLoop(loop, 4))
    .filter((loop) => loop.length >= 6)

  const texW = 1024
  const texH = Math.max(1024, Math.round((height / Math.max(1, width)) * 1024))
  const scaleX = texW / width
  const scaleY = texH / height

  const smoothstepJs = (edge0, edge1, x) => {
    const t = THREE.MathUtils.clamp((x - edge0) / Math.max(1e-6, edge1 - edge0), 0, 1)
    return t * t * (3 - 2 * t)
  }

  const createSignedDistanceMaskCanvas = (alphaCanvas, featherPx = 5.0) => {
    const canvas = document.createElement('canvas')
    canvas.width = alphaCanvas.width
    canvas.height = alphaCanvas.height
    const ctx = alphaCanvas.getContext('2d')
    const { data } = ctx.getImageData(0, 0, alphaCanvas.width, alphaCanvas.height)
    const pixelCount = alphaCanvas.width * alphaCanvas.height
    const occupancy = new Uint8Array(pixelCount)
    for (let i = 0; i < pixelCount; i++) {
      occupancy[i] = data[i * 4 + 3] >= 12 ? 1 : 0
    }

    const boundary = new Uint8Array(pixelCount)
    for (let y = 0; y < alphaCanvas.height; y++) {
      for (let x = 0; x < alphaCanvas.width; x++) {
        const idx = y * alphaCanvas.width + x
        const inside = occupancy[idx]
        const left = x > 0 ? occupancy[idx - 1] : inside
        const right = x < alphaCanvas.width - 1 ? occupancy[idx + 1] : inside
        const up = y > 0 ? occupancy[idx - alphaCanvas.width] : inside
        const down = y < alphaCanvas.height - 1 ? occupancy[idx + alphaCanvas.width] : inside
        if (inside !== left || inside !== right || inside !== up || inside !== down) {
          boundary[idx] = 1
        }
      }
    }

    const inf = 1e9
    const diag = Math.SQRT2
    const distance = new Float32Array(pixelCount)
    distance.fill(inf)
    for (let i = 0; i < pixelCount; i++) {
      if (boundary[i]) distance[i] = 0
    }

    for (let y = 0; y < alphaCanvas.height; y++) {
      for (let x = 0; x < alphaCanvas.width; x++) {
        const idx = y * alphaCanvas.width + x
        let d = distance[idx]
        if (x > 0) d = Math.min(d, distance[idx - 1] + 1)
        if (y > 0) d = Math.min(d, distance[idx - alphaCanvas.width] + 1)
        if (x > 0 && y > 0) d = Math.min(d, distance[idx - alphaCanvas.width - 1] + diag)
        if (x < alphaCanvas.width - 1 && y > 0) d = Math.min(d, distance[idx - alphaCanvas.width + 1] + diag)
        distance[idx] = d
      }
    }
    for (let y = alphaCanvas.height - 1; y >= 0; y--) {
      for (let x = alphaCanvas.width - 1; x >= 0; x--) {
        const idx = y * alphaCanvas.width + x
        let d = distance[idx]
        if (x < alphaCanvas.width - 1) d = Math.min(d, distance[idx + 1] + 1)
        if (y < alphaCanvas.height - 1) d = Math.min(d, distance[idx + alphaCanvas.width] + 1)
        if (x < alphaCanvas.width - 1 && y < alphaCanvas.height - 1) d = Math.min(d, distance[idx + alphaCanvas.width + 1] + diag)
        if (x > 0 && y < alphaCanvas.height - 1) d = Math.min(d, distance[idx + alphaCanvas.width - 1] + diag)
        distance[idx] = d
      }
    }

    const resultCtx = canvas.getContext('2d')
    const image = resultCtx.createImageData(alphaCanvas.width, alphaCanvas.height)
    for (let i = 0; i < pixelCount; i++) {
      const signedDistance = occupancy[i] ? distance[i] : -distance[i]
      const alpha = Math.round(smoothstepJs(-featherPx * 0.9, featherPx, signedDistance) * 255)
      const o = i * 4
      image.data[o] = 255
      image.data[o + 1] = 255
      image.data[o + 2] = 255
      image.data[o + 3] = alpha
    }
    resultCtx.putImageData(image, 0, 0)
    return canvas
  }

  const sourceMaskCanvas = document.createElement('canvas')
  sourceMaskCanvas.width = width
  sourceMaskCanvas.height = height
  const sourceMaskCtx = sourceMaskCanvas.getContext('2d')
  const sourceMaskImage = sourceMaskCtx.createImageData(width, height)
  for (let i = 0; i < mask.length; i++) {
    const alpha = mask[i] ? 255 : 0
    const o = i * 4
    sourceMaskImage.data[o] = 255
    sourceMaskImage.data[o + 1] = 255
    sourceMaskImage.data[o + 2] = 255
    sourceMaskImage.data[o + 3] = alpha
  }
  sourceMaskCtx.putImageData(sourceMaskImage, 0, 0)

  const bezierFillCanvas = document.createElement('canvas')
  bezierFillCanvas.width = texW
  bezierFillCanvas.height = texH
  const bezierFillCtx = bezierFillCanvas.getContext('2d')
  bezierFillCtx.clearRect(0, 0, texW, texH)
  bezierFillCtx.fillStyle = '#ffffff'
  for (const loop of loops) {
    drawBezierLoop(bezierFillCtx, loop, scaleX, scaleY, true)
    bezierFillCtx.fill()
  }

  const mergedMaskCanvas = document.createElement('canvas')
  mergedMaskCanvas.width = texW
  mergedMaskCanvas.height = texH
  const mergedMaskCtx = mergedMaskCanvas.getContext('2d')
  mergedMaskCtx.imageSmoothingEnabled = true
  mergedMaskCtx.drawImage(sourceMaskCanvas, 0, 0, texW, texH)
  mergedMaskCtx.globalCompositeOperation = 'lighter'
  mergedMaskCtx.drawImage(bezierFillCanvas, 0, 0)
  mergedMaskCtx.globalCompositeOperation = 'source-over'
  const sdfMaskCanvas = createSignedDistanceMaskCanvas(mergedMaskCanvas, 4.5)

  const edgeCanvas = document.createElement('canvas')
  edgeCanvas.width = texW
  edgeCanvas.height = texH
  const edgeCtx = edgeCanvas.getContext('2d')
  edgeCtx.clearRect(0, 0, texW, texH)
  edgeCtx.strokeStyle = 'rgba(155, 210, 225, 0.55)'
  edgeCtx.lineWidth = 2
  edgeCtx.shadowColor = 'rgba(120, 220, 255, 0.45)'
  edgeCtx.shadowBlur = 4
  edgeCtx.lineJoin = 'round'
  edgeCtx.lineCap = 'round'
  for (const loop of loops) {
    drawBezierLoop(edgeCtx, loop, scaleX, scaleY, true)
    edgeCtx.stroke()
  }

  return {
    smoothMaskTexture: createTextureFromCanvas(sdfMaskCanvas, THREE.NoColorSpace),
    shorelineTexture: createTextureFromCanvas(edgeCanvas, THREE.SRGBColorSpace)
  }
}

const getDefaultFlowTexture = () => {
  if (defaultFlowTexture) return defaultFlowTexture
  const data = new Uint8Array([128, 128, 0, 255])
  defaultFlowTexture = new THREE.DataTexture(data, 1, 1, THREE.RGBAFormat)
  defaultFlowTexture.flipY = true
  defaultFlowTexture.wrapS = THREE.ClampToEdgeWrapping
  defaultFlowTexture.wrapT = THREE.ClampToEdgeWrapping
  defaultFlowTexture.minFilter = THREE.NearestFilter
  defaultFlowTexture.magFilter = THREE.NearestFilter
  defaultFlowTexture.generateMipmaps = false
  defaultFlowTexture.colorSpace = THREE.NoColorSpace
  defaultFlowTexture.needsUpdate = true
  return defaultFlowTexture
}

const parseBboxValue = (bbox) => {
  if (Array.isArray(bbox) && bbox.length === 4) {
    return bbox.map((v) => Number(v))
  }
  if (typeof bbox === 'string') {
    return bbox.split(',').map((v) => Number(v.trim()))
  }
  return null
}

const lonLatToGlobalPixel = (lon, lat, zoom, matrixSet) => {
  const clampedLat = Math.max(-85.05112878, Math.min(85.05112878, Number(lat)))
  const wrappedLon = ((((Number(lon) + 180) % 360) + 360) % 360) - 180
  const tileSize = 256

  if (matrixSet === 'WEB_MERCATOR') {
    const n = 2 ** zoom
    const x = ((wrappedLon + 180) / 360) * n * tileSize
    const latRad = (clampedLat * Math.PI) / 180
    const y = ((1 - Math.log(Math.tan(latRad) + 1 / Math.cos(latRad)) / Math.PI) / 2) * n * tileSize
    return { x, y }
  }

  const width = matrixSet === 'GWC_EPSG_4326' ? 2 ** (zoom + 1) : 2 ** zoom
  const height =
    zoom === 0
      ? 1
      : matrixSet === 'EPSG_4326' || matrixSet === 'EPSG_4490'
        ? 2 ** (zoom - 1)
        : 2 ** zoom
  const x = ((wrappedLon + 180) / 360) * width * tileSize
  const y = ((90 - clampedLat) / 180) * height * tileSize
  return { x, y }
}

const loadAlignedImageryTexture = async () => {
  if (!imageryCanPreview.value || !imageryAssetUrl.value || !imageryMetaUrl.value) return null
  const metaRes = await fetch(imageryMetaUrl.value)
  if (!metaRes.ok) {
    return loadTexture(imageryAssetUrl.value, { kind: 'color' })
  }
  const meta = await metaRes.json()
  const bboxRequested = parseBboxValue(meta?.bboxRequested)
  const tileRange = meta?.tileRange
  const matrixSet = meta?.matrixSet
  const zoom = Number(meta?.zoom)
  if (!bboxRequested || bboxRequested.length !== 4 || !tileRange || !matrixSet || !Number.isFinite(zoom)) {
    return loadTexture(imageryAssetUrl.value, { kind: 'color' })
  }

  const img = await new Promise((resolve, reject) => {
    const image = new Image()
    image.crossOrigin = 'anonymous'
    image.onload = () => resolve(image)
    image.onerror = reject
    image.src = imageryAssetUrl.value
  })

  const [reqMinLon, reqMinLat, reqMaxLon, reqMaxLat] = bboxRequested
  const pxMin = lonLatToGlobalPixel(reqMinLon, reqMaxLat, zoom, matrixSet)
  const pxMax = lonLatToGlobalPixel(reqMaxLon, reqMinLat, zoom, matrixSet)
  const originX = Number(tileRange.minX) * 256
  const originY = Number(tileRange.minY) * 256
  const sx = pxMin.x - originX
  const sy = pxMin.y - originY
  const sw = pxMax.x - pxMin.x
  const sh = pxMax.y - pxMin.y
  if (!Number.isFinite(sx) || !Number.isFinite(sy) || !Number.isFinite(sw) || !Number.isFinite(sh) || sw <= 0 || sh <= 0) {
    return loadTexture(imageryAssetUrl.value, { kind: 'color' })
  }

  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(sw))
  canvas.height = Math.max(1, Math.round(sh))
  const ctx = canvas.getContext('2d')
  ctx.drawImage(img, sx, sy, sw, sh, 0, 0, canvas.width, canvas.height)

  const tex = new THREE.CanvasTexture(canvas)
  tex.wrapS = THREE.ClampToEdgeWrapping
  tex.wrapT = THREE.ClampToEdgeWrapping
  tex.flipY = true
  tex.minFilter = THREE.LinearFilter
  tex.magFilter = THREE.LinearFilter
  tex.generateMipmaps = false
  tex.colorSpace = THREE.SRGBColorSpace
  const maxA = renderer?.capabilities?.getMaxAnisotropy?.() || 1
  tex.anisotropy = Math.max(1, maxA)
  return tex
}

const buildTerrain = async () => {
  if (ui.actions.includes('STEP1_HEIGHTMAP')) return
  if (!ui.meta?.assets?.heightmap || !ui.meta?.assets?.demMeta) return
  const rr = await fetch(ui.meta.assets.demMeta)
  if (!rr.ok) return
  const demMeta = await rr.json()
  const img = await new Promise((resolve, reject) => {
    const i = new Image()
    i.crossOrigin = 'anonymous'
    i.onload = () => resolve(i)
    i.onerror = reject
    i.src = ui.meta.assets.heightmap
  })

  const w = demMeta.width
  const h = demMeta.height
  const min = demMeta.elevationMin
  const max = demMeta.elevationMax
  const sizeX = w * demMeta.cellSize
  const sizeY = h * demMeta.cellSize

  terrainRenderState.min = min
  terrainRenderState.max = max
  terrainRenderState.crs = demMeta.crs ?? ''
  terrainRenderState.minX = demMeta.minX ?? 0
  terrainRenderState.minY = demMeta.minY ?? 0
  terrainRenderState.maxX = demMeta.maxX ?? 0
  terrainRenderState.maxY = demMeta.maxY ?? 0
  terrainRenderState.width = w
  terrainRenderState.height = h
  terrainRenderState.cellSize = demMeta.cellSize
  terrainRenderState.sizeX = sizeX
  terrainRenderState.sizeY = sizeY
  waterUniforms.uElevationMin.value = min
  waterUniforms.uElevationMax.value = max
  waterUniforms.uTerrainExaggeration.value = TERRAIN_EXAGGERATION
  waterUniforms.uWaterLevel.value = exaggerateElevation(simulationState.hydro.waterLevelM)

  if (terrainHeightTexture) {
    terrainHeightTexture.dispose()
    terrainHeightTexture = null
  }
  terrainHeightTexture = await loadTexture(ui.meta.assets.heightmap, { kind: 'data' })
  waterUniforms.uTerrainHeightTex.value = terrainHeightTexture

  const canvas = document.createElement('canvas')
  canvas.width = img.width
  canvas.height = img.height
  const ctx = canvas.getContext('2d')
  ctx.drawImage(img, 0, 0)
  const pixels = ctx.getImageData(0, 0, img.width, img.height).data

  const geom = new THREE.PlaneGeometry(sizeX, sizeY, w - 1, h - 1)
  const pos = geom.attributes.position
  terrainHeightData = new Float32Array(w * h)

  for (let iy = 0; iy < h; iy++) {
    for (let ix = 0; ix < w; ix++) {
      const p = (iy * w + ix) * 4
      const r = pixels[p]
      const g = pixels[p + 1]
      const v16 = r * 256 + g
      const t = v16 / 65535.0
      const z = min + t * (max - min)
      const idx = iy * w + ix
      const ez = exaggerateElevation(z)
      terrainHeightData[idx] = ez
      pos.setZ(idx, ez)
    }
  }
  geom.rotateX(-Math.PI / 2)
  geom.computeVertexNormals()

  const mat = new THREE.MeshStandardMaterial({
    color: '#7a6a56',
    roughness: 1,
    metalness: 0.04,
    flatShading: false
  })
  if (terrainMesh) {
    scene.remove(terrainMesh)
    terrainMesh.geometry.dispose()
    terrainMesh.material.dispose()
  }
  if (imageryTexture) {
    imageryTexture.dispose()
    imageryTexture = null
  }
  loadedImageryKey = ''
  terrainMaterial = mat
  terrainMesh = new THREE.Mesh(geom, mat)
  terrainMesh.castShadow = true
  terrainMesh.receiveShadow = true
  scene.add(terrainMesh)
  if (imageryCanPreview.value) {
    try {
      const tex = await loadAlignedImageryTexture()
      if (tex) {
        imageryTexture = tex
        loadedImageryKey = currentImageryKey.value
      }
    } catch {
    }
  }
  applyTerrainVisibility()
  applyImageryOverlay()
  if (fillLight) fillLight.target = terrainMesh
  if (sunLight) sunLight.target = terrainMesh
}

const disposeWaterMesh = () => {
  if (!waterMesh) return
  scene?.remove?.(waterMesh)
  waterMesh.geometry?.dispose?.()
  waterMesh.material?.dispose?.()
  waterMesh = null
}

const collectFlowCandidates = () => {
  const flowCandidates = []
  if (!ui.actions.includes('STEP4_FLOW_ENHANCE') && ui.meta?.assets?.flowmapEnhanced) flowCandidates.push(ui.meta.assets.flowmapEnhanced)
  if (simulationState.data.flowModel === 'DINF' && ui.meta?.assets?.flowmapDinf) flowCandidates.push(ui.meta.assets.flowmapDinf)
  if (simulationState.data.flowModel === 'D8' && ui.meta?.assets?.flowmapD8) flowCandidates.push(ui.meta.assets.flowmapD8)
  if (ui.meta?.assets?.flowmapD8) flowCandidates.push(ui.meta.assets.flowmapD8)
  if (ui.meta?.assets?.flowmapDinf) flowCandidates.push(ui.meta.assets.flowmapDinf)
  return flowCandidates
}

const loadWaterFlowTexture = async () => {
  for (const url of collectFlowCandidates()) {
    try {
      return await loadTexture(url, { kind: 'data' })
    } catch {
    }
  }
  logLine('flowmap unavailable, fallback to neutral flow texture')
  return getDefaultFlowTexture()
}

const syncWaterUniformTextures = (resources) => {
  waterUniforms.uMaskTex.value = resources.maskTex
  waterUniforms.uFlowTex.value = resources.flowTex
  waterUniforms.uHeightFieldTex.value = resources.heightFieldTex
  waterUniforms.uSmoothMaskTex.value = resources.smoothMaskTex || resources.maskTex
  waterUniforms.uShorelineTex.value = resources.shorelineTex || resources.maskTex
  waterUniforms.uWaterNormalTex.value = waterNormalsTexture
  waterUniforms.uHeightFieldTexel.value.set(1 / WATER_HEIGHT_FIELD_RESOLUTION, 1 / WATER_HEIGHT_FIELD_RESOLUTION)
  waterUniforms.uSimTexel.value.set(1 / WATER_SIM_RESOLUTION, 1 / WATER_SIM_RESOLUTION)
}

const prepareWaterResources = async () => {
  if (!waterNormalsTexture) {
    waterNormalsTexture = createProceduralWaterNormalsTexture()
  }
  let maskTex = null
  try {
    maskTex = await loadTexture(ui.meta.assets.mask, { kind: 'mask' })
  } catch {
    return null
  }
  if (waterHeightFieldTexture) {
    waterHeightFieldTexture.dispose()
    waterHeightFieldTexture = null
  }
  waterHeightFieldData = null
  if (smoothWaterMaskTexture) {
    smoothWaterMaskTexture.dispose()
    smoothWaterMaskTexture = null
  }
  if (shorelineHighlightTexture) {
    shorelineHighlightTexture.dispose()
    shorelineHighlightTexture = null
  }
  try {
    waterHeightFieldTexture = await buildWaterHeightFieldTexture(ui.meta.assets.mask)
  } catch {
    waterHeightFieldTexture = null
  }
  try {
    const shorelineTextures = await buildBezierShoreTextures(ui.meta.assets.mask)
    smoothWaterMaskTexture = shorelineTextures.smoothMaskTexture
    shorelineHighlightTexture = shorelineTextures.shorelineTexture
  } catch {
    smoothWaterMaskTexture = null
    shorelineHighlightTexture = null
  }
  if (!waterHeightFieldTexture) {
    logLine('water height field unavailable, fallback to base wave only')
  }
  const flowTex = await loadWaterFlowTexture()
  const resources = {
    maskTex,
    flowTex,
    heightFieldTex: waterHeightFieldTexture,
    smoothMaskTex: smoothWaterMaskTexture,
    shorelineTex: shorelineHighlightTexture
  }
  syncWaterUniformTextures(resources)
  return resources
}

const createWebGLHeightfieldWater = (resources) => {
  initWaterSimulation(resources.heightFieldTex, resources.flowTex)
  const geom = createAdaptiveWaterGeometry({ staticSurface: false })
  const profile = geom.userData.profile
  waterGeometryProfileKey = `webgl:${profile?.key || 'default'}`
  ui.waterTech.meshProfile = profile?.label || 'WebGL water'

  const material = new THREE.ShaderMaterial({
    transparent: true,
    uniforms: waterUniforms,
    vertexShader: `
      uniform float uTime;
      uniform float uWaterLevel;
      uniform float uWaveAmp;
      uniform float uWaveLen;
      uniform float uWaveSpeed;
      uniform sampler2D uTerrainHeightTex;
      uniform sampler2D uFlowTex;
      uniform sampler2D uHeightFieldTex;
      uniform sampler2D uDynamicHeightTex;
      uniform sampler2D uSmoothMaskTex;
      uniform vec2 uHeightFieldTexel;
      uniform vec2 uSimTexel;
      uniform float uElevationMin;
      uniform float uElevationMax;
      uniform float uTerrainExaggeration;
      uniform float uHeightFieldAmplitude;
      uniform float uDynamicWaveAmp;
      uniform float uFlowSpeed;
      uniform float uShowFlowEffect;
      varying vec2 vUv;
      varying vec3 vNormalW;
      varying vec3 vWorldPos;
      varying float vDepth;
      varying float vField;
      varying float vWave;
      varying float vSmoothMask;
      varying vec2 vFlow;
      varying float vFlowStrength;
      varying vec4 vClipPos;
      float decodeHeight(vec4 texel) {
        float v16 = texel.r * 255.0 * 256.0 + texel.g * 255.0;
        float t = v16 / 65535.0;
        float h = mix(uElevationMin, uElevationMax, t);
        return uElevationMin + (h - uElevationMin) * uTerrainExaggeration;
      }
      float sampleField(vec2 uv) {
        return texture2D(uHeightFieldTex, uv).r;
      }
      float sampleFieldSmooth(vec2 uv) {
        float c = sampleField(uv) * 0.42;
        c += sampleField(uv + vec2(uHeightFieldTexel.x, 0.0)) * 0.145;
        c += sampleField(uv - vec2(uHeightFieldTexel.x, 0.0)) * 0.145;
        c += sampleField(uv + vec2(0.0, uHeightFieldTexel.y)) * 0.145;
        c += sampleField(uv - vec2(0.0, uHeightFieldTexel.y)) * 0.145;
        return c;
      }
      float sampleDynamic(vec2 uv) {
        return texture2D(uDynamicHeightTex, uv).r * 2.0 - 1.0;
      }
      float sampleDynamicSmooth(vec2 uv) {
        float c = sampleDynamic(uv) * 0.5;
        c += sampleDynamic(uv + vec2(uSimTexel.x, 0.0)) * 0.125;
        c += sampleDynamic(uv - vec2(uSimTexel.x, 0.0)) * 0.125;
        c += sampleDynamic(uv + vec2(0.0, uSimTexel.y)) * 0.125;
        c += sampleDynamic(uv - vec2(0.0, uSimTexel.y)) * 0.125;
        return c;
      }
      float waveFn(vec2 p, float time) {
        float w = 0.0;
        w += sin(p.x * 0.045 + time * uWaveSpeed * 1.3);
        w += cos(p.y * 0.060 - time * uWaveSpeed * 1.1);
        w += sin((p.x + p.y) * 0.032 + time * uWaveSpeed * 1.7);
        return w / 3.0;
      }
      void main() {
        vUv = uv;
        vec3 p = position;
        float terrainH = decodeHeight(texture2D(uTerrainHeightTex, uv));
        vec2 flow = texture2D(uFlowTex, uv).rg * 2.0 - 1.0;
        if (uShowFlowEffect < 0.5) {
          flow = vec2(0.0);
        }
        float flowStrength = clamp(length(flow), 0.0, 1.0);
        vec2 flowDir = flowStrength > 0.0001 ? normalize(flow) : vec2(0.0, 1.0);
        vec2 flowUv = uv + flowDir * (0.012 + flowStrength * 0.028) * uFlowSpeed * uTime;
        float field = sampleFieldSmooth(flowUv);
        float fieldL = sampleField(flowUv - vec2(uHeightFieldTexel.x, 0.0));
        float fieldR = sampleField(flowUv + vec2(uHeightFieldTexel.x, 0.0));
        float fieldD = sampleField(flowUv - vec2(0.0, uHeightFieldTexel.y));
        float fieldU = sampleField(flowUv + vec2(0.0, uHeightFieldTexel.y));
        float dyn = sampleDynamicSmooth(flowUv);
        float dynL = sampleDynamic(flowUv - vec2(uSimTexel.x, 0.0));
        float dynR = sampleDynamic(flowUv + vec2(uSimTexel.x, 0.0));
        float dynD = sampleDynamic(flowUv - vec2(0.0, uSimTexel.y));
        float dynU = sampleDynamic(flowUv + vec2(0.0, uSimTexel.y));
        float largeWave = waveFn(p.xz / max(uWaveLen, 1.0), uTime);
        float detailWave = waveFn((p.xz * 0.12) + vec2(13.0, -7.0), uTime * 1.8);
        float flowPhaseA = dot(uv * vec2(150.0, 150.0), flowDir) - uTime * uWaveSpeed * (2.2 + flowStrength * 3.2);
        float flowPhaseB = dot(uv * vec2(230.0, 180.0), vec2(-flowDir.y, flowDir.x)) + uTime * uWaveSpeed * (1.4 + flowStrength * 1.8);
        float advectedWave = sin(flowPhaseA) * 0.65 + sin(flowPhaseA * 1.9 + flowPhaseB * 0.35) * 0.35;
        float wave = (largeWave * 0.45 + detailWave * 0.20 + advectedWave * 0.35)
          * uWaveAmp * mix(0.42, 1.15, field) * mix(0.9, 1.35, flowStrength);
        float smoothMask = texture2D(uSmoothMaskTex, uv).r;
        float shorelineBlend = smoothstep(0.06, 0.92, smoothMask);
        float baseSurface = max(uWaterLevel, terrainH + field * uHeightFieldAmplitude);
        float dynamicWave = dyn * uDynamicWaveAmp * mix(0.45, 1.15, field) * mix(0.85, 1.30, flowStrength);
        float dHx = (fieldR - fieldL) * uHeightFieldAmplitude + (dynR - dynL) * uDynamicWaveAmp * 0.85;
        float dHz = (fieldU - fieldD) * uHeightFieldAmplitude + (dynU - dynD) * uDynamicWaveAmp * 0.85;
        float dw_dx = cos((p.x / max(uWaveLen, 1.0)) + uTime * uWaveSpeed) * uWaveAmp * 0.06
          + flowDir.x * flowStrength * uWaveAmp * 0.18;
        float dw_dz = -sin((p.z / max(uWaveLen * 0.7, 1.0)) + uTime * uWaveSpeed * 0.8) * uWaveAmp * 0.08
          + flowDir.y * flowStrength * uWaveAmp * 0.18;
        vec3 n = normalize(vec3(-(dHx + dw_dx), 1.0, -(dHz + dw_dz)));
        vDepth = max(0.0, baseSurface - terrainH);
        float waterSurface = baseSurface + wave + dynamicWave;
        p.y = mix(terrainH + 0.02, waterSurface, shorelineBlend);
        vec4 wp = modelMatrix * vec4(p, 1.0);
        vWorldPos = wp.xyz;
        vNormalW = normalize(mat3(modelMatrix) * n);
        vField = field;
        vWave = wave;
        vSmoothMask = smoothMask;
        vFlow = flowDir;
        vFlowStrength = flowStrength;
        vClipPos = projectionMatrix * modelViewMatrix * vec4(p, 1.0);
        gl_Position = vClipPos;
      }
    `,
    fragmentShader: `
      uniform sampler2D uMaskTex;
      uniform sampler2D uFlowTex;
      uniform sampler2D uSmoothMaskTex;
      uniform sampler2D uShorelineTex;
      uniform sampler2D uPollutionTex;
      uniform sampler2D uWaterNormalTex;
      uniform sampler2D uSceneColorTex;
      uniform sampler2D uPrevSceneColorTex;
      uniform float uHasPollution;
      uniform float uUseMask;
      uniform float uShowFlowEffect;
      uniform float uShowPollutionOverlay;
      uniform float uTime;
      uniform float uFlowSpeed;
      uniform vec3 uWaterColor;
      uniform float uPollutionStrength;
      uniform float uPollutionMapMode;
      uniform float uPollutionMapParam;
      uniform float uPollutionClampMax;
      uniform float uPollutionAlphaMin;
      uniform float uPollutionAlphaMax;
      uniform vec3 uSunDir;
      uniform float uSunIntensity;
      uniform float uAmbientIntensity;
      uniform float uDepthMax;
      uniform float uDepthSoftness;
      uniform float uShorelineGlow;
      uniform vec2 uSceneTexSize;
      varying vec2 vUv;
      varying vec3 vNormalW;
      varying vec3 vWorldPos;
      varying float vDepth;
      varying float vField;
      varying float vWave;
      varying float vSmoothMask;
      varying vec2 vFlow;
      varying float vFlowStrength;
      varying vec4 vClipPos;
      vec3 ramp(float t){
        t = clamp(t, 0.0, 1.0);
        vec3 c1 = vec3(0.42, 0.78, 0.92);
        vec3 c2 = vec3(0.20, 0.62, 0.88);
        vec3 c3 = vec3(0.08, 0.42, 0.78);
        vec3 c4 = vec3(0.03, 0.24, 0.52);
        if (t < 0.33) return mix(c1, c2, t/0.33);
        if (t < 0.66) return mix(c2, c3, (t-0.33)/0.33);
        return mix(c3, c4, (t-0.66)/0.34);
      }
      vec3 decodeWaterNormal(vec3 texel) {
        return normalize(texel * 2.0 - 1.0);
      }
      vec3 turbo(float x) {
        x = clamp(x, 0.0, 1.0);
        float x2 = x * x;
        float x3 = x2 * x;
        float x4 = x3 * x;
        float x5 = x4 * x;
        vec3 c = vec3(
          0.13572138 + 4.61539260 * x + -42.66032258 * x2 + 132.13108234 * x3 + -152.94239396 * x4 + 59.28637943 * x5,
          0.09140261 + 2.19418839 * x + 4.84296658 * x2 + -14.18503333 * x3 + 4.27729857 * x4 + 2.82956604 * x5,
          0.10667330 + 12.64194608 * x + -60.58204836 * x2 + 110.36276771 * x3 + -89.90310912 * x4 + 27.34824973 * x5
        );
        return clamp(c, 0.0, 1.0);
      }
      float mapPollution(float cRaw) {
        float c = clamp(cRaw / max(uPollutionClampMax, 0.000001), 0.0, 1.0);
        if (uPollutionMapMode < 0.5) {
          return pow(c, max(0.0001, uPollutionMapParam));
        }
        float k = max(0.0001, uPollutionMapParam);
        return log(1.0 + k * c) / log(1.0 + k);
      }
      void main() {
        float m = texture2D(uMaskTex, vUv).a;
        float smoothMask = texture2D(uSmoothMaskTex, vUv).r;
        float shorelineTex = texture2D(uShorelineTex, vUv).r;
        float rawMaskPresence = smoothstep(0.02, 0.12, m);
        float displayMask = smoothstep(0.06, 0.98, smoothMask);
        if (uUseMask > 0.5 && max(m, smoothMask) < 0.01) discard;
        vec2 flow = texture2D(uFlowTex, vUv).rg * 2.0 - 1.0;
        float sampledFlowStrength = clamp(length(flow), 0.0, 1.0);
        vec2 sampledFlowDir = sampledFlowStrength > 0.0001 ? normalize(flow) : vFlow;
        if (uShowFlowEffect < 0.5) {
          flow = vec2(0.0);
          sampledFlowStrength = 0.0;
          sampledFlowDir = vec2(0.0, 1.0);
        }
        float flowStrength = max(sampledFlowStrength, vFlowStrength);
        vec2 flowDir = flowStrength > 0.0001 ? normalize(sampledFlowDir) : vec2(0.0, 1.0);
        vec2 uv2 = vUv + flowDir * (0.010 + flowStrength * 0.030) * uFlowSpeed * uTime;
        vec2 crossDir = vec2(-flowDir.y, flowDir.x);
        float openWater = smoothstep(0.16, 0.82, vField);
        float streakCoord = dot(uv2 * vec2(96.0, 112.0), flowDir);
        float streakCoord2 = dot(uv2 * vec2(132.0, 118.0), crossDir);
        float streaks = sin(streakCoord - uTime * (2.1 + flowStrength * 2.6));
        float ripples = sin(streakCoord * 1.25 + streakCoord2 * 0.32 - uTime * (3.0 + flowStrength * 2.4));
        float flowFoam = smoothstep(0.72, 1.0, streaks * 0.42 + ripples * 0.26) * openWater;
        vec2 normalUvA = uv2 * 2.8 + vec2(uTime * 0.008, -uTime * 0.006);
        vec2 normalUvB = uv2 * 4.6 + vec2(-uTime * 0.006, uTime * 0.010);
        vec3 normalA = decodeWaterNormal(texture2D(uWaterNormalTex, normalUvA).xyz);
        vec3 normalB = decodeWaterNormal(texture2D(uWaterNormalTex, normalUvB).xyz);
        vec3 n = normalize(vNormalW
          + vec3(flowDir.x * (0.08 + flowStrength * 0.10), 0.0, flowDir.y * (0.08 + flowStrength * 0.10))
          + vec3(crossDir.x, 0.0, crossDir.y) * (ripples * 0.04)
          + vec3(normalA.x + normalB.x, (normalA.z + normalB.z - 2.0) * 0.05, normalA.y + normalB.y) * 0.08);
        vec3 v = normalize(cameraPosition - vWorldPos);
        vec3 l = normalize(uSunDir);
        float ndl = max(dot(n, l), 0.0);
        float fres = pow(1.0 - max(dot(n, v), 0.0), 4.2);
        float spec = pow(max(dot(reflect(-l, n), v), 0.0), 82.0) * uSunIntensity * mix(0.78, 1.08, flowFoam);
        float diffuse = ndl * (0.42 * uSunIntensity);
        float ambient = uAmbientIntensity;
        float depthT = clamp(vDepth / uDepthMax, 0.0, 1.0);
        vec2 screenUv = clamp((vClipPos.xy / max(vClipPos.w, 0.0001)) * 0.5 + 0.5, 0.001, 0.999);
        vec2 pixelStep = 1.0 / max(uSceneTexSize, vec2(1.0));
        vec2 reflectionUv = clamp(
          screenUv + (n.xz + crossDir * ripples * 0.15) * pixelStep * mix(10.0, 18.0, fres),
          0.001,
          0.999
        );
        vec3 sceneReflection = texture2D(uSceneColorTex, reflectionUv).rgb;
        vec3 prevReflection = texture2D(uPrevSceneColorTex, reflectionUv).rgb;
        vec3 temporalReflection = mix(prevReflection, sceneReflection, 0.68);
        vec3 depthColor = ramp(depthT);
        vec3 baseWater = mix(uWaterColor * vec3(0.82, 0.92, 0.98), depthColor, 0.28 + depthT * 0.12);
        vec3 base = baseWater * (ambient + diffuse);
        base = mix(base, temporalReflection, fres * 0.12);
        base += fres * vec3(0.07, 0.11, 0.16);
        base += spec * vec3(0.14, 0.16, 0.18);
        base += vField * vec3(0.0, 0.025, 0.035);
        base += abs(vWave) * vec3(0.0, 0.010, 0.014);
        base += flowFoam * vec3(0.03, 0.05, 0.055) * (0.22 + flowStrength * 0.35);
        float shallow = 1.0 - smoothstep(0.65, 5.0, vDepth);
        float caustics = sin(dot(uv2, vec2(140.0, 162.0)) - uTime * 3.8) * 0.55
          + sin(dot(uv2, vec2(230.0, -190.0)) + uTime * 4.6) * 0.45;
        caustics = smoothstep(0.18, 0.95, caustics);
        base += vec3(0.035, 0.055, 0.05) * caustics * shallow * (0.20 + ndl * 0.35);
        vec3 col = base;
        if (uHasPollution > 0.5 && uShowPollutionOverlay > 0.5) {
          float rawC = texture2D(uPollutionTex, vUv).r;
          float c = mapPollution(rawC);
          vec3 pc = turbo(c);
          float w = clamp(c * uPollutionStrength, 0.0, 0.85);
          col = mix(col, pc, w);
        }
        float shoreFade = smoothstep(0.0, uDepthSoftness, vDepth) * smoothstep(0.06, 0.98, vSmoothMask);
        float maskAlpha = uUseMask > 0.5 ? displayMask : 1.0;
        float shorelineGlow = smoothstep(0.22, 0.68, shorelineTex) * uShorelineGlow * (1.0 - displayMask) * rawMaskPresence;
        col = mix(col, vec3(0.66, 0.84, 0.90), shorelineGlow * 0.06);
        float alpha = ${WATER_ALPHA.toFixed(2)} * mix(0.94, 1.04, fres) * maskAlpha * shoreFade;
        if (uHasPollution > 0.5 && uShowPollutionOverlay > 0.5) {
          float rawC2 = texture2D(uPollutionTex, vUv).r;
          float c2 = mapPollution(rawC2);
          float w2 = clamp(c2 * uPollutionStrength, 0.0, 0.85);
          float pa = mix(uPollutionAlphaMin, uPollutionAlphaMax, c2);
          alpha = max(alpha, pa * w2 * maskAlpha * shoreFade);
        }
        alpha = max(alpha, shorelineGlow * 0.10);
        gl_FragColor = vec4(col, alpha);
      }
    `,
    depthWrite: false,
    side: THREE.DoubleSide
  })

  disposeWaterMesh()
  waterMesh = new THREE.Mesh(geom, material)
  waterMesh.position.y = 0
  applyWaterVisibility()
  scene.add(waterMesh)
}

const maybeRebuildWaterForView = async () => {
  if (waterLodRebuildLocked || ui.loading || !scene || !ui.meta?.assets?.mask || !waterUniforms.uTerrainHeightTex.value) return
  const mode = 'webgl'
  const profile = getWaterGeometryProfile(mode)
  ui.waterTech.meshProfile = profile.label
  if (`${mode}:${profile.key}` === waterGeometryProfileKey) return
  waterLodRebuildLocked = true
  try {
    await buildWater()
  } catch {
  } finally {
    waterLodRebuildLocked = false
  }
}

const buildWater = async () => {
  if (ui.actions.includes('STEP2_WATER_MASK')) return
  if (!ui.meta?.assets?.mask || !waterUniforms.uTerrainHeightTex.value || !terrainRenderState.width || !terrainRenderState.height) return
  if (ui.actions.includes('STEP3_FLOW_D8') && ui.actions.includes('STEP3_FLOW_DINF')) return
  resolveWaterPipelineMode()
  const resources = await prepareWaterResources()
  if (!resources) return
  ui.waterTech.activeMode = 'webgl-heightfield'
  ui.waterTech.fallbackReason = ''
  createWebGLHeightfieldWater(resources)
  applyWaterVisibility()
  logLine(`water pipeline active: ${ui.waterTech.activeMode}`)
}

const rebuildSceneIfReady = async () => {
  if (!scene) return
  if (!ui.meta?.assets) return
  if (!ui.actions.includes('STEP1_HEIGHTMAP') && ui.meta.assets.heightmap) {
    try {
      await buildTerrain()
    } catch {
    }
  }
  if (!ui.actions.includes('STEP2_WATER_MASK') && ui.meta.assets.mask) {
    try {
      await buildWater()
    } catch {
    }
  }
}

const initThree = () => {
  renderer = new THREE.WebGLRenderer({ antialias: true })
  renderer.setPixelRatio(window.devicePixelRatio || 1)
  renderer.setSize(containerRef.value.clientWidth, containerRef.value.clientHeight)
  containerRef.value.appendChild(renderer.domElement)
  renderer.outputColorSpace = THREE.SRGBColorSpace
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  renderer.toneMappingExposure = 1.08
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = THREE.PCFShadowMap

  scene = new THREE.Scene()
  scene.background = new THREE.Color('#101826')

  camera = new THREE.PerspectiveCamera(60, containerRef.value.clientWidth / containerRef.value.clientHeight, 0.1, 200000)
  camera.position.set(0, 2600, 2400)

  controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.target.set(0, exaggerateElevation(simulationState.hydro.waterLevelM) * 0.12, 0)
  controls.update()

  const a = new THREE.AmbientLight(0xffffff, 10)
  scene.add(a)
  fillLight = new THREE.DirectionalLight(0xffffff, 1.1)
  fillLight.position.set(1400, 1800, 900)
  fillLight.castShadow = true
  fillLight.shadow.mapSize.set(2048, 2048)
  fillLight.shadow.camera.near = 10
  fillLight.shadow.camera.far = 12000
  fillLight.shadow.camera.left = -3500
  fillLight.shadow.camera.right = 3500
  fillLight.shadow.camera.top = 3500
  fillLight.shadow.camera.bottom = -3500
  scene.add(fillLight)
  scene.add(fillLight.target)

  const hemi = new THREE.HemisphereLight(0xcfe3ff, 0x293244, 1.55)
  scene.add(hemi)

  sunLight = new THREE.DirectionalLight(0xfff2dd, 1.55)
  sunLight.position.set(-2200, 3200, 1600)
  sunLight.castShadow = true
  sunLight.shadow.mapSize.set(2048, 2048)
  sunLight.shadow.camera.near = 10
  sunLight.shadow.camera.far = 12000
  sunLight.shadow.camera.left = -3500
  sunLight.shadow.camera.right = 3500
  sunLight.shadow.camera.top = 3500
  sunLight.shadow.camera.bottom = -3500
  scene.add(sunLight)
  scene.add(sunLight.target)

  waterUniforms.uSunDir.value = sunLight.position.clone().normalize()
  waterUniforms.uSunIntensity.value = sunLight.intensity
  waterUniforms.uAmbientIntensity.value = Math.min(1.45, a.intensity * 0.85 + hemi.intensity * 0.95)
}

let lastFpsAt = 0
let lastFrameAt = 0
let frames = 0
const animate = (t) => {
  rafId = requestAnimationFrame(animate)
  if (!renderer || !scene || !camera) return
  if (lastFpsAt === 0) lastFpsAt = t
  if (lastFrameAt > 0) {
    const deltaMs = Math.max(1, t - lastFrameAt)
    const instantFps = 1000 / deltaMs
    ui.fps = ui.fps > 0 ? Math.round(ui.fps * 0.72 + instantFps * 0.28) : Math.round(instantFps)
  }
  lastFrameAt = t
  const timeSec = t * 0.001
  waterUniforms.uTime.value = timeSec
  updateWaterSimulation(timeSec)
  updatePollutionSimulation(timeSec)
  if (waterMesh) {
    waterUniforms.uWaterLevel.value = exaggerateElevation(simulationState.hydro.waterLevelM)
  }
  controls?.update()
  if (simulationState.render.showWater && waterMesh?.visible) {
    renderWaterSceneReflections()
  }
  renderer.render(scene, camera)

  frames++
  if (t - lastFpsAt >= 1000) {
    ui.fps = Math.max(1, Math.round((frames * 1000) / Math.max(1, t - lastFpsAt)))
    frames = 0
    lastFpsAt = t
  }
}

watchEffect(() => {
  ui.waterTech.mode = 'webgl-heightfield'
  waterUniforms.uFlowSpeed.value = simulationState.hydro.flowSpeedMS
  waterUniforms.uWaveAmp.value = simulationState.render.waveAmpM
  waterUniforms.uWaveLen.value = simulationState.render.waveLenM
  waterUniforms.uWaveSpeed.value = simulationState.render.waveSpeed
  waterUniforms.uPollutionStrength.value = simulationState.render.pollutionStrength
  waterUniforms.uPollutionMapMode.value = simulationState.pollution.mapMode === 'pow' ? 0 : 1
  waterUniforms.uPollutionMapParam.value = simulationState.pollution.mapParam
  waterUniforms.uPollutionClampMax.value = simulationState.pollution.clampMax
  waterUniforms.uWaterLevel.value = exaggerateElevation(simulationState.hydro.waterLevelM)
  waterUniforms.uWaterNormalTex.value = waterNormalsTexture
  waterUniforms.uUseMask.value = simulationState.render.useWaterMask ? 1 : 0
  waterUniforms.uShowFlowEffect.value = simulationState.render.showFlowEffect ? 1 : 0
  waterUniforms.uShowPollutionOverlay.value = simulationState.render.showPollutionOverlay ? 1 : 0
  applyTerrainVisibility()
  applyImageryOverlay()
  applyWaterVisibility()
})

watchEffect(() => {
  if (!imageryZoomEnabled.value && terrainMaterial?.map) {
    applyImageryOverlay()
  }
})

watch(
  () => currentImageryKey.value,
  () => {
    if (loadedImageryKey && loadedImageryKey !== currentImageryKey.value) {
      applyImageryOverlay()
    }
  }
)

const formatBbox = (bb) => (bb || []).map((v) => Number(v).toFixed(5)).join(', ')

onMounted(async () => {
  resolveWaterPipelineMode()
  ui.waterTech.simPasses = getAdaptiveWaterSimulationPasses()
  initThree()
  onControlsEnd = () => {
    maybeRebuildWaterForView()
  }
  controls?.addEventListener?.('end', onControlsEnd)
  onResize = () => {
    if (!renderer || !camera || !containerRef.value) return
    const w = containerRef.value.clientWidth
    const h = containerRef.value.clientHeight
    renderer.setSize(w, h)
    camera.aspect = w / h
    camera.updateProjectionMatrix()
    disposeWaterSceneColorTargets()
  }
  window.addEventListener('resize', onResize)
  rafId = requestAnimationFrame(animate)
  await refreshMeta()
})

onBeforeUnmount(() => {
  if (rafId) cancelAnimationFrame(rafId)
  try {
    if (onResize) window.removeEventListener('resize', onResize)
  } catch {
  }
  try {
    if (onControlsEnd) controls?.removeEventListener?.('end', onControlsEnd)
  } catch {
  }
  try {
    controls?.dispose()
  } catch {
  }
  if (renderer) {
    renderer.dispose()
    renderer.domElement?.remove()
  }
  disposeWaterSimulation()
  disposeWaterSceneColorTargets()
  disposePollutionSimulation()
  if (terrainMesh) {
    terrainMesh.geometry.dispose()
    terrainMesh.material.dispose()
  }
  if (waterMesh) {
    waterMesh.geometry.dispose()
    waterMesh.material.dispose()
  }
  if (terrainHeightTexture) terrainHeightTexture.dispose()
  if (imageryTexture) imageryTexture.dispose()
  if (waterHeightFieldTexture) waterHeightFieldTexture.dispose()
  if (smoothWaterMaskTexture) smoothWaterMaskTexture.dispose()
  if (shorelineHighlightTexture) shorelineHighlightTexture.dispose()
  if (defaultFlowTexture) defaultFlowTexture.dispose()
  if (waterNormalsTexture) waterNormalsTexture.dispose()
})
</script>

<template>
  <div class="wrap">
    <div class="panel">
      <div v-if="ui.loading" class="overlay">
        <div class="spinner"></div>
        <div class="overlay-text">{{ ui.loadingText }}</div>
      </div>

      <div class="title">三岔湖典型湖泊 Demo</div>
      <div class="sub">FPS：{{ ui.fps }}（目标≥30）</div>
      <div v-if="ui.error" class="error">{{ ui.error }}</div>

      <details class="card" open>
        <summary class="card-title">状态</summary>
        <div class="kv">
          <div class="k">bbox</div>
          <div class="v">{{ formatBbox(simulationState.bbox.applied) }}</div>
        </div>
        <div class="kv">
          <div class="k">scenarioId</div>
          <div class="v">{{ simulationState.scenarioId || '-' }}</div>
        </div>
        <div class="row">
          <button :disabled="ui.loading" @click="refreshMeta">刷新元信息</button>
        </div>
      </details>

      <details class="card" open>
        <summary class="card-title">数据准备</summary>
        <div class="row">
          <button :disabled="ui.loading || !ui.actions.includes('STEP1_HEIGHTMAP')" @click="step1">DEM 高度图</button>
          <button :disabled="ui.loading || !ui.actions.includes('STEP2_WATER_MASK')" @click="step2">水域掩码</button>
          <button :disabled="ui.loading || !simulationState.scenarioId" @click="prepareImageryDefaultZ16">影像（z16）</button>
          <a v-if="imageryAvailable && imageryAssetUrl" class="link" :href="imageryAssetUrl" target="_blank">下载影像</a>
        </div>
        <details class="subdetails">
          <summary class="sub-title">高级参数</summary>
          <div class="row">
            <label class="unit-input">
              <span class="unit-label">本地 GeoTIFF（可选）</span>
              <input v-model="simulationState.data.localGeoTiffPath" class="text" type="text" placeholder="如 /path/to/dem.tif" :disabled="ui.loading" />
            </label>
          </div>
          <div class="row">
            <label class="unit-input">
              <span class="unit-label">影像 Zoom</span>
              <div class="unit-wrap">
                <input v-model.number="simulationState.data.imageryZoom" class="text" type="number" step="1" min="0" max="20" :disabled="ui.loading" />
                <span class="unit-suffix">z</span>
              </div>
            </label>
            <label class="unit-input">
              <span class="unit-label">影像格式</span>
              <select v-model="simulationState.data.imageryFormat" class="select" :disabled="ui.loading">
                <option value="png">png</option>
                <option value="jpg">jpg</option>
                <option value="tif">tif</option>
              </select>
            </label>
          </div>
          <div class="row">
            <label class="unit-input">
              <span class="unit-label">瓦片 URL（可选）</span>
              <input v-model="simulationState.data.imageryTileUrl" class="text" type="text" placeholder="留空使用后端默认 World_Imagery" :disabled="ui.loading" />
            </label>
          </div>
          <div class="hint">影像贴图仅在 z16 及以上可启用；当前：{{ imageryZoomEnabled ? 'z≥16' : 'z<16' }}</div>
          <div class="row">
            <button :disabled="!canDownloadImagery" @click="prepareImagery">影像（按当前参数）</button>
          </div>
        </details>
      </details>

      <details class="card" open>
        <summary class="card-title">流场 / 增强</summary>
        <div class="row">
          <select v-model="simulationState.data.flowModel" class="select" :disabled="ui.loading">
            <option value="D8">D8</option>
            <option value="DINF">D∞</option>
          </select>
          <button
            :disabled="ui.loading || (!ui.actions.includes('STEP3_FLOW_D8') && !ui.actions.includes('STEP3_FLOW_DINF'))"
            @click="step3"
          >
            生成 flowmap
          </button>
          <button :disabled="ui.loading || !ui.actions.includes('STEP4_FLOW_ENHANCE')" @click="step4">手工增强</button>
        </div>
        <details class="subdetails">
          <summary class="sub-title">增强参数</summary>
          <div class="row">
            <label class="unit-input">
              <span class="unit-label">入水口（lon,lat 每行一个）</span>
              <textarea v-model="simulationState.debug.inletsText" class="textarea" rows="2" :disabled="ui.loading" />
            </label>
          </div>
          <div class="row">
            <label class="unit-input">
              <span class="unit-label">出水口（lon,lat 每行一个）</span>
              <textarea v-model="simulationState.debug.outletsText" class="textarea" rows="2" :disabled="ui.loading" />
            </label>
          </div>
        </details>
      </details>

      <details class="card" open>
        <summary class="card-title">水体渲染参数</summary>
        <div class="card-desc">水动力与渲染统一参数区：单位明确、实时同步</div>
        <div class="row">
          <label class="unit-input">
            <span class="unit-label">地形显示</span>
            <div class="unit-wrap">
              <input v-model="simulationState.render.showTerrain" class="check" type="checkbox" :disabled="ui.loading" />
              <span class="unit-suffix">on</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">影像贴图</span>
            <div class="unit-wrap">
              <input
                v-model="simulationState.render.showImagery"
                class="check"
                type="checkbox"
                :disabled="ui.loading || !imageryZoomEnabled"
              />
              <span class="unit-suffix">{{ imageryZoomEnabled ? 'on' : 'z<16' }}</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">水体显示</span>
            <div class="unit-wrap">
              <input v-model="simulationState.render.showWater" class="check" type="checkbox" :disabled="ui.loading" />
              <span class="unit-suffix">on</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">水域 mask</span>
            <div class="unit-wrap">
              <input v-model="simulationState.render.useWaterMask" class="check" type="checkbox" :disabled="ui.loading" />
              <span class="unit-suffix">on</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">流动叠加</span>
            <div class="unit-wrap">
              <input v-model="simulationState.render.showFlowEffect" class="check" type="checkbox" :disabled="ui.loading" />
              <span class="unit-suffix">on</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">污染叠加</span>
            <div class="unit-wrap">
              <input v-model="simulationState.render.showPollutionOverlay" class="check" type="checkbox" :disabled="ui.loading" />
              <span class="unit-suffix">on</span>
            </div>
          </label>
        </div>
        <div class="row">
          <label class="unit-input">
            <span class="unit-label">水位</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.hydro.waterLevelM" class="text" type="number" step="0.1" :disabled="ui.loading" />
              <span class="unit-suffix">m</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">流速</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.hydro.flowSpeedMS" class="text" type="number" step="0.01" :disabled="ui.loading" />
              <span class="unit-suffix">m/s</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">时间步长</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.hydro.dtSeconds" class="text" type="number" step="1" :disabled="ui.loading" />
              <span class="unit-suffix">s</span>
            </div>
          </label>
        </div>
        <div class="hint">
          水面模式：{{ ui.waterTech.activeMode }}；高度场传播迭代：{{ ui.waterTech.simPasses }} 次/帧；动态高度后端：{{ activeWaterBackendLabel }}
        </div>
        <div class="hint">水面网格：{{ ui.waterTech.meshProfile || '初始化中' }}</div>
        <div class="hint" v-if="ui.waterTech.fallbackReason">回退说明：{{ ui.waterTech.fallbackReason }}</div>
        <div class="row">
          <label class="unit-input">
            <span class="unit-label">波浪幅度</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.render.waveAmpM" class="text" type="number" step="0.01" :disabled="ui.loading" />
              <span class="unit-suffix">m</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">波长</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.render.waveLenM" class="text" type="number" step="1" :disabled="ui.loading" />
              <span class="unit-suffix">m</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">波速</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.render.waveSpeed" class="text" type="number" step="0.1" :disabled="ui.loading" />
              <span class="unit-suffix">-</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">污染渲染强度</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.render.pollutionStrength" class="text" type="number" step="0.1" :disabled="ui.loading" />
              <span class="unit-suffix">-</span>
            </div>
          </label>
        </div>
      </details>

      <details class="card" open>
        <summary class="card-title">污染扩散模型模块</summary>
        <div class="card-desc">Advection-Diffusion 对流扩散模型参数</div>
        <div class="row">
          <label class="unit-input">
            <span class="unit-label">扩散系数</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.pollution.diffusion" class="text" type="number" step="0.01" :disabled="ui.loading" />
              <span class="unit-suffix">m²/s</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">衰减率</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.pollution.decay" class="text" type="number" step="0.01" :disabled="ui.loading" />
              <span class="unit-suffix">1/s</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">分辨率</span>
            <div class="unit-wrap">
              <select v-model.number="simulationState.pollution.resolution" class="select" :disabled="ui.loading">
                <option :value="1024">1024</option>
                <option :value="2048">2048</option>
              </select>
              <span class="unit-suffix">px</span>
            </div>
          </label>
        </div>
        <div class="row">
          <label class="unit-input">
            <span class="unit-label">高斯 σ</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.pollution.sigmaMeters" class="text" type="number" step="1" :disabled="ui.loading" />
              <span class="unit-suffix">m</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">峰值浓度</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.pollution.peak" class="text" type="number" step="0.1" :disabled="ui.loading" />
              <span class="unit-suffix">×</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">浓度截断</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.pollution.clampMax" class="text" type="number" step="0.1" :disabled="ui.loading" />
              <span class="unit-suffix">max</span>
            </div>
          </label>
        </div>
        <div class="row">
          <label class="unit-input">
            <span class="unit-label">映射模式</span>
            <div class="unit-wrap">
              <select v-model="simulationState.pollution.mapMode" class="select" :disabled="ui.loading">
                <option value="log">log</option>
                <option value="pow">pow</option>
              </select>
              <span class="unit-suffix">mode</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">映射参数</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.pollution.mapParam" class="text" type="number" step="0.1" :disabled="ui.loading" />
              <span class="unit-suffix">k</span>
            </div>
          </label>
          <label class="unit-input">
            <span class="unit-label">噪声强度</span>
            <div class="unit-wrap">
              <input v-model.number="simulationState.pollution.noiseStrength" class="text" type="number" step="0.05" min="0" max="1" :disabled="ui.loading" />
              <span class="unit-suffix">0..1</span>
            </div>
          </label>
        </div>
        <div class="row">
          <label class="unit-input">
            <span class="unit-label">污染源（lon,lat,rate）</span>
            <div class="unit-wrap">
              <textarea v-model="simulationState.pollution.sourcesText" class="textarea" rows="3" :disabled="ui.loading" />
              <span class="unit-suffix">mg/L</span>
            </div>
          </label>
        </div>
        <div class="hint" v-if="ui.pollution.lastStability">{{ ui.pollution.lastStability }}</div>
        <div class="hint" v-if="ui.pollution.sources && ui.pollution.sources.length">
          <div v-for="(s, i) in ui.pollution.sources" :key="i">
            #{{ i + 1 }} local=({{ s.localX.toFixed(2) }}, {{ s.localY.toFixed(2) }})m uv=({{ s.u.toFixed(4) }}, {{ s.v.toFixed(4) }})
          </div>
        </div>
        <div class="row">
          <button :disabled="ui.loading" @click="runPollution">启动 GPU 污染模拟</button>
          <button :disabled="ui.loading" @click="disposePollutionSimulation">重置</button>
        </div>
      </details>

      <details class="card">
        <summary class="card-title">日志 / 调试</summary>
        <div class="card-desc">日志输出</div>
        <div class="hint">后端请求链路已包含 X-Request-Id；STAC/下载日志会打印 url/status/body</div>
        <div class="log">
          <div v-for="(l, i) in simulationState.debug.logs" :key="i" class="log-line">{{ l }}</div>
        </div>
      </details>
    </div>

    <div class="view" ref="containerRef"></div>
  </div>
</template>

<style scoped>
.wrap {
  display: flex;
  width: 100%;
  height: 100%;
  min-height: 0;
  background: #070a14;
  color: #dbe6ff;
}

.panel {
  width: 460px;
  min-width: 320px;
  padding: 12px;
  border-right: 1px solid #1c2750;
  background: #070a14;
  overflow: auto;
  position: relative;
}

.view {
  flex: 1;
  min-width: 0;
  height: 100%;
  position: relative;
  overflow: hidden;
}

.title {
  font-size: 16px;
  font-weight: 700;
  margin-bottom: 6px;
}

.sub {
  font-size: 12px;
  opacity: 0.8;
  margin-bottom: 10px;
}

.error {
  background: #2b0f12;
  border: 1px solid #5a1e23;
  color: #ffb3b3;
  padding: 8px;
  margin-bottom: 10px;
  font-size: 12px;
  white-space: pre-wrap;
}

.card {
  border: 1px solid #1c2750;
  background: #0b1020;
  padding: 10px;
  margin-bottom: 10px;
}

.card-title {
  font-weight: 700;
  cursor: pointer;
  list-style: none;
}

.card-desc {
  font-size: 12px;
  opacity: 0.82;
  margin: 8px 0;
}

.subdetails {
  margin-top: 8px;
  border-top: 1px dashed #1c2750;
  padding-top: 8px;
}

.sub-title {
  font-weight: 600;
  cursor: pointer;
  list-style: none;
  opacity: 0.9;
  margin-bottom: 8px;
}

.row {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.text,
.select,
.textarea {
  background: #0b1020;
  color: #dbe6ff;
  border: 1px solid #2b3a74;
  padding: 8px;
  outline: none;
}

.check {
  width: 18px;
  height: 18px;
  accent-color: #3d6bff;
}

.text,
.select {
  height: 36px;
}

.textarea {
  width: 100%;
  resize: vertical;
  min-height: 64px;
}

button {
  background: #17317a;
  border: 1px solid #2b3a74;
  color: #dbe6ff;
  padding: 8px 10px;
  cursor: pointer;
}

button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.hint {
  font-size: 12px;
  opacity: 0.78;
}

.map {
  width: 100%;
  height: 220px;
  border: 1px solid #2b3a74;
  margin-bottom: 8px;
}

.file {
  color: #dbe6ff;
}

.kv {
  display: grid;
  grid-template-columns: 110px 1fr;
  gap: 8px;
  font-size: 12px;
  margin-bottom: 6px;
}

.k {
  opacity: 0.75;
}

.v {
  word-break: break-all;
}

.unit-input {
  flex: 1;
  min-width: 180px;
}

.unit-label {
  display: block;
  font-size: 12px;
  opacity: 0.8;
  margin-bottom: 4px;
}

.unit-wrap {
  position: relative;
  width: 100%;
}

.unit-wrap .text,
.unit-wrap .textarea {
  width: 100%;
  padding-right: 58px;
  box-sizing: border-box;
}

.unit-suffix {
  position: absolute;
  right: 10px;
  top: 9px;
  font-size: 12px;
  opacity: 0.8;
  pointer-events: none;
}

.log {
  border: 1px solid #2b3a74;
  padding: 8px;
  background: #070a14;
  max-height: 180px;
  overflow: auto;
  font-size: 12px;
  white-space: pre-wrap;
}

.log-line {
  margin-bottom: 4px;
  opacity: 0.9;
}

.overlay {
  position: absolute;
  inset: 0;
  background: rgba(0, 0, 0, 0.65);
  z-index: 10;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
}

.spinner {
  width: 34px;
  height: 34px;
  border-radius: 999px;
  border: 3px solid rgba(219, 230, 255, 0.25);
  border-top-color: rgba(219, 230, 255, 0.95);
  animation: spin 0.9s linear infinite;
}

.overlay-text {
  font-size: 13px;
  opacity: 0.9;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 980px) {
  .wrap {
    flex-direction: column;
  }
  .panel {
    width: 100%;
    border-right: none;
    border-bottom: 1px solid #1c2750;
  }
  .view {
    height: 60vh;
  }
}
</style>
