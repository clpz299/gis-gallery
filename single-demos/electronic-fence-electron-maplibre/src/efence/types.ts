export type AccessTime = { start: string; end: string }

export type FenceConfig = {
  alarmEnabled: boolean
  accessTime: AccessTime
  bufferMeters: number
  offsetMeters: number
  dedupeWindowMs: number
  highlightSegmentMeters: number
  nearBoundaryMeters: number
  shieldHeightMeters: number
  shieldRaiseDurationMs: number
}

export type TimedPoint = { t: number; lon: number; lat: number }

export type PersonTrack = {
  personId: string
  personName: string
  points: TimedPoint[]
  startMs: number
  endMs: number
}

export type PersonPose = {
  personId: string
  personName: string
  lon: number
  lat: number
  direction: 'left' | 'right'
  state?: PersonState
  inFence?: boolean
  inAllowed?: boolean
  distanceMeters?: number | null
}

export type PersonState = 'safe' | 'warn' | 'alert'

export type ViolationType = 'TIME' | 'SPACE'
export type MotionType = 'IN' | 'OUT' | null

export type Violation = {
  type: ViolationType
  motion: MotionType
  reason: string
  personId: string
  personName: string
  lon: number
  lat: number
  distanceMeters?: number | null
  fenceSegment?: GeoJSON.Feature<GeoJSON.LineString> | null
}

export type PersonEvaluation = {
  personId: string
  personName: string
  lon: number
  lat: number
  inFence: boolean
  inAllowed: boolean
  distanceMeters: number | null
  state: PersonState
  violations: Violation[]
}

export type AlarmEvent = {
  id: string
  createdAt: string
  nowMs: number
  type: ViolationType
  motion: MotionType
  reason: string
  personId: string
  personName: string
  lon: number
  lat: number
  distanceMeters?: number | null
  fenceSegment?: GeoJSON.Feature<GeoJSON.LineString> | null
}

export type EngineSetFenceResponse = {
  ok: boolean
  fenceFeature?: GeoJSON.Feature | null
  bufferFeature?: GeoJSON.Feature | null
  allowedFeature?: GeoJSON.Feature | null
}

export type EngineEvaluateBatchResponse = {
  ok: boolean
  violations?: Violation[]
  evaluations?: PersonEvaluation[]
  message?: string
}
