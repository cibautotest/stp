/**
 * 步骤级补充上下文（NLP 模式）。
 * 平台下发 stepContexts：key 为 nlp 非空行 0-based 序号，value 为该步上下文文本。
 * 本模块只做防御性规范化与 aiAct 选项组装，纯函数便于单测。
 */
export type StepContextMap = Record<string, string>

const KEY_RE = /^\d+$/

/** 规范化下发的上下文：兼容 JSON 字符串 / 对象 / null，trim 值、丢弃空值与非法键 */
export function normalizeStepContexts(input: unknown): StepContextMap {
  let source: unknown = input
  if (typeof input === 'string') {
    if (!input.trim()) return {}
    try {
      source = JSON.parse(input)
    } catch {
      return {}
    }
  }
  if (!source || typeof source !== 'object' || Array.isArray(source)) return {}
  const out: StepContextMap = {}
  for (const [rawKey, rawValue] of Object.entries(source as Record<string, unknown>)) {
    const key = rawKey.trim()
    if (!KEY_RE.test(key) || typeof rawValue !== 'string') continue
    const value = rawValue.trim()
    if (!value) continue
    out[String(Number(key))] = value
  }
  return out
}

/** 取某一步（0-based 非空行序号）的上下文 */
export function contextOf(contexts: StepContextMap, lineIndex: number): string | undefined {
  return contexts[String(lineIndex)]
}

/**
 * 组装 aiAct 的调用选项：
 * - 动态步骤 → cacheable:false（保持既有行为）
 * - 有上下文 → context（Midscene 单步上下文，优先于全局 agent.aiActContext）
 * - 有深度定位配置 → deepLocate（Midscene 1.12.2 只在动作调用级读取，构造参数会被忽略）
 * - 三者都没有 → undefined（传 undefined 与旧调用保持一致）
 */
export function buildAiActOptions(
  dynamic: boolean,
  context?: string,
  deepLocate?: boolean | null,
): { cacheable?: boolean; context?: string; deepLocate?: boolean } | undefined {
  const options: { cacheable?: boolean; context?: string; deepLocate?: boolean } = {}
  if (dynamic) options.cacheable = false
  const trimmed = typeof context === 'string' ? context.trim() : ''
  if (trimmed) options.context = trimmed
  if (typeof deepLocate === 'boolean') options.deepLocate = deepLocate
  return Object.keys(options).length > 0 ? options : undefined
}
