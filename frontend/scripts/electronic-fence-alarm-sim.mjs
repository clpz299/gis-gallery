import fs from 'fs'
import * as turf from '@turf/turf'
import { createRuleEngine } from '../src/modules/electronic-fence/engine/RuleEngine.js'
import { generateTimedTracksFromTrajectoryGeoJson } from '../src/modules/electronic-fence/utils/trackGenerator.js'
import { createAllowedArea } from '../src/modules/electronic-fence/utils/geo.js'

const fencePath = new URL('../../src/main/resources/static/basic-data/xibuanquan.json', import.meta.url)
const trajPath = new URL('../../src/main/resources/static/basic-data/walking_trajectory.json', import.meta.url)

const fence = JSON.parse(fs.readFileSync(fencePath, 'utf8'))
const traj = JSON.parse(fs.readFileSync(trajPath, 'utf8'))

const fenceFeature = fence.features[0]

const cfg = {
  accessTime: { start: '09:00', end: '18:00' },
  trackStepMeters: 4,
  offsetMeters: 50,
  bufferMeters: 0,
  alarmEnabled: true
}

const allowedFeature = createAllowedArea(fenceFeature, cfg.bufferMeters, cfg.offsetMeters)

const engine = createRuleEngine({ getConfig: () => cfg })

const tracks = generateTimedTracksFromTrajectoryGeoJson(traj, {
  startTimeMs: 0,
  stepMeters: cfg.trackStepMeters,
  minDtMs: 1000,
  maxDtMs: 1000,
  startOffsetPerPersonMs: 0
})

function assert(cond, msg) {
  if (!cond) {
    console.error('ASSERT_FAIL:', msg)
    process.exitCode = 1
  }
}

function runProgressiveWalk() {
  engine.reset()
  const fenceOutCount = new Map()

  for (const t of tracks) {
    for (const p of t.points) {
      const alarms = engine.evaluate({
        nowMs: p.t,
        personId: t.personId,
        personName: t.personName,
        lon: p.lon,
        lat: p.lat,
        fenceFeature,
        allowedFeature
      })
      for (const a of alarms) {
        if (a.type === 'SPACE' && a.reason.includes('离开围栏边界')) {
          fenceOutCount.set(t.personId, (fenceOutCount.get(t.personId) || 0) + 1)
        }
      }
    }
  }

  const byName = new Map(tracks.map((t) => [t.personName, fenceOutCount.get(t.personId) || 0]))
  console.log('progressive-walk fence-out counts:', Object.fromEntries(byName))

  assert(byName.get('张三') >= 1, '张三 should have >= 1 fence-out alarm')
  assert(byName.get('里斯') >= 1, '里斯 should have >= 1 fence-out alarm')
  assert(byName.get('王武') === 0, '王武 should have 0 fence-out alarm')
  assert(byName.get('陈留') === 0, '陈留 should have 0 fence-out alarm')
  assert(byName.get('赵钱') === 0, '赵钱 should have 0 fence-out alarm')
}

function runDirectJumpOut() {
  engine.reset()
  const inside = tracks[0].points[0]
  const outside = { t: inside.t + 1000, lon: 104.05625, lat: 30.55286 }
  const a0 = engine.evaluate({
    nowMs: inside.t,
    personId: 'P_TEST',
    personName: 'TEST',
    lon: inside.lon,
    lat: inside.lat,
    fenceFeature,
    allowedFeature
  })
  const a1 = engine.evaluate({
    nowMs: outside.t,
    personId: 'P_TEST',
    personName: 'TEST',
    lon: outside.lon,
    lat: outside.lat,
    fenceFeature,
    allowedFeature
  })
  const ok = [...a0, ...a1].some((a) => a.type === 'SPACE' && a.reason.includes('离开围栏边界'))
  console.log('direct-jump-out alarms:', [...a0, ...a1])
  assert(ok, 'direct jump out should emit fence-out alarm')
}

function runBoundaryBounce() {
  engine.reset()
  const pts = [
    { t: 0, lon: 104.0570, lat: 30.5525 },
    { t: 1000, lon: 104.05625, lat: 30.55286 },
    { t: 2000, lon: 104.0570, lat: 30.5525 },
    { t: 3000, lon: 104.05625, lat: 30.55286 }
  ]
  const alarms = []
  for (const p of pts) {
    alarms.push(
      ...engine.evaluate({
        nowMs: p.t,
        personId: 'P_BOUNCE',
        personName: 'BOUNCE',
        lon: p.lon,
        lat: p.lat,
        fenceFeature,
        allowedFeature
      })
    )
  }
  const outCount = alarms.filter((a) => a.type === 'SPACE' && a.reason.includes('离开围栏边界')).length
  console.log('boundary-bounce alarms:', alarms)
  assert(outCount >= 2, 'boundary bounce should emit fence-out alarm at least twice')
}

runProgressiveWalk()
runDirectJumpOut()
runBoundaryBounce()

if (!process.exitCode) console.log('OK')
