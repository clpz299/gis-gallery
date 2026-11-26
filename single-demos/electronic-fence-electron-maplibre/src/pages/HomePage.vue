<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import LeftPanel from '@/efence/components/LeftPanel.vue'
import MapView from '@/efence/components/MapView.vue'
import RightPanel from '@/efence/components/RightPanel.vue'
import TimelineBar from '@/efence/components/TimelineBar.vue'
import { DEFAULT_FENCE_CONFIG } from '@/efence/defaults'
import { evaluateBatchOnEngine, isElectronRuntime, setFenceOnEngine } from '@/efence/engineClient'
import { newId } from '@/efence/id'
import type { AlarmEvent, FenceConfig, PersonEvaluation, PersonPose, PersonTrack, Violation } from '@/efence/types'
import { buildTracksFromGeoJson, interpolatePose } from '@/efence/track'
import { formatDateTime } from '@/efence/time'
import { downloadJsonFile, openJsonFile } from '@/efence/webFile'

type GeojsonFc = GeoJSON.FeatureCollection

const mapRef = ref<InstanceType<typeof MapView> | null>(null)

const config = ref<FenceConfig>({ ...DEFAULT_FENCE_CONFIG })

const fenceGeoJson = ref<GeojsonFc>({ type: 'FeatureCollection', features: [] })
const bufferFeature = ref<GeoJSON.Feature | null>(null)
const allowedFeature = ref<GeoJSON.Feature | null>(null)

const trajectoryRaw = ref<any | null>(null)
const tracks = ref<PersonTrack[]>([])
const tracksGeoJson = computed<GeojsonFc>(() => {
  const fc = trajectoryRaw.value?.type === 'FeatureCollection' ? trajectoryRaw.value : { type: 'FeatureCollection', features: [] }
  return fc as GeojsonFc
})

const persons = ref<PersonPose[]>([])
const alarms = ref<AlarmEvent[]>([])

const highlightSegmentRaw = ref<GeoJSON.Feature<GeoJSON.LineString> | null>(null)
const highlightVisible = ref(true)
const highlightSegment = computed(() => (highlightVisible.value ? highlightSegmentRaw.value : null))

const isElectron = computed(() => isElectronRuntime())
const hasFence = computed(() => Boolean(fenceGeoJson.value.features?.length))
const tracksReady = computed(() => tracks.value.length > 0)

const isPlaying = ref(false)
const speed = ref(5)

const startMs = ref(Date.now())
const endMs = ref(Date.now())
const nowMs = ref(Date.now())

let rafId: number | null = null
let lastRafAt: number | null = null
let blinkTimer: number | null = null
let blinkStopTimer: number | null = null

const onlineCount = computed(() => persons.value.length)
const safeCount = computed(() => persons.value.filter((p) => p.state === 'safe').length)
const warnCount = computed(() => persons.value.filter((p) => p.state === 'warn').length)
const alertCount = computed(() => persons.value.filter((p) => p.state === 'alert').length)
const unhandledCount = computed(() => alarms.value.length)

function toPlainData<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T
}

function stopLoop() {
  if (rafId != null) cancelAnimationFrame(rafId)
  rafId = null
  lastRafAt = null
}

// 用 requestAnimationFrame 驱动统一时间源，避免 UI 时间轴与人员位置计算不同步。
function startLoop() {
  stopLoop()
  lastRafAt = performance.now()

  const loop = () => {
    const now = performance.now()
    const dt = Math.max(0, now - (lastRafAt ?? now))
    lastRafAt = now

    const nextNowMs = nowMs.value + dt * speed.value
    nowMs.value = Math.min(endMs.value, nextNowMs)

    updatePersonsAndEvaluate()

    if (isPlaying.value && nowMs.value < endMs.value) {
      rafId = requestAnimationFrame(loop)
    } else {
      isPlaying.value = false
      stopLoop()
    }
  }

  rafId = requestAnimationFrame(loop)
}

function togglePlay() {
  if (!tracksReady.value) return
  isPlaying.value = !isPlaying.value
  if (isPlaying.value) startLoop()
  else stopLoop()
}

function resetPlay() {
  isPlaying.value = false
  stopLoop()
  nowMs.value = startMs.value
  clearAlarms()
  updatePersonsAndEvaluate()
}

// 告警边界高亮用短周期闪烁，突出最近一次触发的危险边界段。
function scheduleHighlightBlink() {
  if (blinkTimer != null) window.clearInterval(blinkTimer)
  if (blinkStopTimer != null) window.clearTimeout(blinkStopTimer)

  highlightVisible.value = true
  blinkTimer = window.setInterval(() => {
    highlightVisible.value = !highlightVisible.value
  }, 420)
  blinkStopTimer = window.setTimeout(() => {
    if (blinkTimer != null) window.clearInterval(blinkTimer)
    blinkTimer = null
    highlightVisible.value = true
  }, 3200)
}

function buildAlarmFromViolation(nowMsValue: number, v: Violation): AlarmEvent {
  return {
    id: newId(),
    createdAt: formatDateTime(nowMsValue),
    nowMs: nowMsValue,
    type: v.type,
    motion: v.motion,
    reason: v.reason,
    personId: v.personId,
    personName: v.personName,
    lon: v.lon,
    lat: v.lat,
    distanceMeters: v.distanceMeters ?? null,
    fenceSegment: v.fenceSegment ?? null
  }
}

function pushViolations(nowMsValue: number, violations: Violation[]) {
  if (!violations.length) return

  for (const v of violations) {
    const alarm = buildAlarmFromViolation(nowMsValue, v)
    alarms.value.unshift(alarm)
    if (alarms.value.length > 200) alarms.value.length = 200
    if (alarm.fenceSegment) {
      highlightSegmentRaw.value = alarm.fenceSegment
      scheduleHighlightBlink()
    }
  }
}

// 每一帧先按当前时间插值出所有人员位置，再把纯坐标批量交给规则引擎计算状态与告警。
async function updatePersonsAndEvaluate() {
  if (!tracks.value.length) return

  const nextPoses: PersonPose[] = []
  const prevById = new Map(persons.value.map((p) => [p.personId, p]))

  for (const t of tracks.value) {
    const pose = interpolatePose(t, nowMs.value, prevById.get(t.personId))
    if (pose) nextPoses.push(pose)
  }
  persons.value = nextPoses

  if (!hasFence.value) return
  const res = await evaluateBatchOnEngine({
    nowMs: nowMs.value,
    persons: nextPoses.map((p) => ({ personId: p.personId, personName: p.personName, lon: p.lon, lat: p.lat }))
  })
  if (res.ok && res.evaluations?.length) {
    const evaluationById = new Map<string, PersonEvaluation>(res.evaluations.map((item) => [item.personId, item]))
    persons.value = nextPoses.map((pose) => {
      const evaluation = evaluationById.get(pose.personId)
      return evaluation
        ? {
            ...pose,
            state: evaluation.state,
            inFence: evaluation.inFence,
            inAllowed: evaluation.inAllowed,
            distanceMeters: evaluation.distanceMeters
          }
        : pose
    })
  }
  if (res.ok && res.violations?.length) {
    pushViolations(nowMs.value, res.violations)
  }
}

// 围栏或配置变化后，同步刷新主进程/本地引擎中的 fence、buffer、allowed 三类判定几何。
async function applyFenceToEngine() {
  const res = await setFenceOnEngine({ geojson: fenceGeoJson.value, config: config.value })
  if (!res.ok) return
  bufferFeature.value = (res as any).bufferFeature ?? null
  allowedFeature.value = (res as any).allowedFeature ?? null
}

watch(
  () => [fenceGeoJson.value, config.value],
  () => applyFenceToEngine(),
  { deep: true }
)

// 示例数据加载同时完成：围栏加载、轨迹时间化、时间轴重置、引擎同步和自动开播。
async function loadSampleData() {
  const [fenceRes, trajRes] = await Promise.all([fetch('./data/fence.demo.geojson'), fetch('./data/trajectory.demo.geojson')])
  const fenceJson = await fenceRes.json()
  const trajJson = await trajRes.json()

  fenceGeoJson.value = fenceJson
  trajectoryRaw.value = trajJson

  const s = Date.now()
  const nextTracks = buildTracksFromGeoJson(trajJson, s)
  tracks.value = nextTracks

  startMs.value = s
  endMs.value = Math.max(s, ...nextTracks.map((t) => t.endMs))
  nowMs.value = s

  alarms.value = []
  persons.value = []
  highlightSegmentRaw.value = null
  highlightVisible.value = true

  await applyFenceToEngine()
  updatePersonsAndEvaluate()
  mapRef.value?.fitToFence()
  isPlaying.value = true
  startLoop()
}

function onFenceChanged(fc: GeojsonFc) {
  fenceGeoJson.value = fc
  if (!fc.features.length) {
    bufferFeature.value = null
    allowedFeature.value = null
  }
}

async function importFence() {
  if (window.eFenceApi?.isElectron) {
    const res = await window.eFenceApi.loadFence()
    if (res.ok && res.json) {
      fenceGeoJson.value = res.json as any
      mapRef.value?.setFenceToDraw(fenceGeoJson.value)
      mapRef.value?.fitToFence()
    }
    return
  }

  const res = await openJsonFile()
  if (res.ok) {
    fenceGeoJson.value = res.json as any
    mapRef.value?.setFenceToDraw(fenceGeoJson.value)
    mapRef.value?.fitToFence()
  }
}

async function saveFence() {
  if (window.eFenceApi?.isElectron) {
    await window.eFenceApi.saveFence(fenceGeoJson.value)
    return
  }
  downloadJsonFile('fence.geojson', fenceGeoJson.value)
}

function exportFence() {
  downloadJsonFile('fence.geojson', fenceGeoJson.value)
}

async function exportAlarms() {
  if (window.eFenceApi?.isElectron) {
    await window.eFenceApi.exportAlarms(toPlainData(alarms.value))
    return
  }
  downloadJsonFile('alarms.json', alarms.value)
}

function clearAlarms() {
  alarms.value = []
  highlightSegmentRaw.value = null
  highlightVisible.value = true
}

function resetView() {
  mapRef.value?.fitToFence()
}

onMounted(() => {
  loadSampleData()
})

onBeforeUnmount(() => {
  // 组件销毁时清掉动画与闪烁定时器，避免页面切换后后台继续推进时间轴。
  stopLoop()
  if (blinkTimer != null) window.clearInterval(blinkTimer)
  if (blinkStopTimer != null) window.clearTimeout(blinkStopTimer)
})
</script>

<template>
  <div class="ef-layout">
    <div class="ef-atmosphere" aria-hidden="true"></div>

    <div class="ef-top">
      <div class="ef-top-card">
        <div>
          <div class="ef-top-title">电子围栏态势看板</div>
        </div>
        <div class="ef-metrics">
          <div class="ef-metric">
            <span class="ef-metric-label">在线目标</span>
            <strong>{{ onlineCount }}</strong>
          </div>
          <div class="ef-metric">
            <span class="ef-metric-label">未处理告警</span>
            <strong>{{ unhandledCount }}</strong>
          </div>
          <div class="ef-metric">
            <span class="ef-metric-label">播放倍速</span>
            <strong>{{ speed }}x</strong>
          </div>
        </div>
      </div>
    </div>

    <div class="flex h-[calc(100%-138px)] w-full">
      <LeftPanel
        v-model:config="config"
        :is-electron="isElectron"
        :has-fence="hasFence"
        :tracks-ready="tracksReady"
        :is-playing="isPlaying"
        @draw-polygon="mapRef?.startDrawPolygon()"
        @stop-draw="mapRef?.stopDrawing()"
        @clear-fence="mapRef?.clearFence()"
        @import-fence="importFence"
        @export-fence="exportFence"
        @save-fence="saveFence"
        @load-sample="loadSampleData"
        @reset-view="resetView"
      />

      <div class="relative flex-1">
        <MapView
          ref="mapRef"
          :fence-geo-json="fenceGeoJson"
          :buffer-feature="bufferFeature"
          :allowed-feature="allowedFeature"
          :tracks-geo-json="tracksGeoJson"
          :persons="persons"
          :alarms="alarms"
          :highlight-segment="highlightSegment"
          @fence-changed="onFenceChanged"
        />
        <div class="pointer-events-none absolute left-[92px] top-3 rounded-xl border border-white/10 bg-black/25 px-3 py-2 text-[11px] text-white/70 backdrop-blur-md">
          <div>运行模式：{{ isElectron ? 'Electron' : 'Web' }}</div>
          <div>围栏：{{ hasFence ? '已加载' : '未加载' }}｜轨迹：{{ tracksReady ? '已加载' : '未加载' }}</div>
          <div>时间：{{ formatDateTime(nowMs) }}</div>
        </div>
        <div class="ef-legend">
          <div class="ef-legend-title">围栏态势</div>
          <div class="ef-legend-item">
            <span class="ef-dot ef-dot-safe"></span>
            <span>绿色：安全巡检（{{ safeCount }}）</span>
          </div>
          <div class="ef-legend-item">
            <span class="ef-dot ef-dot-warn"></span>
            <span>黄色：临近边界（{{ warnCount }}）</span>
          </div>
          <div class="ef-legend-item">
            <span class="ef-dot ef-dot-alert"></span>
            <span>红色：违规告警（{{ alertCount }}）</span>
          </div>
          <div class="ef-legend-tip">围栏采用倾斜视角 + 护盾挤出模拟 3D 效果，黄色高亮段与人员状态同步刷新。</div>
        </div>
      </div>

      <RightPanel :alarms="alarms" :is-electron="isElectron" @clear="clearAlarms" @export="exportAlarms" />
    </div>

    <TimelineBar
      :start-ms="startMs"
      :end-ms="endMs"
      :now-ms="nowMs"
      :is-playing="isPlaying"
      :speed="speed"
      @toggle-play="togglePlay"
      @reset="resetPlay"
      @set-now-ms="
        (v) => {
          if (v < nowMs) clearAlarms()
          nowMs = v
          updatePersonsAndEvaluate()
        }
      "
      @set-speed="(v) => (speed = v)"
    />
  </div>
</template>

<style scoped>
.ef-layout {
  position: relative;
  overflow: hidden;
  width: 100vw;
  height: 100vh;
  padding: 10px;
  box-sizing: border-box;
  background:
    radial-gradient(circle at 20% 0%, rgba(14, 165, 233, 0.16), transparent 30%),
    radial-gradient(circle at 100% 0%, rgba(59, 130, 246, 0.14), transparent 26%),
    linear-gradient(180deg, #020617, #081227 42%, #06111f 100%);
  color: #e2e8f0;
}

.ef-layout,
.ef-layout * {
  box-sizing: border-box;
}

.ef-atmosphere {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background:
    linear-gradient(90deg, rgba(56, 189, 248, 0.03), transparent 30%, transparent 70%, rgba(56, 189, 248, 0.04)),
    repeating-linear-gradient(
      90deg,
      rgba(125, 211, 252, 0.035) 0,
      rgba(125, 211, 252, 0.035) 1px,
      transparent 1px,
      transparent 72px
    );
  opacity: 0.8;
}

.ef-top {
  position: relative;
  z-index: 30;
  height: 56px;
  margin-bottom: 10px;
}

.ef-top-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  width: 100%;
  height: 100%;
  padding: 0 18px;
  border: 1px solid rgba(148, 163, 184, 0.18);
  border-radius: 8px;
  background: rgba(2, 6, 23, 0.76);
  box-shadow: 0 14px 34px rgba(2, 6, 23, 0.26);
}

.ef-top-title {
  font-size: 15px;
  font-weight: 700;
  letter-spacing: 0.06em;
}

.ef-top-subtitle {
  margin-top: 2px;
  font-size: 11px;
  color: rgba(186, 230, 253, 0.72);
}

.ef-metrics {
  display: flex;
  gap: 18px;
}

.ef-metric {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  min-width: 82px;
}

.ef-metric-label {
  font-size: 11px;
  color: rgba(148, 163, 184, 0.86);
}

.ef-metric strong {
  font-size: 16px;
  color: #e0f2fe;
}

.ef-legend {
  position: absolute;
  left: 14px;
  bottom: 14px;
  z-index: 15;
  width: min(280px, calc(100% - 28px));
  padding: 12px 14px;
  border: 1px solid rgba(125, 211, 252, 0.24);
  border-radius: 8px;
  background: linear-gradient(180deg, rgba(2, 6, 23, 0.7), rgba(8, 19, 38, 0.86));
  box-shadow: 0 0 0 1px rgba(14, 165, 233, 0.08), 0 18px 42px rgba(2, 6, 23, 0.38);
  backdrop-filter: blur(16px);
}

.ef-legend-title {
  margin-bottom: 10px;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #bae6fd;
}

.ef-legend-item {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: rgba(226, 232, 240, 0.86);
}

.ef-legend-item + .ef-legend-item {
  margin-top: 8px;
}

.ef-dot {
  width: 10px;
  height: 10px;
  border-radius: 999px;
  box-shadow: 0 0 12px currentColor;
}

.ef-dot-safe {
  color: #22c55e;
  background: #22c55e;
}

.ef-dot-warn {
  color: #facc15;
  background: #facc15;
}

.ef-dot-alert {
  color: #ef4444;
  background: #ef4444;
}

.ef-legend-tip {
  margin-top: 10px;
  font-size: 11px;
  line-height: 1.5;
  color: rgba(186, 230, 253, 0.72);
}
</style>
