import { reactive } from 'vue'
import { createAllowedArea, createBufferArea, mergeFenceFeatures } from '../utils/geo.js'
import { generateTimedTracksFromTrajectoryGeoJson } from '../utils/trackGenerator.js'
import { createRuleEngine } from '../engine/RuleEngine.js'
import { Cartesian3, JulianDate } from 'cesium'

export const fenceStore = reactive({
  dataSource: {
    fenceUrl: '/basic-data/xibuanquan.json',
    trajectoryUrl: '/basic-data/walking_trajectory.json'
  },
  config: {
    accessTime: {
      start: '09:00',
      end: '18:00'
    },
    trackStepMeters: 4,
    offsetMeters: 50,
    bufferMeters: 0,
    alarmEnabled: true
  },
  render: {
    showFence: true,
    showBuffer: true,
    showTrack: true,
    showPeople: true,
    showAlarms: true
  },
  playback: {
    playing: true,
    speed: 5
  },
  runtime: {
    loading: false,
    error: '',
    currentTimeMs: 0,
    startTimeMs: 0,
    endTimeMs: 0
  },
  data: {
    fenceGeoJson: null,
    fenceFeature: null,
    bufferGeoJson: null,
    allowedGeoJson: null,
    trajectoryGeoJson: null,
    tracks: [],
    people: []
  },
  alarms: [],
  viewer: null,
  engine: null,
  camera: {
    homeView: null
  }
})

let playbackRafId = 0
let playbackLastFrameMs = 0

export const INITIAL_CAMERA_VIEW = Object.freeze({
  destination: {
    lon: 104.05707260161442,
    lat: 30.547515588659184,
    height: 578.8630145957377
  },
  orientation: {
    heading: 1.3322676295501878e-13,
    pitch: -0.9501663788251915,
    roll: 5.1514348342607263e-14
  }
})

export function ensureEngine() {
  if (fenceStore.engine) return fenceStore.engine
  fenceStore.engine = createRuleEngine({
    getConfig: () => fenceStore.config
  })
  return fenceStore.engine
}

export function setViewer(viewer) {
  fenceStore.viewer = viewer
  if (!viewer) {
    stopPlaybackLoop()
    return
  }
  syncViewerPlayback()
}

export function setHomeView(view) {
  fenceStore.camera.homeView = view || null
}

export function flyHome() {
  if (!fenceStore.viewer) return
  const home = fenceStore.camera.homeView || INITIAL_CAMERA_VIEW
  if (home?.destination) {
    const d = home.destination
    const o = home.orientation || {}
    fenceStore.viewer.camera.flyTo({
      destination: Cartesian3.fromDegrees(Number(d.lon), Number(d.lat), Number(d.height)),
      orientation: {
        heading: Number.isFinite(o.heading) ? Number(o.heading) : 0,
        pitch: Number.isFinite(o.pitch) ? Number(o.pitch) : -0.95,
        roll: Number.isFinite(o.roll) ? Number(o.roll) : 0
      },
      duration: 0.6
    })
    return
  }
  fenceStore.viewer.camera.flyHome(0.6)
}

export function flyToLonLat(lon, lat) {
  if (!fenceStore.viewer) return
  fenceStore.viewer.camera.flyTo({
    destination: Cartesian3.fromDegrees(Number(lon), Number(lat), 400)
  })
}

export function setAccessTime(start, end) {
  fenceStore.config.accessTime.start = start
  fenceStore.config.accessTime.end = end
}

export function setOffsetMeters(v) {
  fenceStore.config.offsetMeters = Number.isFinite(v) ? v : 0
  recomputeAreas()
  clearAlarms()
}

export function setBufferMeters(v) {
  fenceStore.config.bufferMeters = Number.isFinite(v) ? v : 0
  recomputeAreas()
  clearAlarms()
}

export function setAlarmEnabled(v) {
  fenceStore.config.alarmEnabled = v
}

export function togglePlaying() {
  fenceStore.playback.playing = !fenceStore.playback.playing
  syncViewerPlayback()
}

export function setPlaying(v) {
  fenceStore.playback.playing = v
  syncViewerPlayback()
}

export function setPlaybackSpeed(v) {
  fenceStore.playback.speed = v
  playbackLastFrameMs = 0
  syncViewerPlayback()
}

function applyCurrentTimeMs(ms, { clearOnRewind = true } = {}) {
  const prev = fenceStore.runtime.currentTimeMs || 0
  fenceStore.runtime.currentTimeMs = ms
  if (clearOnRewind && prev && ms < prev) clearAlarms()
  if (fenceStore.viewer) {
    fenceStore.viewer.clock.currentTime = JulianDate.fromDate(new Date(ms))
    fenceStore.viewer.scene?.requestRender?.()
  }
}

export function setCurrentTimeMs(ms) {
  playbackLastFrameMs = 0
  applyCurrentTimeMs(ms)
}

export function clearAlarms() {
  fenceStore.alarms.splice(0, fenceStore.alarms.length)
  const engine = ensureEngine()
  engine.reset()
}

export async function refreshFence() {
  fenceStore.runtime.loading = true
  fenceStore.runtime.error = ''
  try {
    const res = await fetch(fenceStore.dataSource.fenceUrl)
    if (!res.ok) throw new Error(`load fence failed: ${res.status}`)
    const geojson = await res.json()
    fenceStore.data.fenceGeoJson = geojson
    fenceStore.data.fenceFeature = mergeFenceFeatures(geojson)
    recomputeAreas()
    clearAlarms()
  } catch (e) {
    fenceStore.runtime.error = String(e?.message || e)
  } finally {
    fenceStore.runtime.loading = false
  }
}

export async function refreshTrajectory() {
  fenceStore.runtime.loading = true
  fenceStore.runtime.error = ''
  try {
    const res = await fetch(fenceStore.dataSource.trajectoryUrl)
    if (!res.ok) throw new Error(`load trajectory failed: ${res.status}`)
    const geojson = await res.json()
    fenceStore.data.trajectoryGeoJson = geojson
    regenerateTracks()
    clearAlarms()
  } catch (e) {
    fenceStore.runtime.error = String(e?.message || e)
  } finally {
    fenceStore.runtime.loading = false
  }
}

export function regenerateTracks() {
  if (!fenceStore.data.trajectoryGeoJson) return
  clearAlarms()
  const base = Date.now()
  const today = new Date(base)
  today.setHours(8, 45, 0, 0)
  const tracks = generateTimedTracksFromTrajectoryGeoJson(fenceStore.data.trajectoryGeoJson, {
    startTimeMs: today.getTime(),
    stepMeters: fenceStore.config.trackStepMeters,
    minDtMs: 500,
    maxDtMs: 2500,
    startOffsetPerPersonMs: 0
  })
  fenceStore.data.tracks = tracks
  fenceStore.data.people = tracks.map((t) => ({ id: t.personId, name: t.personName }))

  const allPoints = tracks.flatMap((t) => t.points || [])
  if (allPoints.length) {
    allPoints.sort((a, b) => a.t - b.t)
    fenceStore.runtime.startTimeMs = allPoints[0].t
    fenceStore.runtime.endTimeMs = allPoints[allPoints.length - 1].t
    if (
      !fenceStore.runtime.currentTimeMs ||
      fenceStore.runtime.currentTimeMs < fenceStore.runtime.startTimeMs ||
      fenceStore.runtime.currentTimeMs > fenceStore.runtime.endTimeMs
    ) {
      fenceStore.runtime.currentTimeMs = fenceStore.runtime.startTimeMs
    }
  }
}

export function recomputeAreas() {
  if (!fenceStore.data.fenceFeature) return
  const buffer = createBufferArea(fenceStore.data.fenceFeature, fenceStore.config.bufferMeters)
  fenceStore.data.bufferGeoJson = buffer
  fenceStore.data.allowedGeoJson = createAllowedArea(
    fenceStore.data.fenceFeature,
    fenceStore.config.bufferMeters,
    fenceStore.config.offsetMeters
  )
}

export function syncViewerPlayback() {
  if (fenceStore.playback.playing) startPlaybackLoop()
  else stopPlaybackLoop()

  const clock = fenceStore.viewer?.clock
  if (!clock) return

  if (
    fenceStore.playback.playing &&
    clock.startTime &&
    clock.stopTime &&
    JulianDate.greaterThanOrEquals(clock.currentTime, clock.stopTime)
  ) {
    clock.currentTime = JulianDate.clone(clock.startTime)
  }
  clock.canAnimate = true
  clock.shouldAnimate = false
  clock.multiplier = fenceStore.playback.speed
}

function startPlaybackLoop() {
  if (playbackRafId || typeof requestAnimationFrame !== 'function') return
  playbackLastFrameMs = 0
  playbackRafId = requestAnimationFrame(advancePlaybackFrame)
}

function stopPlaybackLoop() {
  if (!playbackRafId || typeof cancelAnimationFrame !== 'function') return
  cancelAnimationFrame(playbackRafId)
  playbackRafId = 0
  playbackLastFrameMs = 0
}

function advancePlaybackFrame(frameMs) {
  playbackRafId = 0
  if (!fenceStore.playback.playing) {
    playbackLastFrameMs = 0
    return
  }

  const start = fenceStore.runtime.startTimeMs || 0
  const end = fenceStore.runtime.endTimeMs || 0
  if (!start || !end || end <= start) {
    playbackLastFrameMs = frameMs
    playbackRafId = requestAnimationFrame(advancePlaybackFrame)
    return
  }

  if (!playbackLastFrameMs) playbackLastFrameMs = frameMs
  const deltaMs = Math.max(0, frameMs - playbackLastFrameMs)
  playbackLastFrameMs = frameMs

  const duration = end - start
  const current = fenceStore.runtime.currentTimeMs || start
  let next = current + deltaMs * fenceStore.playback.speed
  if (next >= end) {
    next = start + ((next - start) % duration)
    clearAlarms()
  }

  applyCurrentTimeMs(next, { clearOnRewind: false })
  playbackRafId = requestAnimationFrame(advancePlaybackFrame)
}
