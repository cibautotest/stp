/**
 * 执行状态轮询（统一实现）
 *
 * 详情页执行、列表页有头调试、创建并执行共用这一份规则：
 * - 串行轮询：上一次请求返回后才等待下一个间隔，不会重叠
 * - 终态：completed / failed / cancelled
 * - 平台 404 / 400（任务不存在、已过期、执行机地址缺失）是确定结论，立即结束
 * - 其它请求失败（网络、502）连续达到上限才判为网络错误，单次失败不打断
 * - 达到最大次数判为超时，文案带等待时长
 *
 * 不依赖任何请求库，fetchStatus / sleep 均由调用方注入，便于单测。
 */

export interface ExecutionStatus {
  status: string
  reportUrl?: string
  error?: string
  queuePosition?: number
  /** 排队原因（平台节点链路排队中时由平台给出） */
  reason?: string
}

export type PollOutcome =
  | { kind: 'completed'; reportUrl?: string; polls: number }
  | { kind: 'failed'; error?: string; reportUrl?: string; polls: number }
  | { kind: 'cancelled'; error?: string; polls: number }
  /** 平台明确告知任务不存在 / 已过期，继续轮询没有意义 */
  | { kind: 'expired'; error: string; polls: number }
  | { kind: 'timeout'; error: string; polls: number }
  | { kind: 'network_error'; error: string; polls: number }
  /** 调用方主动中止（组件卸载、重新发起） */
  | { kind: 'aborted'; polls: number }

export const POLL_INTERVAL_MS = 3000
/** 轮询上限：600 次 × 3 秒 = 30 分钟，覆盖平台节点的排队与容器冷启动 */
export const MAX_POLLS = 600
export const MAX_CONSECUTIVE_FAILURES = 3

export function describePollTimeout(polls: number, intervalMs: number): string {
  return `执行超时：已等待 ${(polls * intervalMs) / 1000} 秒（${polls} 次轮询），任务未在预期时间内完成`
}

/** 成功响应 → 终态结果；非终态返回 null 表示继续轮询 */
export function outcomeForStatus(res: ExecutionStatus, polls: number): PollOutcome | null {
  switch (res.status) {
    case 'completed':
      return { kind: 'completed', reportUrl: res.reportUrl, polls }
    case 'failed':
      return { kind: 'failed', error: res.error, reportUrl: res.reportUrl, polls }
    case 'cancelled':
      return { kind: 'cancelled', error: res.error, polls }
    default:
      return null
  }
}

function errorMessage(err: unknown): string {
  const e = err as { response?: { data?: { error?: string; message?: string } }; message?: string } | null
  return e?.response?.data?.error || e?.response?.data?.message || e?.message || '未知错误'
}

/**
 * 请求失败的归类：平台用 4xx 明确回答"这个任务查不了"时是确定结论；
 * 网络错误与 5xx 是临时故障，应该重试。
 */
export function classifyRequestError(err: unknown): { definitive: boolean; message: string } {
  const status = (err as { response?: { status?: number } } | null)?.response?.status
  const message = errorMessage(err)
  if (status === 404 || status === 400) return { definitive: true, message }
  return { definitive: false, message }
}

export interface PollOptions {
  /** 每次成功拿到状态后的回调（含终态那一次） */
  onUpdate?: (res: ExecutionStatus) => void
  signal?: AbortSignal
  intervalMs?: number
  maxPolls?: number
  maxConsecutiveFailures?: number
  sleep?: (ms: number, signal?: AbortSignal) => Promise<void>
}

const defaultSleep = (ms: number) => new Promise<void>(resolve => setTimeout(resolve, ms))

export async function pollExecution(
  fetchStatus: () => Promise<ExecutionStatus>,
  options: PollOptions = {},
): Promise<PollOutcome> {
  const {
    signal,
    intervalMs = POLL_INTERVAL_MS,
    maxPolls = MAX_POLLS,
    maxConsecutiveFailures = MAX_CONSECUTIVE_FAILURES,
    sleep = defaultSleep,
  } = options
  let consecutiveFailures = 0

  for (let polls = 1; polls <= maxPolls; polls++) {
    await sleep(intervalMs, signal)
    if (signal?.aborted) return { kind: 'aborted', polls }

    let res: ExecutionStatus
    try {
      res = await fetchStatus()
    } catch (err) {
      const failure = classifyRequestError(err)
      if (failure.definitive) return { kind: 'expired', error: failure.message, polls }
      consecutiveFailures += 1
      if (consecutiveFailures >= maxConsecutiveFailures) {
        return {
          kind: 'network_error',
          error: `执行状态查询失败：${failure.message}（连续 ${consecutiveFailures} 次），请检查执行服务是否运行`,
          polls,
        }
      }
      continue
    }

    consecutiveFailures = 0
    options.onUpdate?.(res)
    const outcome = outcomeForStatus(res, polls)
    if (outcome) return outcome
  }

  return { kind: 'timeout', error: describePollTimeout(maxPolls, intervalMs), polls: maxPolls }
}
