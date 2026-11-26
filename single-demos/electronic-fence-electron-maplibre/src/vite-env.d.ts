/// <reference types="vite/client" />

declare global {
  interface Window {
    eFenceApi?:
      | {
          isElectron: boolean
          getPaths: () => Promise<{ userData: string }>
          saveFence: (geojson: GeoJSON.FeatureCollection) => Promise<{ ok: boolean; path?: string; message?: string }>
          loadFence: () => Promise<{ ok: boolean; path?: string; json?: unknown; message?: string }>
          exportAlarms: (alarms: unknown[]) => Promise<{ ok: boolean; path?: string; message?: string }>
          setFence: (payload: {
            geojson: unknown
            config: {
              alarmEnabled: boolean
              accessTime: { start: string; end: string }
              bufferMeters: number
              offsetMeters: number
              dedupeWindowMs: number
              highlightSegmentMeters: number
              nearBoundaryMeters: number
              shieldHeightMeters: number
              shieldRaiseDurationMs: number
            }
          }) => Promise<{
            ok: boolean
            fenceFeature?: GeoJSON.Feature
            bufferFeature?: GeoJSON.Feature
            allowedFeature?: GeoJSON.Feature
          }>
          evaluateBatch: (payload: {
            nowMs: number
            persons: { personId: string; personName: string; lon: number; lat: number }[]
          }) => Promise<{ ok: boolean; violations?: unknown[]; evaluations?: unknown[]; message?: string }>
        }
      | undefined
  }
}

export {}
