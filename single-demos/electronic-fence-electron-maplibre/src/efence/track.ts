import * as turf from '@turf/turf'
import type { PersonPose, PersonTrack, TimedPoint } from '@/efence/types'

export function sampleAlongLine(line: GeoJSON.Feature<GeoJSON.LineString>, stepMeters: number) {
  const lengthMeters = turf.length(line as any, { units: 'meters' })
  const points: [number, number][] = []

  const safeStep = Math.max(1, stepMeters)
  for (let dist = 0; dist <= lengthMeters; dist += safeStep) {
    const p = turf.along(line as any, dist, { units: 'meters' })
    const c = p.geometry.coordinates as [number, number]
    points.push(c)
  }

  const lastCoord = (line.geometry.coordinates[line.geometry.coordinates.length - 1] ?? null) as [number, number] | null
  if (lastCoord && (points.length === 0 || points[points.length - 1][0] !== lastCoord[0] || points[points.length - 1][1] !== lastCoord[1])) {
    points.push(lastCoord)
  }

  return points
}

export function generateTimedTrack(points: [number, number][], startMs: number, dtRangeMs: [number, number]) {
  const [minDt, maxDt] = dtRangeMs
  let t = startMs
  const out: TimedPoint[] = []
  for (const [lon, lat] of points) {
    out.push({ t, lon, lat })
    const dt = minDt + Math.random() * Math.max(0, maxDt - minDt)
    t += dt
  }
  return out
}

export function buildTracksFromGeoJson(geojson: any, startMs: number) {
  const fc = geojson?.type === 'FeatureCollection' ? geojson : null
  const features = fc?.features ?? []

  const tracks: PersonTrack[] = []
  for (const f of features) {
    if (f?.geometry?.type !== 'LineString') continue
    const personId = String(f?.properties?.personId ?? f?.properties?.id ?? f?.properties?.person_name ?? f?.properties?.name ?? `p_${tracks.length + 1}`)
    const personName = String(f?.properties?.personName ?? f?.properties?.person_name ?? f?.properties?.name ?? personId)

    const sampled = sampleAlongLine(f as any, 3)
    const timed = generateTimedTrack(sampled, startMs, [360, 900])
    const endMs = timed.length ? timed[timed.length - 1].t : startMs

    tracks.push({ personId, personName, points: timed, startMs, endMs })
  }

  return tracks
}

export function interpolatePose(track: PersonTrack, nowMs: number, prevPose?: PersonPose | null): PersonPose | null {
  const pts = track.points
  if (!pts.length) return null

  if (nowMs <= pts[0].t) {
    return { personId: track.personId, personName: track.personName, lon: pts[0].lon, lat: pts[0].lat, direction: prevPose?.direction ?? 'right' }
  }
  if (nowMs >= pts[pts.length - 1].t) {
    const p = pts[pts.length - 1]
    return { personId: track.personId, personName: track.personName, lon: p.lon, lat: p.lat, direction: prevPose?.direction ?? 'right' }
  }

  let i = 0
  while (i < pts.length - 2 && pts[i + 1].t < nowMs) i += 1

  const a = pts[i]
  const b = pts[i + 1]
  const span = Math.max(1, b.t - a.t)
  const k = (nowMs - a.t) / span

  const lon = a.lon + (b.lon - a.lon) * k
  const lat = a.lat + (b.lat - a.lat) * k

  const direction = (prevPose?.lon ?? a.lon) <= lon ? 'right' : 'left'

  return { personId: track.personId, personName: track.personName, lon, lat, direction }
}

