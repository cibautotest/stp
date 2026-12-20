/**
 * 执行状态的展示文案（纯函数，便于单测）。
 *
 * 平台节点链路上，平台状态接口会给出排队位次与等待原因：
 * - 等待可用执行节点：没有在线节点，或节点都在忙
 * - 等待前序用例：与同批次的其它用例共用一个容器，按顺序串行执行
 */

export interface StatusView {
  status: string
  /** 排队位次：队列中第几位（-1 / 缺省表示不在队列中）；作业内运行中的那条为 0 */
  queuePosition?: number
  /** 排队原因（后端 reason 原文） */
  reason?: string
}

export const REASON_WAIT_NODE = '等待可用执行节点'
export const REASON_WAIT_PREVIOUS = '等待前序用例'

/** 后端状态 → 中文标签 */
export function executionStatusLabel(status: string | undefined | null): string {
  switch (status) {
    case 'queued':
    case 'pending':
    case 'PENDING':
      return '排队中'
    case 'running':
      return '执行中'
    case 'completed':
    case 'SUCCESS':
      return '成功'
    case 'failed':
    case 'FAILED':
    case 'ERROR':
      return '失败'
    case 'cancelled':
    case 'CANCELLED':
      return '已取消'
    default:
      return status || '未知'
  }
}

/** 等待原因文案：原因 + 位次 */
export function waitingReasonText(reason?: string, position?: number): string {
  const text = reason || REASON_WAIT_NODE
  if (position === undefined || position === null || position <= 0) return text
  if (reason === REASON_WAIT_PREVIOUS) return position === 1 ? text : `${text}（前面还有 ${position - 1} 条）`
  return `${text}（当前排在第 ${position} 位）`
}

/** 轮询到非终态时写入过程日志的一句话；终态返回 null */
export function describeExecutionStatus(res: StatusView): string | null {
  if (res.status === 'queued' || res.status === 'pending') {
    return waitingReasonText(res.reason, res.queuePosition)
  }
  if (res.status === 'running') return '正在执行…'
  return null
}
