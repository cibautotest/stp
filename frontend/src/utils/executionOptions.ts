export type ExecutionMode = 'NLP' | 'YAML' | 'CODE'

export interface ModeAvailability {
  /** YAML 脚本已生成，可按 YAML 模式执行 */
  yaml: boolean
  /** 已有录制脚本（RECORDED），可按 CODE 模式执行 */
  code: boolean
}

export interface ModeOption {
  mode: ExecutionMode
  label: string
  available: boolean
  /** 不可用时的原因（可用时为空串），用于界面提示 */
  reason: string
}

export interface RunOptions {
  executionMode: ExecutionMode
  headless: boolean
}

/**
 * 执行确认框里三种执行方式的可用性与禁用原因（纯函数，列表页与详情页共用）。
 * 自然语言执行始终可用。
 */
export function modeOptionState(availability: ModeAvailability): ModeOption[] {
  return [
    { mode: 'NLP', label: '自然语言执行', available: true, reason: '' },
    {
      mode: 'YAML',
      label: 'YAML 脚本执行',
      available: availability.yaml,
      reason: availability.yaml ? '' : 'YAML 脚本未生成',
    },
    {
      mode: 'CODE',
      label: '代码脚本执行',
      available: availability.code,
      reason: availability.code ? '' : '暂无可用录制脚本（需先以自然语言 / YAML 执行成功）',
    },
  ]
}

/**
 * 执行确认框的默认选择：执行方式取用例自身保存的模式（空或非法 → NLP），
 * 所选方式不可用时回退到自然语言执行；有头 / 无头取全局浏览器模式（非 headful 一律无头）。
 */
export function resolveRunOptions(
  preferred: string | null | undefined,
  globalBrowserMode: string | null | undefined,
  availability: ModeAvailability,
): RunOptions {
  const options = modeOptionState(availability)
  const matched = options.find(o => o.mode === (preferred || '').toUpperCase())
  const executionMode = matched && matched.available ? matched.mode : 'NLP'
  return { executionMode, headless: globalBrowserMode !== 'headful' }
}

/** 重规划次数的允许范围（与后端校验一致） */
export const REPLAN_LIMIT_MAX = 50
/**
 * 不填时的重规划次数：Midscene 对通用模型的默认值（@midscene/core 1.12 的 defaultReplanningCycleLimit = 20，
 * GLM 系列为 100、UI-TARS 为 40）。只用于界面提示，实际取值由执行引擎按模型决定。
 */
export const REPLAN_LIMIT_DEFAULT = 20

export interface AgentTuningInput {
  /** Midscene 深度定位 */
  deepLocate?: boolean
  /** 每步重规划次数上限；空 = 用 Midscene 默认 */
  replanningCycleLimit?: number | null
}

/**
 * 确认框里 Midscene 调优项 → 执行请求里的字段：深度定位关闭时不传；重规划次数不是 1–50 的整数时不传。
 * 两项都不传即与不调优时完全一致。
 */
export function agentTuningPayload(input: AgentTuningInput | null | undefined): { deepLocate?: true; replanningCycleLimit?: number } {
  const out: { deepLocate?: true; replanningCycleLimit?: number } = {}
  if (!input) return out
  if (input.deepLocate === true) out.deepLocate = true
  const limit = input.replanningCycleLimit
  if (typeof limit === 'number' && Number.isInteger(limit) && limit >= 1 && limit <= REPLAN_LIMIT_MAX) {
    out.replanningCycleLimit = limit
  }
  return out
}
