import { getCurrentScope, onScopeDispose, ref, type Ref } from 'vue'
import { appendRunLog, clampRunLogLine, createSseParser, isEventStream, logLineForProgress, type RunLogLine, type RunLogLevel } from '@/utils/executionLog'

export type RunStatus = 'idle' | 'running' | 'success' | 'failed'

/** 进度流地址：与执行引擎的 SSE 路由一致（开发代理与网关都把 /sse 转到执行机，不做改写） */
export const PROGRESS_STREAM_URL = (executionId: string) => `/sse/progress?executionId=${encodeURIComponent(executionId)}`

/**
 * 运行日志：一次执行的日志行与状态。
 * - add：本地过程日志（提交、轮询结论等）
 * - follow：订阅引擎的 SSE 进度流，把进度事件追加为日志行
 * 实时流只是"过程日志"的来源，执行是否结束、成功还是失败一律以状态轮询为准；
 * 流拿不到（网关没转发 /sse、执行机重启）时记一条警告，不影响后续结论。
 * 所在作用域销毁时自动断开。
 */
export function useExecutionRunLog() {
  const logs = ref<RunLogLine[]>([]) as Ref<RunLogLine[]>
  const status = ref<RunStatus>('idle')
  /** 实时进度流是否已连上；连上之前（或始终连不上）用轮询状态补过程日志 */
  const live = ref(false)
  /**
   * 实时流是否已经给出终态。结论以轮询为准，但流先到时轮询一侧不再重复补结论行；
   * 反过来轮询先下结论（finish）时，迟到的流事件也不再追加。
   */
  const streamEnded = ref(false)
  const concluded = ref(false)

  let controller: AbortController | null = null

  const add = (message: string, type: RunLogLevel = 'info') => {
    logs.value = appendRunLog(logs.value, clampRunLogLine({ message, type }))
  }

  const stop = () => {
    controller?.abort()
    controller = null
  }

  /** 开始新一轮：清空日志、断开上一轮的进度流，状态置为运行中 */
  const start = () => {
    stop()
    logs.value = []
    live.value = false
    streamEnded.value = false
    concluded.value = false
    status.value = 'running'
  }

  /** 轮询已下结论（终态以它为准）：之后到达的流事件不再记 */
  const finish = (result: 'success' | 'failed') => {
    concluded.value = true
    stop()
    status.value = result
  }

  /** 关闭日志条：断开进度流、清空日志、回到 idle（之后不再显示"等待执行"） */
  const clear = () => {
    stop()
    logs.value = []
    live.value = false
    streamEnded.value = false
    concluded.value = false
    status.value = 'idle'
  }

  /**
   * 订阅进度流，直到引擎给出终态、连接关闭或被 stop 打断。
   * 这是一路旁路信息，任何异常都在内部消化，不向调用方抛出。
   */
  const follow = async (executionId: string): Promise<void> => {
    stop()
    const mine = new AbortController()
    controller = mine
    const outdated = () => controller !== mine
    try {
      const response = await fetch(PROGRESS_STREAM_URL(executionId), { signal: mine.signal })
      if (!response.ok || !response.body) throw new Error(`progress stream ${response.status}`)
      // 代理没转发 /sse 时会拿回一个 200 的 HTML 页面，不能当成连上了
      if (!isEventStream(response.headers.get('content-type'))) throw new Error('progress stream is not text/event-stream')
      if (outdated()) return
      live.value = true
      const reader = response.body.getReader()
      const decoder = new TextDecoder()
      const parser = createSseParser()
      const handle = (event: Record<string, unknown>) => {
        const terminal = event.type === 'completed' || event.type === 'failed' || event.type === 'cancelled'
        // 轮询已经下过结论，这条迟到的流事件不再记
        if (terminal && concluded.value) { stop(); return }
        const line = logLineForProgress(event)
        if (line) logs.value = appendRunLog(logs.value, clampRunLogLine(line))
        // 引擎到终态后不会主动断开（只发心跳），收到终态就自己收尾
        if (terminal) {
          streamEnded.value = true
          stop()
        }
      }
      for (;;) {
        const { value, done } = await reader.read()
        if (outdated()) return
        if (done) {
          parser.flush().forEach(handle)
          return
        }
        parser.push(decoder.decode(value, { stream: true })).forEach(handle)
        if (outdated()) return
      }
    } catch (error) {
      if (outdated()) return
      controller = null
      live.value = false
      add('未连上执行机实时进度，仅显示状态轮询结果', 'warning')
    }
  }

  if (getCurrentScope()) {
    onScopeDispose(stop)
  }

  return { logs, status, live, streamEnded, add, start, finish, clear, follow, stop }
}
