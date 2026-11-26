import type { EngineEvaluateBatchResponse, EngineSetFenceResponse, FenceConfig } from '@/efence/types'
import { LocalEngineService } from '@/efence/localEngine'

const localService = new LocalEngineService()

// Electron IPC 不能直接传 Vue 的响应式代理对象，这里统一转成纯 JSON 数据再跨进程发送。
function toPlainData<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T
}

export function isElectronRuntime() {
  return Boolean(window.eFenceApi?.isElectron)
}

// Electron 模式下把围栏配置交给主进程计算；Web 模式则直接走本地规则服务，保持接口一致。
export async function setFenceOnEngine(payload: { geojson: unknown; config: FenceConfig }): Promise<EngineSetFenceResponse> {
  if (window.eFenceApi?.isElectron) {
    return window.eFenceApi.setFence(toPlainData(payload))
  }
  return localService.setFence(payload)
}

// 批量评估统一返回“本帧告警 + 人员状态”，页面层无需关心当前运行在 Electron 还是 Web。
export async function evaluateBatchOnEngine(payload: {
  nowMs: number
  persons: { personId: string; personName: string; lon: number; lat: number }[]
}): Promise<EngineEvaluateBatchResponse> {
  if (window.eFenceApi?.isElectron) {
    return window.eFenceApi.evaluateBatch(toPlainData(payload)) as any
  }
  return localService.evaluateBatch(payload)
}
