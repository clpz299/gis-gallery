<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as turf from '@turf/turf'
import {
  BillboardGraphics,
  CallbackProperty,
  Cartesian2,
  Cartesian3,
  Cartographic,
  Color,
  ColorMaterialProperty,
  CustomDataSource,
  defined,
  Entity,
  GeoJsonDataSource,
  HeightReference,
  ImageryLayer,
  JulianDate,
  LabelStyle,
  Math as CesiumMath,
  PolygonHierarchy,
  PolylineGlowMaterialProperty,
  Rectangle,
  ScreenSpaceEventHandler,
  ScreenSpaceEventType,
  UrlTemplateImageryProvider,
  VerticalOrigin,
  Viewer
} from 'cesium'
import type { AlarmEvent, PersonPose } from '@/efence/types'

type GeojsonFc = GeoJSON.FeatureCollection

const props = defineProps<{
  fenceGeoJson: GeojsonFc
  bufferFeature: GeoJSON.Feature | null
  allowedFeature: GeoJSON.Feature | null
  tracksGeoJson: GeojsonFc
  persons: PersonPose[]
  alarms: AlarmEvent[]
  highlightSegment: GeoJSON.Feature<GeoJSON.LineString> | null
}>()

const emit = defineEmits<{
  (e: 'fenceChanged', geojson: GeojsonFc): void
}>()

const rootEl = ref<HTMLDivElement | null>(null)
const emptyFc: GeojsonFc = { type: 'FeatureCollection', features: [] }
const fenceFc = computed<GeojsonFc>(() => props.fenceGeoJson ?? emptyFc)
const tracksFc = computed<GeojsonFc>(() => props.tracksGeoJson ?? emptyFc)

let viewer: Viewer | null = null
let fenceDs: GeoJsonDataSource | null = null
let bufferDs: GeoJsonDataSource | null = null
let allowedDs: GeoJsonDataSource | null = null
let trackDs: GeoJsonDataSource | null = null
let peopleDs: CustomDataSource | null = null
let alarmDs: CustomDataSource | null = null
let visualDs: CustomDataSource | null = null
let highlightDs: CustomDataSource | null = null
let drawDs: CustomDataSource | null = null
let drawHandler: ScreenSpaceEventHandler | null = null
let shieldRaisedAt = 0

const personEntityById = new Map<string, any>()

const TARGET_SHIELD_HEIGHT = 66
const SHIELD_RAISE_DURATION_MS = 2200

function ensureClosedRing(coords: number[][]) {
  if (!Array.isArray(coords) || !coords.length) return []
  const ring = coords
    .map((coord) => (Array.isArray(coord) && coord.length >= 2 ? [Number(coord[0]), Number(coord[1])] : null))
    .filter(Boolean) as [number, number][]

  if (!ring.length) return []
  const first = ring[0]
  const last = ring[ring.length - 1]
  if (first[0] !== last[0] || first[1] !== last[1]) ring.push([first[0], first[1]])
  return ring
}

function extractFenceRings(feature: GeoJSON.Feature | null | undefined) {
  if (!feature?.geometry) return [] as [number, number][][]
  const geometry = feature.geometry

  if (geometry.type === 'Polygon') {
    return geometry.coordinates.map((ring) => ensureClosedRing(ring as number[][])).filter((ring) => ring.length >= 4)
  }

  if (geometry.type === 'MultiPolygon') {
    return geometry.coordinates
      .flatMap((polygon) => polygon.map((ring) => ensureClosedRing(ring as number[][])))
      .filter((ring) => ring.length >= 4)
  }

  return [] as [number, number][][]
}

function getMainFenceFeature() {
  const feature = fenceFc.value.features?.[0]
  return feature ?? null
}

function cubicEaseOut(t: number) {
  return 1 - Math.pow(1 - Math.max(0, Math.min(1, t)), 3)
}

function getShieldHeight() {
  const progress = Math.min(1, (performance.now() - shieldRaisedAt) / SHIELD_RAISE_DURATION_MS)
  return TARGET_SHIELD_HEIGHT * cubicEaseOut(progress)
}

function getIconUrl(direction: PersonPose['direction']) {
  return direction === 'left' ? './icons/roam-left.svg' : './icons/roam-right.svg'
}

function getStateVisual(state?: PersonPose['state']) {
  if (state === 'alert') {
    return {
      color: Color.fromCssColorString('#ef4444'),
      label: Color.fromCssColorString('#fecaca')
    }
  }
  if (state === 'warn') {
    return {
      color: Color.fromCssColorString('#facc15'),
      label: Color.fromCssColorString('#fef08a')
    }
  }
  return {
    color: Color.fromCssColorString('#22c55e'),
    label: Color.fromCssColorString('#bbf7d0')
  }
}

async function replaceGeoJsonDataSource(
  prev: GeoJsonDataSource | null,
  geojson: GeoJSON.GeoJSON,
  style: (ds: GeoJsonDataSource) => void
) {
  if (!viewer) return null
  if (prev) viewer.dataSources.remove(prev, true)
  const ds = await GeoJsonDataSource.load(geojson as any, { clampToGround: true })
  style(ds)
  viewer.dataSources.add(ds)
  return ds
}

function styleFenceDs(ds: GeoJsonDataSource) {
  for (const entity of ds.entities.values as any[]) {
    if (entity.polygon) {
      entity.polygon.material = new ColorMaterialProperty(Color.fromCssColorString('#22d3ee').withAlpha(0.08))
      entity.polygon.outline = false
    }
    if (entity.polyline) {
      entity.polyline.width = 3
      entity.polyline.material = new PolylineGlowMaterialProperty({
        glowPower: 0.22,
        color: Color.fromCssColorString('#67e8f9')
      })
      entity.polyline.clampToGround = true
    }
  }
}

function styleBufferDs(ds: GeoJsonDataSource) {
  for (const entity of ds.entities.values as any[]) {
    if (entity.polygon) {
      entity.polygon.material = new ColorMaterialProperty(Color.fromCssColorString('#fb923c').withAlpha(0.12))
      entity.polygon.outline = false
    }
  }
}

function styleAllowedDs(ds: GeoJsonDataSource) {
  for (const entity of ds.entities.values as any[]) {
    if (entity.polygon) {
      entity.polygon.material = new ColorMaterialProperty(Color.fromCssColorString('#22d3ee').withAlpha(0.04))
      entity.polygon.outline = false
    }
  }
}

function styleTrackDs(ds: GeoJsonDataSource) {
  for (const entity of ds.entities.values as any[]) {
    if (entity.polyline) {
      entity.polyline.width = 2.5
      entity.polyline.material = new PolylineGlowMaterialProperty({
        glowPower: 0.12,
        color: Color.fromCssColorString('#a78bfa')
      })
      entity.polyline.clampToGround = true
    }
  }
}

async function syncFenceLayers() {
  if (!viewer) return
  fenceDs = await replaceGeoJsonDataSource(fenceDs, fenceFc.value, styleFenceDs)
  bufferDs = await replaceGeoJsonDataSource(
    bufferDs,
    props.bufferFeature ? { type: 'FeatureCollection', features: [props.bufferFeature] } : emptyFc,
    styleBufferDs
  )
  allowedDs = await replaceGeoJsonDataSource(
    allowedDs,
    props.allowedFeature ? { type: 'FeatureCollection', features: [props.allowedFeature] } : emptyFc,
    styleAllowedDs
  )
  buildFenceVisuals()
}

async function syncTrackLayers() {
  if (!viewer) return
  trackDs = await replaceGeoJsonDataSource(trackDs, tracksFc.value, styleTrackDs)
}

// 护盾层和边界流光单独放在 CustomDataSource，便于每次围栏变化后整体重建动画实体。
function buildFenceVisuals() {
  if (!visualDs) return
  visualDs.entities.removeAll()
  shieldRaisedAt = performance.now()

  const fenceFeature = getMainFenceFeature()
  const rings = extractFenceRings(fenceFeature)
  for (const ring of rings) {
    const degrees = ring.flat()
    const positions = Cartesian3.fromDegreesArray(degrees)
    const count = ring.length

    visualDs.entities.add({
      wall: {
        positions,
        minimumHeights: Array(count).fill(0),
        maximumHeights: new CallbackProperty(() => Array(count).fill(getShieldHeight()), false),
        material: Color.fromCssColorString('#22d3ee').withAlpha(0.22),
        outline: false
      }
    })

    visualDs.entities.add({
      polyline: {
        positions,
        clampToGround: true,
        width: 4,
        material: new PolylineGlowMaterialProperty({
          glowPower: 0.24,
          color: Color.fromCssColorString('#67e8f9').withAlpha(0.95)
        })
      }
    })

    visualDs.entities.add({
      polyline: {
        positions,
        clampToGround: true,
        width: 10,
        material: new PolylineGlowMaterialProperty({
          glowPower: 0.08,
          color: Color.fromCssColorString('#22d3ee').withAlpha(0.28)
        })
      }
    })
  }
}

// 最近边界段高亮由规则引擎返回，地图层只负责把线段实体替换成最新告警位置。
function syncHighlight() {
  if (!highlightDs) return
  highlightDs.entities.removeAll()
  const coords = props.highlightSegment?.geometry?.coordinates ?? []
  if (!coords.length) return

  highlightDs.entities.add({
    polyline: {
      positions: Cartesian3.fromDegreesArray(coords.flat()),
      clampToGround: true,
      width: 10,
      material: new PolylineGlowMaterialProperty({
        glowPower: 0.2,
        color: Color.fromCssColorString('#facc15').withAlpha(0.96)
      })
    }
  })
}

function syncAlarms() {
  if (!alarmDs) return
  alarmDs.entities.removeAll()
  for (const alarm of props.alarms) {
    alarmDs.entities.add({
      position: Cartesian3.fromDegrees(alarm.lon, alarm.lat, 0),
      point: {
        pixelSize: alarm.type === 'TIME' ? 10 : 12,
        color: alarm.type === 'TIME' ? Color.fromCssColorString('#f59e0b') : Color.fromCssColorString('#ef4444'),
        outlineColor: Color.fromCssColorString('#111827'),
        outlineWidth: 2,
        heightReference: HeightReference.CLAMP_TO_GROUND
      },
      label: {
        text: `${alarm.personName} ${alarm.type}`,
        font: '11px sans-serif',
        fillColor: Color.WHITE,
        showBackground: true,
        backgroundColor: Color.fromCssColorString('#020617').withAlpha(0.72),
        pixelOffset: new Cartesian2(0, -24),
        disableDepthTestDistance: Number.POSITIVE_INFINITY
      }
    })
  }
}

// 人员实体按 personId 复用，播放过程中只更新位置和样式，避免每一帧全量销毁重建。
function syncPeople() {
  if (!peopleDs) return
  const nextIds = new Set(props.persons.map((p) => p.personId))

  for (const [id, entity] of personEntityById.entries()) {
    if (!nextIds.has(id)) {
      peopleDs.entities.remove(entity)
      personEntityById.delete(id)
    }
  }

  for (const person of props.persons) {
    const visual = getStateVisual(person.state)
    const position = Cartesian3.fromDegrees(person.lon, person.lat, 0)
    let entity = personEntityById.get(person.personId) as any

    if (!entity) {
      entity = peopleDs.entities.add({
        id: `person:${person.personId}`,
        position,
        billboard: new BillboardGraphics({
          image: getIconUrl(person.direction),
          width: 28,
          height: 28,
          verticalOrigin: VerticalOrigin.BOTTOM,
          heightReference: HeightReference.CLAMP_TO_GROUND,
          disableDepthTestDistance: Number.POSITIVE_INFINITY
        }),
        point: {
          pixelSize: 22,
          color: visual.color.withAlpha(0.18),
          outlineColor: visual.color.withAlpha(0.5),
          outlineWidth: 2,
          heightReference: HeightReference.CLAMP_TO_GROUND,
          disableDepthTestDistance: Number.POSITIVE_INFINITY
        },
        label: {
          text: person.personName,
          font: '12px sans-serif',
          fillColor: visual.label,
          outlineColor: Color.BLACK,
          outlineWidth: 2,
          style: LabelStyle.FILL_AND_OUTLINE,
          showBackground: true,
          backgroundColor: Color.fromCssColorString('#020617').withAlpha(0.72),
                  pixelOffset: new Cartesian2(0, -48),
          verticalOrigin: VerticalOrigin.BOTTOM,
          heightReference: HeightReference.CLAMP_TO_GROUND,
          disableDepthTestDistance: Number.POSITIVE_INFINITY
        }
      })
      personEntityById.set(person.personId, entity)
    }

    entity.position = position
    if (entity.billboard) entity.billboard.image = getIconUrl(person.direction)
    if (entity.point) {
      entity.point.color = visual.color.withAlpha(person.state === 'alert' ? 0.26 : person.state === 'warn' ? 0.2 : 0.16)
      entity.point.outlineColor = visual.color.withAlpha(0.56)
    }
    if (entity.label) {
      entity.label.text = `${person.personName}${typeof person.distanceMeters === 'number' ? `  ${person.distanceMeters.toFixed(1)}m` : ''}`
      entity.label.fillColor = visual.label
    }
  }
}

function getCartesianFromScreen(position: { x: number; y: number }) {
  if (!viewer) return null
  const cartesian = viewer.camera.pickEllipsoid(position as any)
  return defined(cartesian) ? cartesian : null
}

function destroyDrawHandler() {
  if (drawHandler) {
    drawHandler.destroy()
    drawHandler = null
  }
  if (viewer) viewer.scene.canvas.style.cursor = 'default'
}

function clearDrawPreview() {
  drawDs?.entities.removeAll()
}

function cartesianArrayToGeoJson(positions: Cartesian3[]) {
  const coordinates = positions.map((position) => {
    const cartographic = Cartographic.fromCartesian(position)
    return [CesiumMath.toDegrees(cartographic.longitude), CesiumMath.toDegrees(cartographic.latitude)]
  })
  const closed = ensureClosedRing(coordinates as number[][])
  return {
    type: 'FeatureCollection',
    features: [
      {
        type: 'Feature',
        properties: { name: 'drawn fence' },
        geometry: {
          type: 'Polygon',
          coordinates: [closed]
        }
      }
    ]
  } as GeojsonFc
}

// Cesium 没有现成的 Polygon Draw 控件，这里用左键加点、鼠标移动预览、右键收口生成围栏。
function startDrawPolygon() {
  if (!viewer || !drawDs) return
  destroyDrawHandler()
  clearDrawPreview()

  viewer.scene.canvas.style.cursor = 'crosshair'
  const activePositions: Cartesian3[] = []

  const pointStyle = {
    pixelSize: 8,
    color: Color.fromCssColorString('#22d3ee'),
    outlineColor: Color.WHITE,
    outlineWidth: 1,
    disableDepthTestDistance: Number.POSITIVE_INFINITY
  }

  drawDs.entities.add({
    id: 'draw-polyline',
    polyline: {
      positions: new CallbackProperty(() => activePositions.slice(), false),
      width: 2,
      clampToGround: true,
      material: Color.fromCssColorString('#22d3ee')
    }
  })

  drawDs.entities.add({
    id: 'draw-polygon',
    polygon: {
      hierarchy: new CallbackProperty(() => {
        if (activePositions.length < 3) return undefined
        return new PolygonHierarchy(activePositions.slice())
      }, false),
      material: Color.fromCssColorString('#22d3ee').withAlpha(0.18),
      outline: false
    }
  })

  drawHandler = new ScreenSpaceEventHandler(viewer.scene.canvas)

  drawHandler.setInputAction((movement: any) => {
    const cartesian = getCartesianFromScreen(movement.position)
    if (!cartesian) return

    if (activePositions.length === 0) {
      activePositions.push(cartesian.clone(), cartesian.clone())
    } else {
      activePositions.splice(activePositions.length - 1, 1, cartesian.clone())
      activePositions.push(cartesian.clone())
    }

    drawDs.entities.add({
      position: cartesian.clone(),
      point: pointStyle
    })
  }, ScreenSpaceEventType.LEFT_CLICK)

  drawHandler.setInputAction((movement: any) => {
    if (!activePositions.length) return
    const cartesian = getCartesianFromScreen(movement.endPosition)
    if (!cartesian) return
    activePositions[activePositions.length - 1] = cartesian.clone()
  }, ScreenSpaceEventType.MOUSE_MOVE)

  drawHandler.setInputAction(() => {
    if (activePositions.length < 4) {
      stopDrawing()
      return
    }

    const finalPositions = activePositions.slice(0, -1)
    stopDrawing()
    emit('fenceChanged', cartesianArrayToGeoJson(finalPositions))
  }, ScreenSpaceEventType.RIGHT_CLICK)
}

function stopDrawing() {
  destroyDrawHandler()
  clearDrawPreview()
}

function clearFence() {
  stopDrawing()
  emit('fenceChanged', emptyFc)
}

function setFenceToDraw(_fc: GeojsonFc) {
  void syncFenceLayers()
}

function fitToFence() {
  if (!viewer) return
  const features = fenceFc.value.features ?? []
  if (!features.length) return

  try {
    const bbox = turf.bbox(fenceFc.value as any)
    viewer.camera.flyTo({
      destination: Rectangle.fromDegrees(bbox[0], bbox[1], bbox[2], bbox[3]),
      duration: 0.9
    })
  } catch {}
}

defineExpose({
  startDrawPolygon,
  stopDrawing,
  clearFence,
  setFenceToDraw,
  fitToFence
})

onMounted(async () => {
  if (!rootEl.value) return

  // 采用国内可访问的高德卫星底图，再叠加 Cesium 的 3D 相机和实体体系实现电子围栏效果。
  const imageryProvider = new UrlTemplateImageryProvider({
    url: 'https://webst{s}.is.autonavi.com/appmaptile?style=6&x={x}&y={y}&z={z}',
    subdomains: ['01', '02', '03', '04']
  })
  const baseLayer = new ImageryLayer(imageryProvider)

  viewer = new Viewer(rootEl.value, {
    animation: false,
    timeline: false,
    baseLayerPicker: false,
    geocoder: false,
    homeButton: false,
    infoBox: false,
    sceneModePicker: false,
    selectionIndicator: false,
    navigationHelpButton: false,
    fullscreenButton: false,
    baseLayer,
    shouldAnimate: true
  })

  viewer.scene.globe.depthTestAgainstTerrain = false
  viewer.scene.skyAtmosphere.show = true
  viewer.scene.sun.show = false
  viewer.scene.moon.show = false

  peopleDs = new CustomDataSource('people')
  alarmDs = new CustomDataSource('alarms')
  visualDs = new CustomDataSource('visuals')
  highlightDs = new CustomDataSource('highlight')
  drawDs = new CustomDataSource('draw')

  viewer.dataSources.add(visualDs)
  viewer.dataSources.add(highlightDs)
  viewer.dataSources.add(peopleDs)
  viewer.dataSources.add(alarmDs)
  viewer.dataSources.add(drawDs)

  await syncFenceLayers()
  await syncTrackLayers()
  syncPeople()
  syncAlarms()
  syncHighlight()
  fitToFence()
})

onBeforeUnmount(() => {
  destroyDrawHandler()
  clearDrawPreview()
  personEntityById.clear()
  viewer?.destroy()
  viewer = null
})

watch(
  () => [props.fenceGeoJson, props.bufferFeature, props.allowedFeature],
  () => {
    void syncFenceLayers()
  },
  { deep: true }
)

watch(
  () => props.tracksGeoJson,
  () => {
    void syncTrackLayers()
  },
  { deep: true }
)

watch(
  () => props.persons,
  () => {
    syncPeople()
  },
  { deep: true }
)

watch(
  () => props.alarms,
  () => {
    syncAlarms()
  },
  { deep: true }
)

watch(
  () => props.highlightSegment,
  () => {
    syncHighlight()
  },
  { deep: true }
)
</script>

<template>
  <div ref="rootEl" class="ef-cesium-container"></div>
</template>

<style scoped>
.ef-cesium-container {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background:
    radial-gradient(circle at 50% 0%, rgba(34, 211, 238, 0.14), transparent 30%),
    linear-gradient(180deg, rgba(2, 6, 23, 0.1), rgba(2, 6, 23, 0.46));
}

.ef-cesium-container :deep(.cesium-widget),
.ef-cesium-container :deep(.cesium-widget canvas) {
  width: 100%;
  height: 100%;
}

.ef-cesium-container :deep(.cesium-viewer-toolbar) {
  top: 12px;
  left: 12px;
  right: auto;
}

.ef-cesium-container :deep(.cesium-viewer-bottom) {
  display: none;
}
</style>
