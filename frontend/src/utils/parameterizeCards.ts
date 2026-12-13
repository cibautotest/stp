import type { ReplaceCfg, ReplaceSource } from './optimizeReplacement'

/**
 * 「智能参数化」工作台中栏的候选卡纯逻辑：后端 Proposal.items → 按「取值」聚合的卡片，
 * 以及默认勾选 / 合并勾选状态。不依赖组件与网络，便于单测。
 */

/** 后端 Occurrence 的结构子集（只用到行号与行原文） */
export interface ParamOccurrenceLike {
  index?: number | null
  line?: number | null
  before?: string | null
  after?: string | null
}

/** 后端 ParameterizeItem 的结构子集 */
export interface ParamItemLike {
  text?: string | null
  variable?: string | null
  /** exact / disambiguate / semantic */
  kind?: string | null
  candidates?: string[] | null
  alternatives?: string[] | null
  occurrences?: ParamOccurrenceLike[] | null
  /** 同一路径在用例变量与环境变量里都有：variable 为空，必须由用户在 candidates 里选择来源 */
  requireChoice?: boolean
}

export interface ParamCard {
  /** 被替换的原文取值（逐字，不做 trim，保证与文本一致） */
  literal: string
  /** 推荐变量路径；requireChoice 且用户尚未选择时为空串 */
  variable: string
  /** 同一路径两边都有：不预选来源，用户选择后才可生效 */
  requireChoice?: boolean
  /** exact = 逐字相等；ai = 语义推测 / 同值多变量 */
  kind: ReplaceSource
  /** 影响处数 */
  occurrences: number
  /** 影响到的行号（去重、升序） */
  lines: number[]
  /** 展开时给用户看的行原文（最多 3 条） */
  previews: string[]
  /** 可换绑的变量候选（当前变量排第一） */
  options: { variable: string }[]
}

const KIND_EXACT = 'exact'
/** 后端給的“精确匹配”才算精确，其它（semantic / disambiguate）都归为 AI 解析 */
const normalizeKind = (kind?: string | null): ReplaceSource => (kind || '') === KIND_EXACT ? 'exact' : 'ai'

/** 后端候选 → 卡片：过滤没有取值 / 变量 / 出现处的项，同值只保留一条，精确匹配排在前面 */
export const toParamCards = (items?: ParamItemLike[] | null): ParamCard[] => {
  const cards: ParamCard[] = []
  const seen = new Set<string>()
  for (const item of items || []) {
    const literal = item?.text ?? ''
    const variable = (item?.variable || '').trim()
    const occurrences = item?.occurrences || []
    // 待选择来源的条目 variable 为空，但候选齐全，照常生成卡片（不预选）
    if (!literal.trim() || (!variable && !item?.requireChoice) || !occurrences.length) continue
    if (seen.has(literal)) continue
    seen.add(literal)
    const lines = Array.from(new Set(
      occurrences.map(occ => Number(occ?.line || 0)).filter(line => line > 0),
    )).sort((a, b) => a - b)
    const options = [variable, ...(item.candidates || []), ...(item.alternatives || [])]
      .map(candidate => (candidate || '').trim())
      .filter((candidate, index, arr) => !!candidate && arr.indexOf(candidate) === index)
      .map(candidate => ({ variable: candidate }))
    cards.push({
      literal,
      variable,
      requireChoice: !!item?.requireChoice,
      kind: normalizeKind(item.kind),
      occurrences: occurrences.length,
      lines,
      previews: occurrences.slice(0, 3).map(occ => (occ?.before || '').trim()).filter(Boolean),
      options,
    })
  }
  // 精确匹配在前（用户先看到风险最低的结果），同类型保持后端顺序
  return cards.sort((a, b) => (a.kind === b.kind ? 0 : a.kind === 'exact' ? -1 : 1))
}

/** 默认勾选：只勾精确匹配；AI 解析必须由用户确认 */
export const exactSelections = (cards: ParamCard[]): ReplaceCfg[] =>
  cards.filter(card => card.kind === 'exact')
    .map(card => ({ literal: card.literal, variable: card.variable, source: 'exact' as const }))

/** AI 解析结果合并时：只保留仍然存在的勾选项，新出现的项不自动勾选 */
export const mergeSelections = (cards: ParamCard[], previous: ReplaceCfg[]): ReplaceCfg[] => {
  const literals = new Set(cards.map(card => card.literal))
  return previous.filter(cfg => cfg && literals.has(cfg.literal))
}

/** 已勾选替换会命中多少处（用于右栏「已替换 X/Y 处」） */
export const selectedHitCount = (cards: ParamCard[], selections: ReplaceCfg[]): number => {
  const enabled = new Set(selections.map(cfg => cfg.literal))
  return cards.filter(card => enabled.has(card.literal)).reduce((sum, card) => sum + card.occurrences, 0)
}

/** 候选变量的展示名：带来源前缀时显示"用例变量：路径" / "环境变量：路径" */
export const optionLabel = (variable: string): string => {
  const match = /^(case|env)\.(.+)$/.exec(variable)
  return match ? `${match[1] === 'case' ? '用例变量' : '环境变量'}：${match[2]}` : variable
}
