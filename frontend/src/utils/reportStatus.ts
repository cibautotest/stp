/** 报告状态 / 执行方式 / 耗时展示（纯函数，便于单测） */

export type CaseReportStatus = 'pending' | 'starting' | 'running' | 'success' | 'error' | 'cancel'
export type PlanReportStatus = 'running' | 'completed' | 'cancel'
export type ReportTriggerType = 'manual' | 'scheduled'

const CASE_STATUS_LABELS: Record<string, string> = {
  pending: '未执行',
  starting: '启动中',
  running: '执行中',
  success: '成功',
  error: '失败',
  cancel: '已取消',
}

const PLAN_STATUS_LABELS: Record<string, string> = {
  running: '执行中',
  completed: '已完成',
  cancel: '已取消',
}

export function caseReportStatusLabel(status?: string | null): string {
  if (!status) return '-'
  return CASE_STATUS_LABELS[status] || status
}

export function caseReportStatusTagType(status?: string | null): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  switch (status) {
    case 'success':
      return 'success'
    case 'error':
      return 'danger'
    case 'running':
      return 'primary'
    case 'starting':
    case 'pending':
      return 'warning'
    case 'cancel':
      return 'info'
    default:
      return 'info'
  }
}

export function planReportStatusLabel(status?: string | null): string {
  if (!status) return '-'
  return PLAN_STATUS_LABELS[status] || status
}

export function planReportStatusTagType(status?: string | null): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  switch (status) {
    case 'completed':
      return 'success'
    case 'running':
      return 'primary'
    case 'cancel':
      return 'info'
    default:
      return 'info'
  }
}

export function triggerTypeLabel(type?: string | null): string {
  if (type === 'manual') return '手动执行'
  if (type === 'scheduled') return '定时任务'
  return type || '-'
}

export function isTerminalReportStatus(status?: string | null): boolean {
  return status === 'success' || status === 'error' || status === 'cancel'
}

export function isRunningReportStatus(status?: string | null): boolean {
  return status === 'pending' || status === 'starting' || status === 'running'
}

export function formatReportDuration(ms?: number | null): string {
  if (ms === null || ms === undefined) return '-'
  const totalSec = Math.round(ms / 1000)
  if (totalSec < 60) return `${totalSec}s`
  if (totalSec < 3600) return `${Math.floor(totalSec / 60)}m ${totalSec % 60}s`
  return `${Math.floor(totalSec / 3600)}h ${Math.floor((totalSec % 3600) / 60)}m`
}

export function formatSuccessRate(rate?: number | null): string {
  if (rate === null || rate === undefined || Number.isNaN(rate)) return '-'
  return `${Math.round(rate * 1000) / 10}%`
}
