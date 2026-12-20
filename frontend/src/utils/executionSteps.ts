import type { ReportStepView } from '@/api/reports'

/** 步骤是否已完成（成功或失败都算完成） */
export function isCompletedStep(step: Pick<ReportStepView, 'status'>): boolean {
  return step.status === 'success' || step.status === 'error'
}

/**
 * 自动选中的步骤序号：
 * - 运行中跟随最新已完成步骤；
 * - 结束后优先第一个 error 步骤，否则最后一步，再否则第一步。
 */
export function pickAutoStepIndex(steps: ReportStepView[], finished: boolean): number | null {
  const completed = steps.filter(isCompletedStep)
  if (finished) {
    const firstError = completed.find((s) => s.status === 'error')
    if (firstError) return firstError.index
    const last = completed[completed.length - 1]
    return last ? last.index : (steps[0]?.index ?? null)
  }
  const last = completed[completed.length - 1]
  return last ? last.index : null
}

/** 当前右侧展示的步骤：用户锁定的已完成步骤优先，否则自动选中 */
export function resolveDisplayStep(
  steps: ReportStepView[],
  pinnedIndex: number | null,
  finished: boolean,
): ReportStepView | null {
  if (pinnedIndex != null) {
    const pinned = steps.find((s) => s.index === pinnedIndex)
    if (pinned && isCompletedStep(pinned)) return pinned
  }
  const idx = pickAutoStepIndex(steps, finished)
  return idx == null ? null : steps.find((s) => s.index === idx) || null
}

/** 步骤耗时的展示文案 */
export function formatStepDuration(ms?: number | null): string {
  if (ms == null || !Number.isFinite(ms) || ms < 0) return ''
  if (ms < 1000) return `${Math.round(ms)}ms`
  return `${(ms / 1000).toFixed(1)}s`
}
