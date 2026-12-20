import { describe, expect, it } from 'vitest'
import {
  caseReportStatusLabel,
  caseReportStatusTagType,
  formatReportDuration,
  formatSuccessRate,
  isRunningReportStatus,
  isTerminalReportStatus,
  planReportStatusLabel,
  triggerTypeLabel,
} from './reportStatus'

describe('reportStatus', () => {
  it('用例报告状态文案与标签', () => {
    expect(caseReportStatusLabel('pending')).toBe('未执行')
    expect(caseReportStatusLabel('starting')).toBe('启动中')
    expect(caseReportStatusLabel('running')).toBe('执行中')
    expect(caseReportStatusLabel('success')).toBe('成功')
    expect(caseReportStatusLabel('error')).toBe('失败')
    expect(caseReportStatusLabel('cancel')).toBe('已取消')
    expect(caseReportStatusTagType('success')).toBe('success')
    expect(caseReportStatusTagType('error')).toBe('danger')
    expect(caseReportStatusTagType('cancel')).toBe('info')
  })

  it('计划报告状态与执行方式文案', () => {
    expect(planReportStatusLabel('running')).toBe('执行中')
    expect(planReportStatusLabel('completed')).toBe('已完成')
    expect(planReportStatusLabel('cancel')).toBe('已取消')
    expect(triggerTypeLabel('manual')).toBe('手动执行')
    expect(triggerTypeLabel('scheduled')).toBe('定时任务')
  })

  it('终态/运行中判定', () => {
    expect(isTerminalReportStatus('success')).toBe(true)
    expect(isTerminalReportStatus('error')).toBe(true)
    expect(isTerminalReportStatus('cancel')).toBe(true)
    expect(isTerminalReportStatus('running')).toBe(false)
    expect(isRunningReportStatus('pending')).toBe(true)
    expect(isRunningReportStatus('starting')).toBe(true)
    expect(isRunningReportStatus('running')).toBe(true)
    expect(isRunningReportStatus('cancel')).toBe(false)
  })

  it('耗时与成功率格式化', () => {
    expect(formatReportDuration(undefined)).toBe('-')
    expect(formatReportDuration(5000)).toBe('5s')
    expect(formatReportDuration(65000)).toBe('1m 5s')
    expect(formatSuccessRate(0.8)).toBe('80%')
    expect(formatSuccessRate(undefined)).toBe('-')
  })
})
