import { describe, expect, it } from 'vitest'
import {
  REASON_WAIT_NODE,
  REASON_WAIT_PREVIOUS,
  describeExecutionStatus,
  executionStatusLabel,
  waitingReasonText,
} from './executionStatus'

describe('executionStatusLabel', () => {
  it('四种展示状态与账本状态都有中文文案', () => {
    expect(executionStatusLabel('queued')).toBe('排队中')
    expect(executionStatusLabel('running')).toBe('执行中')
    expect(executionStatusLabel('completed')).toBe('成功')
    expect(executionStatusLabel('failed')).toBe('失败')
    expect(executionStatusLabel('cancelled')).toBe('已取消')
    expect(executionStatusLabel('PENDING')).toBe('排队中')
    expect(executionStatusLabel(undefined)).toBe('未知')
  })
})

describe('waitingReasonText', () => {
  it('两种等待原因带位次：节点队列按位，作业内前序用例按条', () => {
    expect(waitingReasonText(REASON_WAIT_NODE, 3)).toBe('等待可用执行节点（当前排在第 3 位）')
    expect(waitingReasonText(REASON_WAIT_PREVIOUS, 2)).toBe('等待前序用例（前面还有 1 条）')
  })

  it('没有位次时只显示原因；没有原因时按等待节点处理', () => {
    expect(waitingReasonText(REASON_WAIT_PREVIOUS, -1)).toBe('等待前序用例')
    expect(waitingReasonText(undefined, undefined)).toBe('等待可用执行节点')
    expect(waitingReasonText(undefined, 0)).toBe('等待可用执行节点')
  })
})

describe('describeExecutionStatus', () => {
  it('排队中给出原因与位次，运行中给出执行提示，终态不再提示', () => {
    expect(describeExecutionStatus({ status: 'queued', reason: REASON_WAIT_NODE, queuePosition: 2 }))
      .toBe('等待可用执行节点（当前排在第 2 位）')
    expect(describeExecutionStatus({ status: 'queued', reason: REASON_WAIT_PREVIOUS, queuePosition: 1 }))
      .toBe('等待前序用例')
    expect(describeExecutionStatus({ status: 'running', queuePosition: 0 })).toBe('正在执行…')
    expect(describeExecutionStatus({ status: 'completed' })).toBeNull()
    expect(describeExecutionStatus({ status: 'failed' })).toBeNull()
  })
})
