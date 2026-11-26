import * as turf from '@turf/turf'

function clamp01(v) {
  return Math.max(0, Math.min(1, v))
}

function collectLineFeatures(input) {
  if (!input) return []
  if (input.type === 'FeatureCollection') {
    return input.features.flatMap((feature) => collectLineFeatures(feature))
  }
  if (input.type === 'Feature' && input.geometry) {
    return collectLineFeatures(input.geometry)
  }
  if (input.type === 'LineString') return [turf.feature(input)]
  if (input.type === 'MultiLineString') {
    return input.coordinates.map((coords) => turf.lineString(coords))
  }
  return []
}

function parseAccessTimeToMinutes(hhmm) {
  const [hhStr, mmStr] = String(hhmm ?? '').split(':')
  const hh = Number(hhStr)
  const mm = Number(mmStr)
  if (!Number.isFinite(hh) || !Number.isFinite(mm)) return null
  if (hh < 0 || hh > 23 || mm < 0 || mm > 59) return null
  return hh * 60 + mm
}

function isWithinAccessWindow(nowMs, accessTime) {
  const start = parseAccessTimeToMinutes(accessTime?.start)
  const end = parseAccessTimeToMinutes(accessTime?.end)
  if (start == null || end == null) return true

  const d = new Date(nowMs)
  const nowMin = d.getHours() * 60 + d.getMinutes()
  if (start <= end) return nowMin >= start && nowMin <= end
  return nowMin >= start || nowMin <= end
}

function featureCollectionFromFeature(f) {
  return { type: 'FeatureCollection', features: f ? [f] : [] }
}

function mergeFenceFeatures(fc) {
  const features = fc?.features ?? []
  let merged = null
  for (const f of features) {
    if (!merged) {
      merged = f
      continue
    }
    try {
      merged = turf.union(merged, f)
    } catch {
      merged = turf.featureCollection([merged, f])
    }
  }

  if (!merged) return null
  if (merged.type === 'FeatureCollection') {
    const f0 = merged.features?.[0]
    return f0 ?? null
  }
  return merged
}

function getFenceFeatureFromGeoJson(geojson) {
  if (!geojson) return null

  if (geojson.type === 'Feature') return geojson
  if (geojson.type === 'FeatureCollection') return mergeFenceFeatures(geojson)
  if (geojson.type === 'Polygon' || geojson.type === 'MultiPolygon') {
    return turf.feature(geojson)
  }
  return null
}

function toAllowedArea(fenceFeature, bufferMeters, offsetMeters) {
  if (!fenceFeature) return null
  const buffer = turf.buffer(fenceFeature, Math.max(0, bufferMeters ?? 0), { units: 'meters' })
  if (!offsetMeters) return buffer
  return turf.buffer(buffer, Math.max(0, offsetMeters), { units: 'meters' })
}

function distanceToFenceMeters(pointLonLat, fenceFeature) {
  if (!fenceFeature) return null
  const p = turf.point(pointLonLat)
  const lines = collectLineFeatures(turf.polygonToLine(fenceFeature))
  if (!lines.length) return null

  let best = Number.POSITIVE_INFINITY
  for (const line of lines) {
    const dist = turf.pointToLineDistance(p, line, { units: 'meters' })
    if (dist < best) best = dist
  }
  return Number.isFinite(best) ? best : null
}

function getNearestFenceSegment(fenceFeature, pointLonLat, segmentLengthMeters) {
  if (!fenceFeature) return null
  const p = turf.point(pointLonLat)
  const lineFeatures = collectLineFeatures(turf.polygonToLine(fenceFeature))
  if (!lineFeatures.length) return null

  let bestLine = null
  let bestSnap = null
  let bestDist = Number.POSITIVE_INFINITY

  for (const line of lineFeatures) {
    const snapped = turf.nearestPointOnLine(line, p, { units: 'meters' })
    const dist = Number(snapped?.properties?.dist ?? Number.POSITIVE_INFINITY)
    if (dist < bestDist) {
      bestDist = dist
      bestLine = line
      bestSnap = snapped
    }
  }

  if (!bestLine || !bestSnap) return null

  const location = Number(bestSnap.properties?.location ?? 0)
  const total = turf.length(bestLine, { units: 'meters' })
  const half = Math.max(10, Number(segmentLengthMeters ?? 60)) / 2
  const start = clamp01((location - half) / Math.max(1, total)) * total
  const end = clamp01((location + half) / Math.max(1, total)) * total

  return turf.lineSliceAlong(bestLine, start, end, { units: 'meters' })
}

function resolvePersonState({ inFence, inAllowed, distanceMeters, nearBoundaryMeters, violations }) {
  if (violations.length || !inFence || !inAllowed) return 'alert'
  if (typeof distanceMeters === 'number' && distanceMeters <= nearBoundaryMeters) return 'warn'
  return 'safe'
}

class RuleEngine {
  lastStateByPersonId = new Map()
  lastEmitAtByKey = new Map()

  shouldEmit(key, nowMs, dedupeWindowMs) {
    const last = this.lastEmitAtByKey.get(key)
    if (typeof last === 'number' && nowMs - last < dedupeWindowMs) return false
    this.lastEmitAtByKey.set(key, nowMs)
    return true
  }

  evaluate(ctx) {
    const {
      nowMs,
      personId,
      personName,
      lon,
      lat,
      fenceFeature,
      allowedFeature,
      config
    } = ctx

    if (!Number.isFinite(lon) || !Number.isFinite(lat) || !fenceFeature) {
      return {
        personId,
        personName,
        lon,
        lat,
        inFence: false,
        inAllowed: false,
        distanceMeters: null,
        state: 'alert',
        violations: []
      }
    }

    const p = turf.point([lon, lat])
    const inFence = turf.booleanPointInPolygon(p, fenceFeature)
    const inAllowed = allowedFeature ? turf.booleanPointInPolygon(p, allowedFeature) : inFence
    const distanceMeters = distanceToFenceMeters([lon, lat], fenceFeature)
    const violations = []
    const dedupeWindowMs = Math.max(0, config?.dedupeWindowMs ?? 800)
    const last = this.lastStateByPersonId.get(personId) ?? null
    const inTime = isWithinAccessWindow(nowMs, config?.accessTime)

    if (!last) {
      this.lastStateByPersonId.set(personId, { inFence, inAllowed })
      if (config?.alarmEnabled && !inFence) {
        const key = `${personId}-SPACE-FENCE-CURRENT`
        if (this.shouldEmit(key, nowMs, dedupeWindowMs)) {
          violations.push({
            type: 'SPACE',
            motion: ctx.pathMotion || 'OUT',
            reason: '当前点已超出围栏边界',
            personId,
            personName,
            lon,
            lat,
            distanceMeters,
            fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config?.highlightSegmentMeters ?? 60)
          })
        }
      } else if (config?.alarmEnabled && !inAllowed) {
        const key = `${personId}-SPACE-ALLOWED-CURRENT`
        if (this.shouldEmit(key, nowMs, dedupeWindowMs)) {
          violations.push({
            type: 'SPACE',
            motion: ctx.pathMotion || 'OUT',
            reason: `当前点超出允许区域，超出围栏缓冲区 ${config.bufferMeters}m 与偏移阈值 ${config.offsetMeters}m`,
            personId,
            personName,
            lon,
            lat,
            distanceMeters,
            fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config?.highlightSegmentMeters ?? 60)
          })
        }
      }

      return {
        personId,
        personName,
        lon,
        lat,
        inFence,
        inAllowed,
        distanceMeters,
        state: resolvePersonState({
          inFence,
          inAllowed,
          distanceMeters,
          nearBoundaryMeters: config?.nearBoundaryMeters ?? 18,
          violations
        }),
        violations
      }
    }

    const fenceEvent = last.inFence === inFence ? null : inFence ? 'IN' : 'OUT'
    const allowedEvent = last.inAllowed === inAllowed ? null : inAllowed ? 'IN' : 'OUT'

    if (config?.alarmEnabled && fenceEvent === 'IN' && !inTime) {
      const key = `${personId}-TIME-IN`
      if (this.shouldEmit(key, nowMs, dedupeWindowMs)) {
        violations.push({
          type: 'TIME',
          motion: 'IN',
          reason: '非准入时间进入围栏（进）',
          personId,
          personName,
          lon,
          lat
        })
      }
    }

    if (config?.alarmEnabled && fenceEvent === 'OUT') {
      const key = `${personId}-SPACE-FENCE-OUT`
      if (this.shouldEmit(key, nowMs, dedupeWindowMs)) {
        violations.push({
          type: 'SPACE',
          motion: 'OUT',
          reason: '离开围栏边界（出）',
          personId,
          personName,
          lon,
          lat,
          distanceMeters,
          fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config?.highlightSegmentMeters ?? 60)
        })
      }
    }

    if (config?.alarmEnabled && allowedEvent === 'OUT' && fenceEvent !== 'OUT') {
      const key = `${personId}-SPACE-ALLOWED-OUT`
      if (this.shouldEmit(key, nowMs, dedupeWindowMs)) {
        violations.push({
          type: 'SPACE',
          motion: 'OUT',
          reason: `离开允许区域，超出围栏缓冲区 ${config.bufferMeters}m 与偏移阈值 ${config.offsetMeters}m（出）`,
          personId,
          personName,
          lon,
          lat,
          distanceMeters,
          fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config?.highlightSegmentMeters ?? 60)
        })
      }
    }

    if (config?.alarmEnabled && fenceEvent === 'OUT' && !inTime) {
      const key = `${personId}-TIME-OUT`
      if (this.shouldEmit(key, nowMs, dedupeWindowMs)) {
        violations.push({
          type: 'TIME',
          motion: 'OUT',
          reason: '非准入时间离开围栏（出）',
          personId,
          personName,
          lon,
          lat
        })
      }
    }

    this.lastStateByPersonId.set(personId, { inFence, inAllowed })

    return {
      personId,
      personName,
      lon,
      lat,
      inFence,
      inAllowed,
      distanceMeters,
      state: resolvePersonState({
        inFence,
        inAllowed,
        distanceMeters,
        nearBoundaryMeters: config?.nearBoundaryMeters ?? 18,
        violations
      }),
      violations
    }
  }
}

export function createEngineService() {
  const engine = new RuleEngine()

  let fenceFeature = null
  let allowedFeature = null
  let bufferFeature = null
  let config = {
    alarmEnabled: true,
    accessTime: { start: '09:00', end: '18:00' },
    bufferMeters: 18,
    offsetMeters: 6,
    dedupeWindowMs: 800,
    highlightSegmentMeters: 60,
    nearBoundaryMeters: 18,
    shieldHeightMeters: 66,
    shieldRaiseDurationMs: 2200
  }

  return {
    async setFence(payload) {
      const nextConfig = payload?.config ?? {}
      config = { ...config, ...nextConfig }

      fenceFeature = getFenceFeatureFromGeoJson(payload?.geojson)
      if (!fenceFeature) {
        allowedFeature = null
        bufferFeature = null
        return { ok: true, fenceFeature: null, allowedFeature: null, bufferFeature: null }
      }

      bufferFeature = turf.buffer(fenceFeature, Math.max(0, config.bufferMeters ?? 0), { units: 'meters' })
      allowedFeature = toAllowedArea(fenceFeature, config.bufferMeters ?? 0, config.offsetMeters ?? 0)

      return {
        ok: true,
        fenceFeature,
        bufferFeature,
        allowedFeature
      }
    },

    async evaluateBatch(payload) {
      const nowMs = Number(payload?.nowMs)
      const persons = Array.isArray(payload?.persons) ? payload.persons : []
      if (!Number.isFinite(nowMs)) return { ok: false, message: 'nowMs 无效' }
      if (!fenceFeature) return { ok: true, violations: [] }

      const evaluations = []
      const violations = []
      for (const p of persons) {
        const evaluation = engine.evaluate({
            nowMs,
            personId: String(p?.personId ?? ''),
            personName: String(p?.personName ?? ''),
            lon: Number(p?.lon),
            lat: Number(p?.lat),
            fenceFeature,
            allowedFeature,
            config
          })
        evaluations.push(evaluation)
        violations.push(...evaluation.violations)
      }

      return { ok: true, violations, evaluations }
    },

    async getFenceSnapshot() {
      return {
        ok: true,
        fence: featureCollectionFromFeature(fenceFeature),
        allowed: featureCollectionFromFeature(allowedFeature),
        buffer: featureCollectionFromFeature(bufferFeature),
        config
      }
    }
  }
}
