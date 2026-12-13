import { replaceLiteralWithPlaceholder } from './placeholder'

/**
 * 「AI 优化三栏工作台」右栏的替换模型：
 * 右栏文本 = 基线文本（模型优化后的 nlp，用户手改后成为新基线）按已生效的替换项重算得出。
 * 替换是纯文本操作，撤销 = 从 enabled 里移除一项再重算，因此不需要 undo 栈、也不会产生文本漂移。
 */

/** exact = 取值逐字等于环境变量值；ai = AI 深度识别推测出来的 */
export type ReplaceSource = 'exact' | 'ai'

export interface ReplaceCfg {
  /** 被替换的原文取值 */
  literal: string
  /** 替换成的变量路径 */
  variable: string
  source: ReplaceSource
}

/** 已生效的替换项：同一取值只保留一条（换绑时覆盖） */
export const upsertReplacement = (list: ReplaceCfg[], cfg: ReplaceCfg): ReplaceCfg[] => {
  if (!cfg || !cfg.literal || !cfg.variable) return list
  const rest = list.filter((item) => item.literal !== cfg.literal)
  return [...rest, { literal: cfg.literal, variable: cfg.variable, source: cfg.source }]
}

/** 撤销某条替换（卡片关开关） */
export const removeReplacement = (list: ReplaceCfg[], literal: string): ReplaceCfg[] =>
  list.filter((item) => item.literal !== literal)

/** 撤销上一步：移除最后生效的一项 */
export const popReplacement = (list: ReplaceCfg[]): ReplaceCfg[] => (list.length ? list.slice(0, -1) : list)

/**
 * 按已生效替换重算右栏文本。
 * 取值按长度降序应用：短值恰好是长值子串时（如 6222 与 6222021234），先替换短值会把长值拆坏。
 */
export const applyReplacements = (base: string, enabled: ReplaceCfg[]): string => {
  if (!base) return base || ''
  const ordered = enabled
    .filter((item) => item && item.literal && item.variable)
    .slice()
    .sort((a, b) => b.literal.length - a.literal.length)
  let out = base
  for (const item of ordered) {
    out = replaceLiteralWithPlaceholder(out, item.literal, item.variable)
  }
  return out
}

/** 某个取值在文本里出现了几处（按字母数字边界，与 replaceLiteralWithPlaceholder 同一规则） */
export const countLiteralOccurrences = (text: string, literal: string): number => {
  if (!text || !literal) return 0
  const protectedRanges: Array<[number, number]> = []
  for (const m of text.matchAll(/\$\{[^}]*\}|\\\$/g)) {
    protectedRanges.push([m.index as number, (m.index as number) + m[0].length])
  }
  const overlaps = (start: number, end: number) => protectedRanges.some(([s, e]) => start < e && s < end)
  const isWordChar = (c?: string) => !!c && /[A-Za-z0-9_]/.test(c)
  const headWord = isWordChar(literal[0])
  const tailWord = isWordChar(literal[literal.length - 1])
  let count = 0
  let cursor = 0
  while (cursor <= text.length - literal.length) {
    const at = text.indexOf(literal, cursor)
    if (at < 0) break
    const end = at + literal.length
    cursor = end
    if (headWord && isWordChar(text[at - 1])) continue
    if (tailWord && isWordChar(text[end])) continue
    if (overlaps(at, end)) continue
    count++
  }
  return count
}
