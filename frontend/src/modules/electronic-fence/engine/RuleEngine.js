import { distanceToFenceMeters, isPointInPolygon } from '../utils/geo.js'

function parseHHMM(v) {
  if (!v || typeof v !== 'string') return null
  const [hh, mm] = v.split(':').map((x) => Number(x))
  if (!Number.isFinite(hh) || !Number.isFinite(mm)) return null
  return hh * 60 + mm
}

function isWithinAccessTime(date, startHHMM, endHHMM) {
  const s = parseHHMM(startHHMM)
  const e = parseHHMM(endHHMM)
  if (s == null || e == null) return true
  const minutes = date.getHours() * 60 + date.getMinutes()
  if (s <= e) return minutes >= s && minutes <= e
  return minutes >= s || minutes <= e
}

export function createRuleEngine({ getConfig }) {
  const lastAlarmByKey = new Map()
  const lastStateByPersonId = new Map()

  function reset() {
    lastAlarmByKey.clear()
    lastStateByPersonId.clear()
  }

  function shouldEmit(key, nowMs) {
    const last = lastAlarmByKey.get(key) || 0
    if (nowMs - last < 800) return false
    lastAlarmByKey.set(key, nowMs)
    return true
  }

  function evaluate(ctx) {
    const cfg = getConfig()
    const nowMs = ctx.nowMs
    const nowDate = new Date(nowMs)
    const alarms = []

    const inFence = ctx.fenceFeature ? isPointInPolygon(ctx.lon, ctx.lat, ctx.fenceFeature) : false
    const inAllowed = ctx.allowedFeature ? isPointInPolygon(ctx.lon, ctx.lat, ctx.allowedFeature) : inFence
    const lastState = lastStateByPersonId.get(ctx.personId) || null

    const timeOk = isWithinAccessTime(nowDate, cfg.accessTime.start, cfg.accessTime.end)

    if (!lastState) {
      lastStateByPersonId.set(ctx.personId, { inFence, inAllowed })
      if (cfg.alarmEnabled && !inFence) {
        const key = `${ctx.personId}-FENCE-CURRENT`
        if (shouldEmit(key, nowMs)) {
          const dist = ctx.fenceFeature ? distanceToFenceMeters(ctx.lon, ctx.lat, ctx.fenceFeature) : 0
          alarms.push({
            type: 'SPACE',
            motion: ctx.pathMotion || 'OUT',
            reason: '当前点已超出围栏边界',
            distanceMeters: dist
          })
        }
      } else if (cfg.alarmEnabled && !inAllowed) {
        const key = `${ctx.personId}-ALLOWED-CURRENT`
        if (shouldEmit(key, nowMs)) {
          const dist = ctx.fenceFeature ? distanceToFenceMeters(ctx.lon, ctx.lat, ctx.fenceFeature) : 0
          alarms.push({
            type: 'SPACE',
            motion: ctx.pathMotion || '',
            reason: `当前点超出允许区域，超出围栏缓冲区 ${cfg.bufferMeters}m 与偏移阈值 ${cfg.offsetMeters}m`,
            distanceMeters: dist
          })
        }
      }
      return alarms
    }

    const fenceEvent = !lastState.inFence && inFence ? 'IN' : lastState.inFence && !inFence ? 'OUT' : null
    const allowedEvent =
      !lastState.inAllowed && inAllowed ? 'IN' : lastState.inAllowed && !inAllowed ? 'OUT' : null

    if (cfg.alarmEnabled && fenceEvent === 'IN' && !timeOk) {
      const key = `${ctx.personId}-TIME-IN`
      if (shouldEmit(key, nowMs)) {
        alarms.push({
          type: 'TIME',
          motion: 'IN',
          reason: '非准入时间进入园区（进）'
        })
      }
    }

    if (cfg.alarmEnabled && fenceEvent === 'OUT') {
      const key = `${ctx.personId}-FENCE-OUT`
      if (shouldEmit(key, nowMs)) {
        const dist = ctx.fenceFeature ? distanceToFenceMeters(ctx.lon, ctx.lat, ctx.fenceFeature) : 0
        alarms.push({
          type: 'SPACE',
          motion: 'OUT',
          reason: '离开围栏边界（出）',
          distanceMeters: dist
        })
      }
    }

    if (cfg.alarmEnabled && allowedEvent === 'OUT' && fenceEvent !== 'OUT') {
      const motion = 'OUT'
      const key = `${ctx.personId}-ALLOWED-OUT`
      if (shouldEmit(key, nowMs)) {
        const dist = ctx.fenceFeature ? distanceToFenceMeters(ctx.lon, ctx.lat, ctx.fenceFeature) : 0
        alarms.push({
          type: 'SPACE',
          motion,
          reason: `离开允许区域，超出围栏缓冲区 ${cfg.bufferMeters}m 与偏移阈值 ${cfg.offsetMeters}m（出）`,
          distanceMeters: dist
        })
      }
    }

    lastStateByPersonId.set(ctx.personId, { inFence, inAllowed })
    return alarms
  }

  return {
    evaluate,
    reset
  }
}
