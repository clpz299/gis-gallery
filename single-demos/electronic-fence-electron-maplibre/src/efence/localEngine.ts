import * as turf from '@turf/turf'
import type {
  EngineEvaluateBatchResponse,
  EngineSetFenceResponse,
  FenceConfig,
  PersonEvaluation,
  PersonState,
  Violation
} from '@/efence/types'

// 把 HH:mm 配置转成“当天第几分钟”，方便后续做准入时间窗比较。
function parseAccessTimeToMinutes(hhmm: string) {
  const [hhStr, mmStr] = String(hhmm ?? '').split(':')
  const hh = Number(hhStr)
  const mm = Number(mmStr)
  if (!Number.isFinite(hh) || !Number.isFinite(mm)) return null
  if (hh < 0 || hh > 23 || mm < 0 || mm > 59) return null
  return hh * 60 + mm
}

// 支持普通时间窗和跨午夜时间窗，比如 22:00 - 06:00。
function isWithinAccessWindow(nowMs: number, accessTime: FenceConfig['accessTime']) {
  const start = parseAccessTimeToMinutes(accessTime?.start)
  const end = parseAccessTimeToMinutes(accessTime?.end)
  if (start == null || end == null) return true

  const d = new Date(nowMs)
  const nowMin = d.getHours() * 60 + d.getMinutes()
  if (start <= end) return nowMin >= start && nowMin <= end
  return nowMin >= start || nowMin <= end
}

function clamp01(v: number) {
  return Math.max(0, Math.min(1, v))
}

// polygonToLine 可能返回 Feature / FeatureCollection / MultiLineString，这里统一摊平成线要素数组。
function collectLineFeatures(input: any): any[] {
  if (!input) return []
  if (input.type === 'FeatureCollection') {
    return input.features.flatMap((feature: any) => collectLineFeatures(feature))
  }
  if (input.type === 'Feature' && input.geometry) {
    return collectLineFeatures(input.geometry)
  }
  if (input.type === 'LineString') return [turf.feature(input)]
  if (input.type === 'MultiLineString') {
    return input.coordinates.map((coords: any) => turf.lineString(coords))
  }
  return []
}

// 导入围栏可能包含多个面，尽量合并成一个统一围栏，后续规则判定只面对单个主围栏。
function mergeFenceFeatures(fc: GeoJSON.FeatureCollection) {
  const features = fc?.features ?? []
  let merged: any = null
  for (const f of features) {
    if (!merged) {
      merged = f
      continue
    }
    try {
      merged = turf.union(merged as any, f as any)
    } catch {
      merged = turf.featureCollection([merged, f])
    }
  }

  if (!merged) return null
  if (merged.type === 'FeatureCollection') {
    return (merged.features?.[0] as any) ?? null
  }
  return merged as any
}

// 接收页面传来的 Polygon / MultiPolygon / FeatureCollection，统一归一成可判定的围栏 Feature。
function getFenceFeatureFromGeoJson(geojson: any) {
  if (!geojson) return null
  if (geojson.type === 'Feature') return geojson
  if (geojson.type === 'FeatureCollection') return mergeFenceFeatures(geojson)
  if (geojson.type === 'Polygon' || geojson.type === 'MultiPolygon') {
    return turf.feature(geojson)
  }
  return null
}

// allowed area = fence + buffer + offset，用于表达“围栏外但仍在容差范围内”的业务语义。
function toAllowedArea(fenceFeature: any, bufferMeters: number, offsetMeters: number) {
  const buffer = turf.buffer(fenceFeature, Math.max(0, bufferMeters ?? 0), { units: 'meters' })
  if (!offsetMeters) return buffer
  return turf.buffer(buffer, Math.max(0, offsetMeters), { units: 'meters' })
}

// 点到围栏边界的最短距离既用于告警文案，也用于 warn / safe 视觉状态分级。
function distanceToFenceMeters(pointLonLat: [number, number], fenceFeature: any) {
  const p = turf.point(pointLonLat)
  const lineFeatures = collectLineFeatures(turf.polygonToLine(fenceFeature))
  if (!lineFeatures.length) return null

  let best = Number.POSITIVE_INFINITY
  for (const line of lineFeatures) {
    const dist = turf.pointToLineDistance(p as any, line as any, { units: 'meters' })
    if (dist < best) best = dist
  }
  return Number.isFinite(best) ? best : null
}

// 截取“离当前人最近的一小段围栏边界”，用于地图端做黄色危险边界脉冲高亮。
function getNearestFenceSegment(fenceFeature: any, pointLonLat: [number, number], segmentLengthMeters: number) {
  const p = turf.point(pointLonLat)
  const lineFeatures = collectLineFeatures(turf.polygonToLine(fenceFeature))
  if (!lineFeatures.length) return null

  let bestLine: GeoJSON.Feature<GeoJSON.LineString> | null = null
  let bestSnap: any = null
  let bestDist = Number.POSITIVE_INFINITY

  for (const line of lineFeatures) {
    const snapped = turf.nearestPointOnLine(line as any, p as any, { units: 'meters' })
    const dist = Number((snapped as any)?.properties?.dist ?? Number.POSITIVE_INFINITY)
    if (dist < bestDist) {
      bestDist = dist
      bestLine = line
      bestSnap = snapped
    }
  }

  if (!bestLine || !bestSnap) return null

  const location = Number(bestSnap.properties?.location ?? 0)
  const total = turf.length(bestLine as any, { units: 'meters' })
  const half = Math.max(10, Number(segmentLengthMeters ?? 60)) / 2
  const start = clamp01((location - half) / Math.max(1, total)) * total
  const end = clamp01((location + half) / Math.max(1, total)) * total

  return turf.lineSliceAlong(bestLine as any, start, end, { units: 'meters' }) as any
}

function resolvePersonState(params: {
  inFence: boolean
  inAllowed: boolean
  distanceMeters: number | null
  nearBoundaryMeters: number
  violations: Violation[]
}): PersonState {
  const { inFence, inAllowed, distanceMeters, nearBoundaryMeters, violations } = params
  if (violations.length || !inFence || !inAllowed) return 'alert'
  if (typeof distanceMeters === 'number' && distanceMeters <= nearBoundaryMeters) return 'warn'
  return 'safe'
}

class RuleEngine {
  private lastStateByPersonId = new Map<string, { inFence: boolean; inAllowed: boolean }>()
  private lastEmitAtByKey = new Map<string, number>()

  // Cesium / 动画回放会高频触发评估，这里用人 + 规则键做短时间窗口去重，避免告警风暴。
  private shouldEmit(key: string, nowMs: number, dedupeWindowMs: number) {
    const last = this.lastEmitAtByKey.get(key)
    if (typeof last === 'number' && nowMs - last < dedupeWindowMs) return false
    this.lastEmitAtByKey.set(key, nowMs)
    return true
  }

  evaluate(ctx: {
    nowMs: number
    personId: string
    personName: string
    lon: number
    lat: number
    fenceFeature: any
    allowedFeature: any
    config: FenceConfig
    pathMotion?: 'IN' | 'OUT' | ''
  }): PersonEvaluation {
    const { nowMs, personId, personName, lon, lat, fenceFeature, allowedFeature, config } = ctx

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
    // inFence 表示真实围栏内外，inAllowed 表示容差范围内外，二者都要保留给 UI 和规则使用。
    const inFence = turf.booleanPointInPolygon(p, fenceFeature)
    const inAllowed = allowedFeature ? turf.booleanPointInPolygon(p, allowedFeature) : inFence
    const distanceMeters = distanceToFenceMeters([lon, lat], fenceFeature)
    const violations: Violation[] = []
    const dedupeWindowMs = Math.max(0, config.dedupeWindowMs ?? 800)
    const last = this.lastStateByPersonId.get(personId) ?? null
    const inTime = isWithinAccessWindow(nowMs, config.accessTime)

    // 首次出现也要立刻给出当前态判断，否则回放从围栏外开始时会漏掉第一条越界告警。
    if (!last) {
      this.lastStateByPersonId.set(personId, { inFence, inAllowed })

      if (config.alarmEnabled && !inFence) {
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
            fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config.highlightSegmentMeters ?? 60)
          })
        }
      } else if (config.alarmEnabled && !inAllowed) {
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
            fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config.highlightSegmentMeters ?? 60)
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
          nearBoundaryMeters: config.nearBoundaryMeters,
          violations
        }),
        violations
      }
    }

    // 规则引擎核心：用上一帧和当前帧的围栏内外状态差异，派生 IN / OUT 事件。
    const fenceEvent = last.inFence === inFence ? null : inFence ? 'IN' : 'OUT'
    const allowedEvent = last.inAllowed === inAllowed ? null : inAllowed ? 'IN' : 'OUT'

    if (config.alarmEnabled && fenceEvent === 'IN' && !inTime) {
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

    if (config.alarmEnabled && fenceEvent === 'OUT') {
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
          fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config.highlightSegmentMeters ?? 60)
        })
      }
    }

    if (config.alarmEnabled && allowedEvent === 'OUT' && fenceEvent !== 'OUT') {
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
          fenceSegment: getNearestFenceSegment(fenceFeature, [lon, lat], config.highlightSegmentMeters ?? 60)
        })
      }
    }

    if (config.alarmEnabled && fenceEvent === 'OUT' && !inTime) {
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
        nearBoundaryMeters: config.nearBoundaryMeters,
        violations
      }),
      violations
    }
  }
}

export class LocalEngineService {
  private engine = new RuleEngine()
  private fenceFeature: any = null
  private allowedFeature: any = null
  private bufferFeature: any = null
  private config: FenceConfig | null = null

  setFence(payload: { geojson: unknown; config: FenceConfig }): EngineSetFenceResponse {
    this.config = payload.config
    this.fenceFeature = getFenceFeatureFromGeoJson(payload.geojson as any)
    if (!this.fenceFeature) {
      this.allowedFeature = null
      this.bufferFeature = null
      return { ok: true, fenceFeature: null, allowedFeature: null, bufferFeature: null }
    }

    // buffer 用于展示安全缓冲带，allowed 用于真正的容差判定，二者语义保持和原方案一致。
    this.bufferFeature = turf.buffer(this.fenceFeature, Math.max(0, this.config.bufferMeters ?? 0), { units: 'meters' }) as any
    this.allowedFeature = toAllowedArea(this.fenceFeature, this.config.bufferMeters ?? 0, this.config.offsetMeters ?? 0) as any

    return { ok: true, fenceFeature: this.fenceFeature, allowedFeature: this.allowedFeature, bufferFeature: this.bufferFeature }
  }

  evaluateBatch(payload: {
    nowMs: number
    persons: { personId: string; personName: string; lon: number; lat: number }[]
  }): EngineEvaluateBatchResponse {
    if (!this.config) return { ok: true, violations: [] }
    if (!this.fenceFeature) return { ok: true, violations: [] }

    const evaluations: PersonEvaluation[] = []
    const violations: Violation[] = []
    // 批量评估返回“人员当前状态 + 本帧新增告警”，供页面同时刷新点位和告警中心。
    for (const p of payload.persons) {
      const evaluation = this.engine.evaluate({
          nowMs: payload.nowMs,
          personId: p.personId,
          personName: p.personName,
          lon: p.lon,
          lat: p.lat,
          fenceFeature: this.fenceFeature,
          allowedFeature: this.allowedFeature,
          config: this.config
        })
      evaluations.push(evaluation)
      violations.push(...evaluation.violations)
    }

    return { ok: true, violations, evaluations }
  }
}
