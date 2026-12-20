import type { CaseExecutionConfig, ExecutionDispatchMode } from '@/types'
import { REPLAN_LIMIT_MAX } from './executionOptions'

/**
 * 用例级执行配置的默认值与解析规则。
 * 存量用例没有 executionConfig 时按默认值：不登录、自然语言执行、有头、开启深度定位；
 * 执行方式按用户是否配置个人执行机地址决定：有 → 本地执行机，无 → 平台节点。
 */
export function defaultDispatchMode(userHasExecuteServiceUrl: boolean): ExecutionDispatchMode {
  return userHasExecuteServiceUrl ? 'LOCAL' : 'PLATFORM'
}

export function defaultCaseExecutionConfig(userHasExecuteServiceUrl: boolean): CaseExecutionConfig {
  return {
    dispatchMode: defaultDispatchMode(userHasExecuteServiceUrl),
    loginMethodId: '',
    executionMode: 'NLP',
    headless: false,
    deepLocate: true,
    replanningCycleLimit: null,
    params: {},
  }
}

function cleanParams(value: unknown): Record<string, string> {
  const out: Record<string, string> = {}
  if (!value || typeof value !== 'object' || Array.isArray(value)) return out
  for (const [key, raw] of Object.entries(value as Record<string, unknown>)) {
    if (typeof raw === 'string') out[key] = raw
  }
  return out
}

/** 把任意来源对象规整为完整配置；缺失/非法字段回退默认值 */
export function normalizeCaseExecutionConfig(raw: unknown, userHasExecuteServiceUrl: boolean): CaseExecutionConfig {
  const def = defaultCaseExecutionConfig(userHasExecuteServiceUrl)
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return def
  const value = raw as Record<string, unknown>
  const out: CaseExecutionConfig = { ...def, params: {} }
  if (value.dispatchMode === 'LOCAL' || value.dispatchMode === 'PLATFORM') out.dispatchMode = value.dispatchMode
  if (typeof value.loginMethodId === 'string') out.loginMethodId = value.loginMethodId
  if (value.executionMode === 'NLP' || value.executionMode === 'YAML' || value.executionMode === 'CODE') {
    out.executionMode = value.executionMode
  }
  if (typeof value.headless === 'boolean') out.headless = value.headless
  if (typeof value.deepLocate === 'boolean') out.deepLocate = value.deepLocate
  const limit = value.replanningCycleLimit
  if (typeof limit === 'number' && Number.isInteger(limit) && limit >= 1 && limit <= REPLAN_LIMIT_MAX) {
    out.replanningCycleLimit = limit
  }
  out.params = cleanParams(value.params)
  if (typeof value.environmentId === 'string' && value.environmentId.trim()) {
    out.environmentId = value.environmentId.trim()
  }
  if (value.executionConcurrency === 'SERIAL' || value.executionConcurrency === 'PARALLEL') {
    out.executionConcurrency = value.executionConcurrency
  }
  return out
}

/** 解析 test_cases.execution_config；空白或非法 JSON 返回默认配置 */
export function parseCaseExecutionConfig(
  json: string | null | undefined,
  userHasExecuteServiceUrl: boolean,
): CaseExecutionConfig {
  if (!json || !json.trim()) return defaultCaseExecutionConfig(userHasExecuteServiceUrl)
  try {
    return normalizeCaseExecutionConfig(JSON.parse(json), userHasExecuteServiceUrl)
  } catch {
    return defaultCaseExecutionConfig(userHasExecuteServiceUrl)
  }
}

export function serializeCaseExecutionConfig(config: CaseExecutionConfig): string {
  return JSON.stringify(normalizeCaseExecutionConfig(config, config.dispatchMode === 'LOCAL'))
}
