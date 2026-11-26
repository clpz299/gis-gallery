<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  CallbackProperty,
  Cartesian2,
  Cartesian3,
  Cartographic,
  ClockRange,
  ClockStep,
  Color,
  ColorMaterialProperty,
  ConstantProperty,
  CustomDataSource,
  Event,
  ExtrapolationType,
  GeoJsonDataSource,
  HeightReference,
  ImageryLayer,
  JulianDate,
  Material,
  Math as CesiumMath,
  PolylineGlowMaterialProperty,
  Property,
  SampledPositionProperty,
  UrlTemplateImageryProvider,
  VerticalOrigin,
  Viewer
} from 'cesium'
import {
  fenceStore,
  clearAlarms,
  ensureEngine,
  INITIAL_CAMERA_VIEW,
  setHomeView,
  setViewer,
  syncViewerPlayback
} from '../state/fenceStore.js'
import {
  distanceToFenceMeters,
  extractFenceRings,
  getNearestFenceSegment,
  isPointInPolygon
} from '../utils/geo.js'

const containerRef = ref(null)

const PERSON_VISUALS = {
  safe: {
    svg: '#22c55e',
    label: '#bbf7d0',
    aura: '#22c55e',
    outline: '#14532d',
    fenceOpacity: 0.55,
    fenceWidth: 8
  },
  warn: {
    svg: '#facc15',
    label: '#fef08a',
    aura: '#fbbf24',
    outline: '#78350f',
    fenceOpacity: 0.78,
    fenceWidth: 10
  },
  alert: {
    svg: '#ef4444',
    label: '#fecaca',
    aura: '#fb7185',
    outline: '#7f1d1d',
    fenceOpacity: 0.95,
    fenceWidth: 12
  }
}

const SHIELD_CONFIG = Object.freeze({
  raiseDurationMs: 2200,
  targetHeight: 66,
  nearBoundaryMeters: 18,
  highlightDistanceMeters: 28
})

let viewer = null
let bufferDs = null
let trackLayer = null
let alarmDs = null
let fenceVisualDs = null
let shieldRaisedAt = 0

const peopleEntityById = new Map()
const personStateById = new Map()
const personMarkerKeyById = new Map()
const lastDirByPersonId = new Map()
const pathMotionByPersonId = new Map()
const fenceHighlightByPersonId = new Map()
const scratchNext = new JulianDate()
const scratchPrev = new JulianDate()
const personSvgTemplates = {
  left: '',
  right: ''
}
const personSvgCache = new Map()

let materialsRegistered = false

function toCesiumProperty(value, fallback) {
  if (value && typeof value.getValue === 'function') return value
  return new ConstantProperty(value ?? fallback)
}

function fmtTime(ms) {
  const d = new Date(ms)
  const hh = String(d.getHours()).padStart(2, '0')
  const mm = String(d.getMinutes()).padStart(2, '0')
  const ss = String(d.getSeconds()).padStart(2, '0')
  return `${hh}:${mm}:${ss}`
}

function dumpCamera() {
  if (!viewer) return null
  const cam = viewer.camera
  const carto = Cartographic.fromCartesian(cam.positionWC, viewer.scene.globe.ellipsoid)
  const snapshot = {
    destination: {
      lon: CesiumMath.toDegrees(carto.longitude),
      lat: CesiumMath.toDegrees(carto.latitude),
      height: carto.height
    },
    orientation: {
      heading: cam.heading,
      pitch: cam.pitch,
      roll: cam.roll
    }
  }
  return {
    ...snapshot,
    snippet: `viewer.camera.setView({ destination: Cesium.Cartesian3.fromDegrees(${snapshot.destination.lon}, ${snapshot.destination.lat}, ${snapshot.destination.height}), orientation: { heading: ${snapshot.orientation.heading}, pitch: ${snapshot.orientation.pitch}, roll: ${snapshot.orientation.roll} } })`
  }
}

function setCamera(view) {
  if (!viewer || !view?.destination) return
  const d = view.destination
  const o = view.orientation || {}
  viewer.camera.setView({
    destination: Cartesian3.fromDegrees(Number(d.lon), Number(d.lat), Number(d.height)),
    orientation: {
      heading: Number.isFinite(o.heading) ? Number(o.heading) : viewer.camera.heading,
      pitch: Number.isFinite(o.pitch) ? Number(o.pitch) : viewer.camera.pitch,
      roll: Number.isFinite(o.roll) ? Number(o.roll) : viewer.camera.roll
    }
  })
}

function registerAnimatedMaterials() {
  if (materialsRegistered) return
  materialsRegistered = true

  const shieldType = 'FenceEnergyShieldMaterial'
  const trailType = 'FenceTrailMaterial'
  const pulseType = 'FencePulseMaterial'

  Material._materialCache.addMaterial(shieldType, {
    fabric: {
      type: shieldType,
      uniforms: {
        color: Color.fromCssColorString('#22d3ee'),
        accentColor: Color.fromCssColorString('#dbeafe'),
        time: 0,
        speed: 1,
        intensity: 1,
        opacity: 1
      },
      source: `
        czm_material czm_getMaterial(czm_materialInput materialInput)
        {
          czm_material material = czm_getDefaultMaterial(materialInput);
          vec2 st = materialInput.st;
          float scan = fract(st.t * 1.8 - time * speed * 1.2);
          float scanBand = smoothstep(0.02, 0.18, scan) * (1.0 - smoothstep(0.18, 0.34, scan));
          float side = pow(1.0 - clamp(min(st.s, 1.0 - st.s) * 2.0, 0.0, 1.0), 2.8);
          float top = pow(clamp(st.t, 0.0, 1.0), 2.2);
          float lattice = sin((st.s * 26.0 + time * 2.4) * 6.28318) * sin((st.t * 7.0 - time * 1.8) * 6.28318);
          float energy = 0.18 + top * 0.34 + side * 0.5 + scanBand * 0.55 + lattice * 0.05;
          float blend = clamp(top * 0.52 + side * 0.38 + scanBand * 0.6, 0.0, 1.0);
          vec3 rgb = mix(color.rgb, accentColor.rgb, blend);
          material.diffuse = rgb * (0.82 + energy * intensity);
          material.emission = rgb * (0.55 + energy * 1.28 * intensity);
          material.alpha = clamp((0.16 + top * 0.26 + side * 0.28 + scanBand * 0.24) * opacity, 0.0, 0.92);
          return material;
        }
      `
    },
    translucent: () => true
  })

  Material._materialCache.addMaterial(trailType, {
    fabric: {
      type: trailType,
      uniforms: {
        color: Color.fromCssColorString('#38bdf8'),
        accentColor: Color.fromCssColorString('#e0f2fe'),
        time: 0,
        speed: 1,
        intensity: 1,
        opacity: 1
      },
      source: `
        czm_material czm_getMaterial(czm_materialInput materialInput)
        {
          czm_material material = czm_getDefaultMaterial(materialInput);
          vec2 st = materialInput.st;
          float streak = fract(st.s * 4.0 - time * speed * 1.6);
          float beam = smoothstep(0.02, 0.12, streak) * (1.0 - smoothstep(0.12, 0.28, streak));
          float pulse = 0.55 + 0.45 * sin((st.s * 9.0 - time * speed * 2.6) * 6.28318);
          vec3 rgb = mix(color.rgb, accentColor.rgb, clamp(beam + pulse * 0.2, 0.0, 1.0));
          material.diffuse = rgb * (0.88 + beam * 0.7 + pulse * 0.16 * intensity);
          material.emission = rgb * (0.78 + beam * 1.12 * intensity);
          material.alpha = clamp((0.34 + beam * 0.46 + pulse * 0.16) * opacity, 0.0, 0.98);
          return material;
        }
      `
    },
    translucent: () => true
  })

  Material._materialCache.addMaterial(pulseType, {
    fabric: {
      type: pulseType,
      uniforms: {
        color: Color.fromCssColorString('#facc15'),
        accentColor: Color.fromCssColorString('#fefce8'),
        time: 0,
        speed: 1,
        intensity: 1,
        opacity: 1
      },
      source: `
        czm_material czm_getMaterial(czm_materialInput materialInput)
        {
          czm_material material = czm_getDefaultMaterial(materialInput);
          vec2 st = materialInput.st;
          float head = fract(st.s * 2.4 - time * speed * 1.5);
          float wave = smoothstep(0.02, 0.18, head) * (1.0 - smoothstep(0.18, 0.42, head));
          float flicker = 0.82 + 0.18 * sin((time * speed * 8.0 + st.s * 18.0) * 6.28318);
          vec3 rgb = mix(color.rgb, accentColor.rgb, clamp(wave * 0.9 + 0.1, 0.0, 1.0));
          material.diffuse = rgb * (0.92 + wave * 0.65 * intensity);
          material.emission = rgb * (0.95 + wave * 1.22 * intensity);
          material.alpha = clamp((0.44 + wave * 0.38) * flicker * opacity, 0.0, 1.0);
          return material;
        }
      `
    },
    translucent: () => true
  })
}

class AnimatedMaterialProperty {
  constructor(type, options = {}) {
    this._definitionChanged = new Event()
    this._type = type
    this._startedAt = performance.now()
    this.color = toCesiumProperty(options.color, Color.WHITE)
    this.accentColor = toCesiumProperty(options.accentColor, Color.WHITE)
    this.speed = Number(options.speed || 1)
    this.intensity = Number(options.intensity || 1)
    this.opacity = Number(options.opacity ?? 1)
  }

  get isConstant() {
    return false
  }

  get definitionChanged() {
    return this._definitionChanged
  }

  getType() {
    return this._type
  }

  getValue(time, result) {
    const output = result || {}
    output.color = Property.getValueOrClonedDefault(this.color, time, Color.WHITE, output.color)
    output.accentColor = Property.getValueOrClonedDefault(this.accentColor, time, Color.WHITE, output.accentColor)
    output.speed = this.speed
    output.intensity = this.intensity
    output.opacity = this.opacity
    output.time = (performance.now() - this._startedAt) / 1000
    return output
  }

  equals(other) {
    return this === other
  }
}

function getShieldHeight() {
  if (!shieldRaisedAt) return 0
  const elapsed = performance.now() - shieldRaisedAt
  const progress = Math.min(1, elapsed / SHIELD_CONFIG.raiseDurationMs)
  const eased = 1 - Math.pow(1 - progress, 3)
  return SHIELD_CONFIG.targetHeight * eased
}

function getAuraScale(personId, time) {
  const phaseSeed = Array.from(String(personId)).reduce((sum, ch) => sum + ch.charCodeAt(0), 0)
  const timeMs = time ? JulianDate.toDate(time).getTime() : performance.now()
  return 0.85 + 0.15 * Math.sin(timeMs / 240 + phaseSeed * 0.17)
}

function getAuraRadius(personId, time) {
  const state = personStateById.get(personId) || 'safe'
  const base = state === 'alert' ? 20 : state === 'warn' ? 16 : 12
  return base * getAuraScale(personId, time)
}

async function preloadPersonSvgTemplates() {
  if (personSvgTemplates.left && personSvgTemplates.right) return
  const [leftSvg, rightSvg] = await Promise.all([
    fetch('/roam-left.svg').then((res) => res.text()),
    fetch('/roam-right.svg').then((res) => res.text())
  ])
  personSvgTemplates.left = leftSvg
  personSvgTemplates.right = rightSvg
}

function tintSvg(template, fillColor) {
  if (!template) return ''
  const glowDefs = `
    <defs>
      <filter id="personGlow" x="-60%" y="-60%" width="220%" height="220%">
        <feDropShadow dx="0" dy="0" stdDeviation="18" flood-color="${fillColor}" flood-opacity="0.7"/>
      </filter>
    </defs>
  `
  let svg = template.replace(/<svg\b([^>]*)>/, '<svg$1>')
  svg = svg.replace(/<path\b([^>]*)>/g, (match, attrs) => {
    const filtered = attrs.includes('filter=')
      ? attrs.replace(/filter="[^"]*"/, 'filter="url(#personGlow)"')
      : `${attrs} filter="url(#personGlow)"`
    if (/fill="[^"]*"/.test(filtered)) return `<path${filtered.replace(/fill="[^"]*"/, `fill="${fillColor}"`)}>`
    return `<path${filtered} fill="${fillColor}">`
  })
  if (svg.includes('<defs>')) {
    svg = svg.replace('<defs>', `${glowDefs}<defs>`)
  } else {
    svg = svg.replace(/<svg\b[^>]*>/, (tag) => `${tag}${glowDefs}`)
  }
  return svg
}

function getPersonMarkerImage(direction, state) {
  const dir = direction === 'left' ? 'left' : 'right'
  const visual = PERSON_VISUALS[state] || PERSON_VISUALS.safe
  const cacheKey = `${dir}:${visual.svg}`
  if (personSvgCache.has(cacheKey)) return personSvgCache.get(cacheKey)

  const template = personSvgTemplates[dir]
  if (!template) return dir === 'left' ? '/roam-left.svg' : '/roam-right.svg'

  const svg = tintSvg(template, visual.svg)
  const dataUrl = `data:image/svg+xml;charset=UTF-8,${encodeURIComponent(svg)}`
  personSvgCache.set(cacheKey, dataUrl)
  return dataUrl
}

function clearFenceVisuals() {
  if (!viewer) return
  if (fenceVisualDs) viewer.dataSources.remove(fenceVisualDs, true)
  fenceVisualDs = null
  fenceHighlightByPersonId.clear()
}

function buildFenceVisuals() {
  if (!viewer || !fenceStore.data.fenceFeature) return
  clearFenceVisuals()
  registerAnimatedMaterials()

  fenceVisualDs = new CustomDataSource('fence-visuals')
  fenceVisualDs.show = fenceStore.render.showFence
  viewer.dataSources.add(fenceVisualDs)

  shieldRaisedAt = performance.now()
  const rings = extractFenceRings(fenceStore.data.fenceFeature)

  rings.forEach((ring, index) => {
    const degrees = ring.flat()
    const positions = Cartesian3.fromDegreesArray(degrees)
    const ringLength = ring.length

    fenceVisualDs.entities.add({
      id: `shield:${index}`,
      wall: {
        positions,
        minimumHeights: new Array(ringLength).fill(0),
        maximumHeights: new CallbackProperty(() => new Array(ringLength).fill(getShieldHeight()), false),
        material: new AnimatedMaterialProperty('FenceEnergyShieldMaterial', {
          color: Color.fromCssColorString('#0ea5e9').withAlpha(0.8),
          accentColor: Color.fromCssColorString('#dbeafe').withAlpha(1),
          speed: 0.85,
          intensity: 1.2,
          opacity: 0.9
        })
      }
    })

    fenceVisualDs.entities.add({
      id: `edge-core:${index}`,
      polyline: {
        positions,
        clampToGround: true,
        width: 2.5,
        material: new PolylineGlowMaterialProperty({
          glowPower: 0.22,
          color: Color.fromCssColorString('#67e8f9').withAlpha(0.95)
        })
      }
    })

    fenceVisualDs.entities.add({
      id: `edge-trail:${index}`,
      polyline: {
        positions,
        clampToGround: true,
        width: 8,
        material: new AnimatedMaterialProperty('FenceTrailMaterial', {
          color: Color.fromCssColorString('#0ea5e9').withAlpha(0.6),
          accentColor: Color.fromCssColorString('#e0f2fe').withAlpha(1),
          speed: 1.25,
          intensity: 1.1,
          opacity: 0.82
        })
      }
    })
  })
}

async function loadFence() {
  if (!viewer || !fenceStore.data.fenceFeature) return
  buildFenceVisuals()
  setHomeView(INITIAL_CAMERA_VIEW)
  setCamera(INITIAL_CAMERA_VIEW)
}

async function loadBuffer() {
  if (!viewer || !fenceStore.data.bufferGeoJson) return
  if (bufferDs) viewer.dataSources.remove(bufferDs, true)
  bufferDs = await GeoJsonDataSource.load(fenceStore.data.bufferGeoJson, {
    stroke: Color.fromCssColorString('#f8fafc').withAlpha(0.38),
    fill: Color.fromCssColorString('#38bdf8').withAlpha(0.08),
    strokeWidth: 2,
    clampToGround: true
  })
  bufferDs.show = fenceStore.render.showBuffer
  viewer.dataSources.add(bufferDs)
}

function clearTracks() {
  if (!viewer) return
  if (trackLayer) viewer.dataSources.remove(trackLayer, true)
  trackLayer = new CustomDataSource('tracks')
  viewer.dataSources.add(trackLayer)
  peopleEntityById.clear()
  personStateById.clear()
  personMarkerKeyById.clear()
  pathMotionByPersonId.clear()
  for (const entity of fenceHighlightByPersonId.values()) {
    fenceVisualDs?.entities.remove(entity)
  }
  fenceHighlightByPersonId.clear()
}

function setClockByTrack() {
  if (!viewer) return
  const start = fenceStore.runtime.startTimeMs
  const end = fenceStore.runtime.endTimeMs
  if (!start || !end || end <= start) return
  viewer.clock.startTime = JulianDate.fromDate(new Date(start))
  viewer.clock.stopTime = JulianDate.fromDate(new Date(end))
  const current = fenceStore.runtime.currentTimeMs || start
  const currentTimeMs = current >= end ? start : current
  fenceStore.runtime.currentTimeMs = currentTimeMs
  viewer.clock.currentTime = JulianDate.fromDate(new Date(currentTimeMs))
  viewer.clock.clockRange = ClockRange.LOOP_STOP
  viewer.clock.clockStep = ClockStep.SYSTEM_CLOCK_MULTIPLIER
  viewer.clock.canAnimate = true
  syncViewerPlayback()
}

function createAuraCallbacks(personId) {
  const getVisual = () => PERSON_VISUALS[personStateById.get(personId) || 'safe'] || PERSON_VISUALS.safe
  return {
    semiMajorAxis: new CallbackProperty((time) => getAuraRadius(personId, time) + 0.01, false),
    semiMinorAxis: new CallbackProperty((time) => getAuraRadius(personId, time), false),
    material: new ColorMaterialProperty(
      new CallbackProperty(() => {
        const visual = getVisual()
        const state = personStateById.get(personId) || 'safe'
        const alpha = state === 'alert' ? 0.18 : state === 'warn' ? 0.14 : 0.1
        return Color.fromCssColorString(visual.aura).withAlpha(alpha)
      }, false)
    ),
    outlineColor: new CallbackProperty(() => {
      const visual = getVisual()
      const state = personStateById.get(personId) || 'safe'
      const alpha = state === 'alert' ? 0.95 : state === 'warn' ? 0.85 : 0.7
      return Color.fromCssColorString(visual.aura).withAlpha(alpha)
    }, false)
  }
}

function applyPersonMarker(personId, direction, state, personName) {
  const entity = peopleEntityById.get(personId)
  if (!entity?.billboard) return

  const dir = direction === 'left' ? 'left' : 'right'
  const markerKey = `${dir}:${state}`
  if (personMarkerKeyById.get(personId) !== markerKey) {
    entity.billboard.image = getPersonMarkerImage(dir, state)
    personMarkerKeyById.set(personId, markerKey)
  }

  if (entity.label) {
    const visual = PERSON_VISUALS[state] || PERSON_VISUALS.safe
    entity.label.text = personName
    entity.label.fillColor = Color.fromCssColorString(visual.label)
    entity.label.outlineColor = Color.fromCssColorString(visual.outline)
  }
}

function buildPersonEntity(track) {
  const position = new SampledPositionProperty()
  for (const p of track.points) {
    position.addSample(JulianDate.fromDate(new Date(p.t)), Cartesian3.fromDegrees(p.lon, p.lat, p.alt || 0))
  }
  position.forwardExtrapolationType = ExtrapolationType.HOLD
  position.forwardExtrapolationDuration = Number.POSITIVE_INFINITY
  position.backwardExtrapolationType = ExtrapolationType.HOLD
  position.backwardExtrapolationDuration = Number.POSITIVE_INFINITY

  let initialDir = 'right'
  if (track.points?.length >= 2) {
    const dLon = Number(track.points[1].lon) - Number(track.points[0].lon)
    if (Math.abs(dLon) > 1e-7) initialDir = dLon >= 0 ? 'right' : 'left'
  }

  lastDirByPersonId.set(track.personId, initialDir)
  personStateById.set(track.personId, 'safe')

  const aura = createAuraCallbacks(track.personId)
  trackLayer.entities.add({
    id: `aura:${track.personId}`,
    position,
    show: fenceStore.render.showPeople,
    ellipse: {
      semiMajorAxis: aura.semiMajorAxis,
      semiMinorAxis: aura.semiMinorAxis,
      height: 0,
      heightReference: HeightReference.CLAMP_TO_GROUND,
      material: aura.material,
      outline: true,
      outlineWidth: 2,
      outlineColor: aura.outlineColor
    }
  })

  const entity = trackLayer.entities.add({
    id: `person:${track.personId}`,
    position,
    show: fenceStore.render.showPeople,
    billboard: {
      image: getPersonMarkerImage(initialDir, 'safe'),
      width: 30,
      height: 30,
      verticalOrigin: VerticalOrigin.BOTTOM,
      heightReference: HeightReference.CLAMP_TO_GROUND,
      disableDepthTestDistance: Number.POSITIVE_INFINITY
    },
    label: {
      text: track.personName,
      font: '600 12px sans-serif',
      fillColor: Color.fromCssColorString(PERSON_VISUALS.safe.label),
      outlineColor: Color.fromCssColorString(PERSON_VISUALS.safe.outline),
      outlineWidth: 3,
      pixelOffset: new Cartesian2(0, -30),
      disableDepthTestDistance: Number.POSITIVE_INFINITY
    }
  })

  const degrees = []
  for (const p of track.points) degrees.push(p.lon, p.lat, p.alt || 0)
  trackLayer.entities.add({
    id: `track:${track.personId}`,
    show: fenceStore.render.showTrack,
    polyline: {
      positions: Cartesian3.fromDegreesArrayHeights(degrees),
      width: 3.5,
      material: new PolylineGlowMaterialProperty({
        glowPower: 0.18,
        color: Color.fromCssColorString('#38bdf8').withAlpha(0.92)
      }),
      clampToGround: true
    }
  })

  peopleEntityById.set(track.personId, entity)
}

function buildTracks() {
  if (!viewer) return
  clearTracks()
  for (const track of fenceStore.data.tracks) buildPersonEntity(track)
  setClockByTrack()
}

function ensureAlarmLayer() {
  if (!viewer) return
  if (!alarmDs) {
    alarmDs = new GeoJsonDataSource('alarms')
    viewer.dataSources.add(alarmDs)
  }
  alarmDs.show = fenceStore.render.showAlarms
}

function pushAlarm({ personId, personName, type, reason, motion, distanceMeters, lon, lat, timeMs }) {
  const id = `${personId}-${type}-${timeMs}`
  fenceStore.alarms.unshift({
    id,
    timeMs,
    timeText: fmtTime(timeMs),
    personId,
    personName,
    type,
    reason,
    motion: motion || '',
    lon,
    lat,
    distanceMeters: Number.isFinite(distanceMeters) ? distanceMeters : 0,
    handled: false
  })
  if (fenceStore.alarms.length > 200) fenceStore.alarms.length = 200

}

function updateFenceHighlight(personId, lon, lat, state, distanceMeters) {
  const visual = PERSON_VISUALS[state] || PERSON_VISUALS.safe
  const shouldShow =
    Boolean(fenceVisualDs) &&
    fenceStore.render.showFence &&
    fenceStore.render.showPeople &&
    (state !== 'safe' || distanceMeters <= SHIELD_CONFIG.highlightDistanceMeters)

  let entity = fenceHighlightByPersonId.get(personId)

  if (!shouldShow) {
    if (entity) entity.show = false
    return
  }

  const coords = getNearestFenceSegment(
    lon,
    lat,
    fenceStore.data.fenceFeature,
    state === 'alert' ? 100 : state === 'warn' ? 80 : 60
  )

  if (!coords.length) {
    if (entity) entity.show = false
    return
  }

  const positions = Cartesian3.fromDegreesArray(coords.flat())
  if (!entity) {
    entity = fenceVisualDs.entities.add({
      id: `highlight:${personId}`,
      polyline: {
        positions,
        clampToGround: true,
        width: visual.fenceWidth,
        material: new AnimatedMaterialProperty('FencePulseMaterial', {
          color: Color.fromCssColorString('#facc15').withAlpha(0.82),
          accentColor: Color.fromCssColorString('#fff7ae').withAlpha(1),
          speed: state === 'alert' ? 1.6 : 1.15,
          intensity: state === 'alert' ? 1.45 : 1.15,
          opacity: visual.fenceOpacity
        })
      }
    })
    fenceHighlightByPersonId.set(personId, entity)
  } else {
    entity.polyline.positions = positions
    entity.polyline.width = visual.fenceWidth
    entity.polyline.material = new AnimatedMaterialProperty('FencePulseMaterial', {
      color: Color.fromCssColorString('#facc15').withAlpha(0.82),
      accentColor: Color.fromCssColorString('#fff7ae').withAlpha(1),
      speed: state === 'alert' ? 1.6 : 1.15,
      intensity: state === 'alert' ? 1.45 : 1.15,
      opacity: visual.fenceOpacity
    })
  }

  entity.show = true
}

function resolvePersonState({ inFence, inAllowed, distanceMeters, violations }) {
  if (violations.length || !inAllowed || !inFence) return 'alert'
  if (distanceMeters <= SHIELD_CONFIG.nearBoundaryMeters) return 'warn'
  return 'safe'
}

function evaluateOnTick(clock) {
  const now = JulianDate.toDate(clock.currentTime).getTime()
  const prevNow = fenceStore.runtime.currentTimeMs || 0
  if (prevNow && now < prevNow) clearAlarms()
  fenceStore.runtime.currentTimeMs = now
  if (!fenceStore.data.fenceFeature || !fenceStore.data.tracks.length) return

  ensureAlarmLayer()
  const engine = ensureEngine()

  for (const track of fenceStore.data.tracks) {
    const entity = peopleEntityById.get(track.personId)
    const pos = entity?.position?.getValue(clock.currentTime)
    if (!pos) continue

    const carto = viewer.scene.globe.ellipsoid.cartesianToCartographic(pos)
    const lon = CesiumMath.toDegrees(carto.longitude)
    const lat = CesiumMath.toDegrees(carto.latitude)

    let direction = lastDirByPersonId.get(track.personId) || 'right'
    const prevTime = JulianDate.addSeconds(clock.currentTime, -1, scratchPrev)
    const posPrev = entity?.position?.getValue(prevTime)
    if (posPrev) {
      const cartoPrev = viewer.scene.globe.ellipsoid.cartesianToCartographic(posPrev)
      const dLon = lon - CesiumMath.toDegrees(cartoPrev.longitude)
      if (Math.abs(dLon) > 1e-7) direction = dLon >= 0 ? 'right' : 'left'
    } else {
      const nextTime = JulianDate.addSeconds(clock.currentTime, 1, scratchNext)
      const posNext = entity?.position?.getValue(nextTime)
      if (posNext) {
        const cartoNext = viewer.scene.globe.ellipsoid.cartesianToCartographic(posNext)
        const dLon = CesiumMath.toDegrees(cartoNext.longitude) - lon
        if (Math.abs(dLon) > 1e-7) direction = dLon >= 0 ? 'right' : 'left'
      }
    }
    lastDirByPersonId.set(track.personId, direction)

    const violations = engine.evaluate({
      nowMs: now,
      personId: track.personId,
      personName: track.personName,
      lon,
      lat,
      fenceFeature: fenceStore.data.fenceFeature,
      allowedFeature: fenceStore.data.allowedGeoJson,
      pathMotion:
        pathMotionByPersonId.get(track.personId) ||
        (() => {
          if (!fenceStore.data.fenceFeature || !track.points?.length) return ''
          const start = track.points[0]
          const end = track.points[track.points.length - 1]
          const endIn = isPointInPolygon(end.lon, end.lat, fenceStore.data.fenceFeature)
          const motion = endIn ? 'IN' : 'OUT'
          pathMotionByPersonId.set(track.personId, motion)
          return motion
        })()
    })

    const inFence = fenceStore.data.fenceFeature
      ? isPointInPolygon(lon, lat, fenceStore.data.fenceFeature)
      : false
    const inAllowed = fenceStore.data.allowedGeoJson
      ? isPointInPolygon(lon, lat, fenceStore.data.allowedGeoJson)
      : inFence
    const distanceMeters = fenceStore.data.fenceFeature
      ? distanceToFenceMeters(lon, lat, fenceStore.data.fenceFeature)
      : 0
    const state = resolvePersonState({
      inFence,
      inAllowed,
      distanceMeters,
      violations
    })

    personStateById.set(track.personId, state)
    applyPersonMarker(track.personId, direction, state, track.personName)
    updateFenceHighlight(track.personId, lon, lat, state, distanceMeters)

    for (const violation of violations) {
      pushAlarm({
        personId: track.personId,
        personName: track.personName,
        type: violation.type,
        reason: violation.reason,
        motion: violation.motion,
        distanceMeters: violation.distanceMeters,
        lon,
        lat,
        timeMs: now
      })
    }
  }
}

onMounted(async () => {
  if (!containerRef.value) return

  registerAnimatedMaterials()
  await preloadPersonSvgTemplates()

  const imageryProvider = new UrlTemplateImageryProvider({
    url: 'https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'
  })
  const baseLayer = new ImageryLayer(imageryProvider)

  viewer = new Viewer(containerRef.value, {
    animation: false,
    timeline: false,
    baseLayerPicker: false,
    geocoder: false,
    homeButton: false,
    sceneModePicker: false,
    navigationHelpButton: false,
    infoBox: false,
    selectionIndicator: true,
    fullscreenButton: false,
    baseLayer
  })

  viewer.scene.globe.depthTestAgainstTerrain = false
  viewer.scene.globe.enableLighting = false
  viewer.scene.skyAtmosphere.show = true
  viewer.scene.fog.enabled = false
  viewer.scene.highDynamicRange = true
  viewer.scene.screenSpaceCameraController.minimumZoomDistance = 120

  setViewer(viewer)
  syncViewerPlayback()
  ensureAlarmLayer()

  window.__efCesium = {
    dumpCamera,
    setCamera,
    get viewer() {
      return viewer
    }
  }

  viewer.clock.onTick.addEventListener(evaluateOnTick)

  if (fenceStore.data.fenceFeature) await loadFence()
  if (fenceStore.data.bufferGeoJson) await loadBuffer()
  if (fenceStore.data.tracks.length) buildTracks()
})

onBeforeUnmount(() => {
  if (viewer) {
    viewer.clock.onTick.removeEventListener(evaluateOnTick)
    viewer.destroy()
  }
  viewer = null
  setViewer(null)
  if (window.__efCesium) delete window.__efCesium
})

watch(
  () => fenceStore.data.fenceGeoJson,
  async (value) => {
    if (!value || !viewer) return
    await loadFence()
  }
)

watch(
  () => fenceStore.data.bufferGeoJson,
  async (value) => {
    if (!value || !viewer) return
    await loadBuffer()
  }
)

watch(
  () => fenceStore.data.tracks,
  () => {
    if (!viewer) return
    buildTracks()
  }
)

watch(
  () => fenceStore.render.showFence,
  (value) => {
    if (fenceVisualDs) fenceVisualDs.show = value
    if (!value) {
      for (const entity of fenceHighlightByPersonId.values()) entity.show = false
    }
  }
)

watch(
  () => fenceStore.render.showBuffer,
  (value) => {
    if (bufferDs) bufferDs.show = value
  }
)

watch(
  () => fenceStore.render.showAlarms,
  (value) => {
    if (alarmDs) alarmDs.show = value
  }
)

watch(
  () => fenceStore.render.showTrack,
  (value) => {
    if (!trackLayer) return
    for (const entity of trackLayer.entities.values) {
      if (typeof entity.id === 'string' && entity.id.startsWith('track:')) entity.show = value
    }
  }
)

watch(
  () => fenceStore.render.showPeople,
  (value) => {
    if (!trackLayer) return
    for (const entity of trackLayer.entities.values) {
      if (typeof entity.id === 'string' && (entity.id.startsWith('person:') || entity.id.startsWith('aura:'))) {
        entity.show = value
      }
    }
    if (!value) {
      for (const entity of fenceHighlightByPersonId.values()) entity.show = false
    }
  }
)

watch(
  () => fenceStore.alarms.length,
  (length) => {
    if (length === 0 && alarmDs) alarmDs.entities.removeAll()
  }
)

watch(
  () => fenceStore.playback.playing,
  () => syncViewerPlayback()
)

watch(
  () => fenceStore.playback.speed,
  () => syncViewerPlayback()
)
</script>

<template>
  <div class="main3d">
    <div ref="containerRef" class="cesium-container"></div>
    <div class="hud-scan" aria-hidden="true"></div>
  </div>
</template>

<style scoped>
.main3d {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background:
    radial-gradient(circle at top, rgba(56, 189, 248, 0.16), transparent 32%),
    radial-gradient(circle at 80% 20%, rgba(59, 130, 246, 0.2), transparent 22%),
    linear-gradient(180deg, rgba(2, 6, 23, 0.12), rgba(2, 6, 23, 0.45));
}

.cesium-container {
  width: 100%;
  height: 100%;
}

.hud-scan {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background:
    linear-gradient(180deg, rgba(14, 165, 233, 0.04), transparent 18%, transparent 82%, rgba(14, 165, 233, 0.05)),
    repeating-linear-gradient(
      180deg,
      rgba(148, 163, 184, 0.05) 0,
      rgba(148, 163, 184, 0.05) 1px,
      transparent 1px,
      transparent 10px
    );
  mix-blend-mode: screen;
}
</style>
