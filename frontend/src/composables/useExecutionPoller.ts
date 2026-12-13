import { getCurrentScope, onScopeDispose, ref } from 'vue'
import { pollExecution, type ExecutionStatus, type PollOptions, type PollOutcome } from '@/utils/executionPolling'

export type { ExecutionStatus, PollOutcome }

/**
 * 组件内使用的执行状态轮询器。
 * fetchStatus 由调用方注入（通常是 api 层的 getExecutionStatus），避免这里直接依赖请求库。
 * 所在作用域销毁（组件卸载）时自动中止进行中的轮询。
 */
export function useExecutionPoller(fetchStatus: (executionId: string) => Promise<ExecutionStatus>) {
  const polling = ref(false)
  let controller: AbortController | null = null

  /** 开始轮询；同一时刻只有一轮，重新调用会先中止上一轮 */
  const run = async (executionId: string, options: Omit<PollOptions, 'signal'> = {}): Promise<PollOutcome> => {
    stop()
    const mine = new AbortController()
    controller = mine
    polling.value = true
    try {
      return await pollExecution(() => fetchStatus(executionId), { ...options, signal: mine.signal })
    } finally {
      if (controller === mine) {
        controller = null
        polling.value = false
      }
    }
  }

  /** 中止进行中的轮询。只发中止信号，状态复位交给对应那一轮 run 的 finally，避免与新一轮 run 抢写 */
  const stop = () => {
    controller?.abort()
  }

  if (getCurrentScope()) {
    onScopeDispose(stop)
  }

  return { polling, run, stop }
}
