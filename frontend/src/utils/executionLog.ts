/**
 * 运行日志的纯逻辑：解析执行引擎的 SSE 进度流，把进度事件转成日志行。
 * 不依赖请求库与组件，便于单测。终态一律以状态轮询为准，这里只负责"过程日志"。
 */

export type RunLogLevel = 'info' | 'success' | 'error' | 'warning'

export interface RunLogLine {
  /** HH:mm:ss */
  time: string
  message: string
  type: RunLogLevel
  /** 文案被截断时的完整内容（悬停可看） */
  detail?: string
}

/** 单行日志最多显示的字符数：模型返回的原始报错可达上千字符，整段塞进日志行没法读 */
export const RUN_LOG_MAX_CHARS = 300

/** 超长文案截断显示，全文放进 detail；短文案原样返回（重新计算时间戳） */
export function clampRunLogLine(line: Omit<RunLogLine, 'time'>, now = new Date()): RunLogLine {
  const full = line.detail || line.message
  const base: RunLogLine = { time: formatLogTime(now), message: full, type: line.type }
  if (full.length <= RUN_LOG_MAX_CHARS) return base
  return { ...base, message: `${full.slice(0, RUN_LOG_MAX_CHARS - 1)}…`, detail: full }
}

/** SSE 响应的内容类型必须是 text/event-stream：拿到 HTML（代理没转发该路径，回落到了首页）时不能当成连上了 */
export function isEventStream(contentType: string | null | undefined): boolean {
  return !!contentType && contentType.toLowerCase().startsWith('text/event-stream')
}

/** 进度事件（引擎 WS / SSE 共用协议）的宽松形状：字段缺失也不能抛错 */
export type ProgressEventLike = Record<string, unknown> | null | undefined

const pad = (n: number) => String(n).padStart(2, '0')

export function formatLogTime(date = new Date()): string {
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

const parseJsonObject = (text: string): Record<string, unknown> | null => {
  try {
    const value = JSON.parse(text)
    return value && typeof value === 'object' && !Array.isArray(value) ? (value as Record<string, unknown>) : null
  } catch {
    return null
  }
}

/**
 * SSE 文本的增量解析器。网络会把一个事件拆到多个 chunk 里，所以按行缓冲：
 * push 只返回已经完整（后面跟了空行）的事件，剩下的留在缓冲里；流结束时用 flush 取回结尾那个事件。
 * 冒号开头的注释行（引擎的心跳）与 data 以外的字段都忽略。
 */
export function createSseParser() {
  let buffer = ''
  let dataLines: string[] = []

  const take = (line: string): Record<string, unknown> | null => {
    if (line === '') {
      const event = dataLines.length ? parseJsonObject(dataLines.join('\n')) : null
      dataLines = []
      return event
    }
    if (line.startsWith(':')) return null
    const colon = line.indexOf(':')
    const field = colon === -1 ? line : line.slice(0, colon)
    if (field !== 'data') return null
    let value = colon === -1 ? '' : line.slice(colon + 1)
    if (value.startsWith(' ')) value = value.slice(1)
    dataLines.push(value)
    return null
  }

  return {
    push(chunk: string): Record<string, unknown>[] {
      buffer += chunk
      const out: Record<string, unknown>[] = []
      let newline = buffer.indexOf('\n')
      while (newline !== -1) {
        const line = buffer.slice(0, newline).replace(/\r$/, '')
        buffer = buffer.slice(newline + 1)
        const event = take(line)
        if (event) out.push(event)
        newline = buffer.indexOf('\n')
      }
      return out
    },
    /** 流结束时调用：处理缓冲里没有以空行结尾的最后一个事件 */
    flush(): Record<string, unknown>[] {
      const rest = buffer
      buffer = ''
      const out: Record<string, unknown>[] = []
      for (const line of rest.split(/\r\n|\r|\n/)) {
        const event = take(line)
        if (event) out.push(event)
      }
      if (dataLines.length) {
        const event = parseJsonObject(dataLines.join('\n'))
        if (event) out.push(event)
        dataLines = []
      }
      return out
    },
  }
}

const str = (value: unknown): string => (typeof value === 'string' ? value : value == null ? '' : String(value))

/** 进度事件 → 日志行；心跳与不认识的事件不产生日志 */
export function logLineForProgress(event: ProgressEventLike, now = new Date()): RunLogLine | null {
  if (!event) return null
  const type = event.type
  if (type === 'heartbeat' || typeof type !== 'string') return null
  const time = formatLogTime(now)

  if (type === 'connected') return { time, message: '已连接执行机，开始接收执行进度', type: 'info' }
  if (type === 'queued') {
    const position = event.position
    return { time, message: position == null ? '任务已进入执行机队列' : `排队中（队列位置 ${str(position)}）`, type: 'info' }
  }
  if (type === 'started') return { time, message: '执行机已开始执行', type: 'info' }
  if (type === 'step_progress') {
    const subTask = str(event.subTask).trim()
    return subTask ? { time, message: subTask, type: 'info' } : null
  }
  if (type === 'step_start' || type === 'step_complete') {
    const step = (event.step && typeof event.step === 'object' ? event.step : {}) as Record<string, unknown>
    const index = typeof step.index === 'number' ? step.index + 1 : null
    const total = typeof step.total === 'number' ? `/${step.total}` : ''
    const where = index === null ? '' : `${index}${total}`
    const description = str(step.description).trim()
    return {
      time,
      message: type === 'step_start'
        ? `步骤 ${where}：${description}`
        : `步骤 ${where} 完成`,
      type: type === 'step_start' ? 'info' : 'success',
    }
  }
  if (type === 'completed') {
    const duration = typeof event.duration === 'number' ? event.duration / 1000 : null
    const report = str(event.reportUrl).trim()
    const parts = ['执行完成']
    if (duration !== null) parts.push(`用时 ${Math.round(duration * 10) / 10} 秒`)
    let message = parts.join('，')
    if (report) message += `；报告：${report}`
    return { time, message, type: 'success' }
  }
  if (type === 'failed') {
    const error = str(event.error).trim() || '执行机返回失败'
    return { time, message: `执行失败：${error}`, type: 'error' }
  }
  if (type === 'cancelled') {
    const reason = str(event.message).trim()
    return { time, message: reason ? `执行已取消：${reason}` : '执行已取消', type: 'warning' }
  }
  return null
}

/** 追加一行；与上一行文案和级别都相同时不重复追加（同一子任务会被反复推送）。返回新数组，不改入参 */
export function appendRunLog(lines: RunLogLine[], line: RunLogLine): RunLogLine[] {
  const last = lines[lines.length - 1]
  if (last && last.message === line.message && last.type === line.type) return lines
  return [...lines, line]
}
