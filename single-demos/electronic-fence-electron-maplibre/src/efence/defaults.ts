import type { FenceConfig } from '@/efence/types'

export const DEFAULT_FENCE_CONFIG: FenceConfig = {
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
