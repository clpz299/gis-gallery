import * as turf from '@turf/turf'

function pickFirstString(v) {
  if (typeof v === 'string' && v) return v
  return ''
}

function dedupeNeighborCoords(coords) {
  if (!coords.length) return coords
  const out = [coords[0]]
  for (let i = 1; i < coords.length; i += 1) {
    const a = out[out.length - 1]
    const b = coords[i]
    if (!a || !b) continue
    if (a[0] === b[0] && a[1] === b[1]) continue
    out.push(b)
  }
  return out
}

function sampleAlongLine(coords, stepMeters) {
  const line = turf.lineString(coords)
  const totalKm = turf.length(line, { units: 'kilometers' })
  const stepKm = Math.max(0.001, Number(stepMeters || 4) / 1000)
  const pts = []
  if (!Number.isFinite(totalKm) || totalKm <= 0) return [coords[0], coords[coords.length - 1]].filter(Boolean)
  for (let d = 0; d <= totalKm; d += stepKm) {
    const p = turf.along(line, d, { units: 'kilometers' })
    pts.push(p.geometry.coordinates)
  }
  const end = coords[coords.length - 1]
  if (end && pts.length) {
    const last = pts[pts.length - 1]
    if (last[0] !== end[0] || last[1] !== end[1]) pts.push(end)
  }
  return pts
}

function randInt(min, max) {
  const a = Math.floor(min)
  const b = Math.floor(max)
  if (b <= a) return a
  return a + Math.floor(Math.random() * (b - a + 1))
}

export function generateTimedTrackFromLineStringFeature(feature, options = {}) {
  const personName = pickFirstString(feature?.properties?.person_name) || '人员-1'
  const personId = String(feature?.properties?.person_id || `P_${personName}`)
  const rawCoords = feature?.geometry?.coordinates || []
  const coords = dedupeNeighborCoords(rawCoords)
  if (coords.length < 2) return null

  const sampled = sampleAlongLine(coords, options.stepMeters ?? 4)
  const startTimeMs = Number(options.startTimeMs || Date.now())
  const minDtMs = Math.max(50, Number(options.minDtMs || 500))
  const maxDtMs = Math.max(minDtMs, Number(options.maxDtMs || 2500))

  const points = []
  let t = startTimeMs
  for (const c of sampled) {
    points.push({
      t,
      lon: c[0],
      lat: c[1],
      alt: 0
    })
    t += randInt(minDtMs, maxDtMs)
  }

  return {
    personId,
    personName,
    points
  }
}

export function generateTimedTracksFromTrajectoryGeoJson(trajectoryFc, options = {}) {
  const features = (trajectoryFc?.features || []).filter((f) => f?.geometry?.type === 'LineString')
  const tracks = []
  for (let i = 0; i < features.length; i += 1) {
    const f = features[i]
    const startTimeMs = Number(options.startTimeMs || Date.now()) + i * Number(options.startOffsetPerPersonMs || 30000)
    const t = generateTimedTrackFromLineStringFeature(f, {
      ...options,
      startTimeMs
    })
    if (t) tracks.push(t)
  }
  return tracks
}
