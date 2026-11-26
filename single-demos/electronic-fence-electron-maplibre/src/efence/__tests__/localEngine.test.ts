import { describe, expect, it } from 'vitest'
import { LocalEngineService } from '@/efence/localEngine'
import { DEFAULT_FENCE_CONFIG } from '@/efence/defaults'

function buildRectFence() {
  return {
    type: 'FeatureCollection',
    features: [
      {
        type: 'Feature',
        properties: {},
        geometry: {
          type: 'Polygon',
          coordinates: [
            [
              [116.0, 39.9],
              [116.1, 39.9],
              [116.1, 40.0],
              [116.0, 40.0],
              [116.0, 39.9]
            ]
          ]
        }
      }
    ]
  } as any
}

describe('LocalEngineService', () => {
  it('emits OUT when leaving fence', () => {
    const svc = new LocalEngineService()
    svc.setFence({ geojson: buildRectFence(), config: { ...DEFAULT_FENCE_CONFIG, accessTime: { start: '00:00', end: '23:59' } } })

    const t0 = Date.now()
    const r0 = svc.evaluateBatch({
      nowMs: t0,
      persons: [{ personId: 'p1', personName: 'p1', lon: 116.05, lat: 39.95 }]
    })
    expect(r0.ok).toBe(true)
    expect(r0.violations?.length ?? 0).toBe(0)

    const r1 = svc.evaluateBatch({
      nowMs: t0 + 1000,
      persons: [{ personId: 'p1', personName: 'p1', lon: 116.2, lat: 39.95 }]
    })
    expect(r1.ok).toBe(true)
    expect(r1.violations?.some((v) => v.type === 'SPACE' && v.motion === 'OUT')).toBe(true)
  })
})

