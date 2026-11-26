import * as turf from '@turf/turf'

function ensureClosedRing(coords) {
  if (!Array.isArray(coords) || !coords.length) return []
  const ring = coords
    .map((coord) => (Array.isArray(coord) && coord.length >= 2 ? [Number(coord[0]), Number(coord[1])] : null))
    .filter(Boolean)
  if (!ring.length) return []

  const first = ring[0]
  const last = ring[ring.length - 1]
  if (first[0] !== last[0] || first[1] !== last[1]) ring.push([first[0], first[1]])
  return ring
}

function collectLineFeatures(input) {
  if (!input) return []
  if (input.type === 'FeatureCollection') {
    return input.features.flatMap((feature) => collectLineFeatures(feature))
  }
  if (input.type === 'Feature' && input.geometry) {
    return collectLineFeatures(input.geometry).map((geometry) => turf.feature(geometry))
  }
  if (input.type === 'LineString') return [input]
  if (input.type === 'MultiLineString') {
    return input.coordinates.map((coords) => turf.lineString(coords))
  }
  return []
}

export function mergeFenceFeatures(featureCollection) {
  if (!featureCollection?.features?.length) return null
  const polys = featureCollection.features
    .map((f) => {
      if (!f?.geometry) return null
      if (f.type === 'Feature') return f
      return null
    })
    .filter(Boolean)

  if (!polys.length) return null
  let merged = polys[0]
  for (let i = 1; i < polys.length; i += 1) {
    try {
      const u = turf.union(merged, polys[i])
      if (u) merged = u
    } catch {
      merged = merged
    }
  }
  return merged
}

export function extractFenceRings(feature) {
  if (!feature?.geometry) return []
  const geometry = feature.geometry

  if (geometry.type === 'Polygon') {
    return geometry.coordinates.map((ring) => ensureClosedRing(ring)).filter((ring) => ring.length >= 4)
  }

  if (geometry.type === 'MultiPolygon') {
    return geometry.coordinates
      .flatMap((polygon) => polygon.map((ring) => ensureClosedRing(ring)))
      .filter((ring) => ring.length >= 4)
  }

  return []
}

export function getNearestFenceSegment(lon, lat, fenceFeature, segmentLengthMeters = 80) {
  if (!fenceFeature) return []

  const point = turf.point([lon, lat])
  const lineFeatures = collectLineFeatures(turf.polygonToLine(fenceFeature))
  if (!lineFeatures.length) return []

  let bestLine = null
  let bestSnap = null
  let bestDist = Number.POSITIVE_INFINITY

  for (const line of lineFeatures) {
    const snapped = turf.nearestPointOnLine(line, point, { units: 'meters' })
    const dist = Number(snapped?.properties?.dist ?? Number.POSITIVE_INFINITY)
    if (dist < bestDist) {
      bestDist = dist
      bestLine = line
      bestSnap = snapped
    }
  }

  if (!bestLine || !bestSnap) return []

  const totalLength = turf.length(bestLine, { units: 'meters' })
  const center = Number(bestSnap.properties?.location ?? 0)
  const half = Math.max(10, Number(segmentLengthMeters || 80)) / 2
  const start = Math.max(0, center - half)
  const end = Math.min(totalLength, center + half)
  const segment = turf.lineSliceAlong(bestLine, start, end, { units: 'meters' })
  return segment?.geometry?.coordinates || []
}

export function createBufferArea(fenceFeature, bufferMeters) {
  const meters = Math.max(0, Number(bufferMeters || 0))
  if (meters === 0) return fenceFeature
  return turf.buffer(fenceFeature, meters, { units: 'meters' })
}

export function createAllowedArea(fenceFeature, bufferMeters, offsetMeters) {
  const meters = Math.max(0, Number(bufferMeters || 0)) + Math.max(0, Number(offsetMeters || 0))
  if (meters === 0) return fenceFeature
  return turf.buffer(fenceFeature, meters, { units: 'meters' })
}

export function isPointInPolygon(lon, lat, polygonFeature) {
  const pt = turf.point([lon, lat])
  return turf.booleanPointInPolygon(pt, polygonFeature)
}

export function distanceToFenceMeters(lon, lat, fenceFeature) {
  const pt = turf.point([lon, lat])
  const line = turf.polygonToLine(fenceFeature)
  return turf.pointToLineDistance(pt, line, { units: 'meters' })
}
