import type { ParameterizeItem, ParameterizeProposal, ParameterizeSelection, ParameterizeVerdict } from '@/api/parameterization'

/**
 * NLP 自动参数化的纯函数：候选分组 / 默认勾选 / 勾选结果 → apply 入参 / 行内差异切分。
 * 替换本身由后端 /parameterize/apply 完成（前端不重复实现查找规则，保证出现序号对齐）。
 */

export interface ParameterizeRow {
  occurrence: ParameterizeItem['occurrences'][number]
  checked: boolean
}

export interface ParameterizeGroup {
  item: ParameterizeItem
  /** 与 item.occurrences 一一对应 */
  checked: boolean[]
}

export interface ParameterizeGroups {
  groups: ParameterizeGroup[]
  selectedCount: number
}

/** 按变量分组；semantic（会改变执行数据）排最后且默认不勾选；exact / disambiguate 默认勾选 */
export function groupProposals(proposal: ParameterizeProposal | null | undefined): ParameterizeGroups {
  const items = proposal?.items || []
  const semantic = (it: ParameterizeItem) => it.kind === 'semantic'
  const sorted = [...items].sort((a, b) => Number(semantic(a)) - Number(semantic(b)))
  const groups = sorted.map(item => ({ item, checked: item.occurrences.map(() => !semantic(item)) }))
  return { groups, selectedCount: groups.reduce((n, g) => n + g.checked.filter(Boolean).length, 0) }
}

/** 勾选的出现处 → apply 入参（未勾选任何处的组不输出） */
export function buildSelections(groups: ParameterizeGroup[]): ParameterizeSelection[] {
  const out: ParameterizeSelection[] = []
  for (const g of groups) {
    const occurrences = g.checked
      .map((checked, i) => (checked ? g.item.occurrences[i]?.index : undefined))
      .filter((v): v is number => typeof v === 'number')
    if (occurrences.length) out.push({ variable: g.item.variable, text: g.item.text, kind: g.item.kind, occurrences })
  }
  return out
}

/** 行内差异：按公共前后缀切出被移除 / 新增 的片段，供界面高亮 */
export function diffLine(before: string, after: string): { prefix: string; removed: string; added: string; suffix: string } {
  let start = 0
  const minLen = Math.min(before.length, after.length)
  while (start < minLen && before[start] === after[start]) start++
  let endB = before.length
  let endA = after.length
  while (endB > start && endA > start && before[endB - 1] === after[endA - 1]) { endB--; endA-- }
  return { prefix: before.slice(0, start), removed: before.slice(start, endB), added: after.slice(start, endA), suffix: before.slice(endB) }
}

// ── 过程时间线 ──

export interface ParameterizeProcessState {
  started: boolean
  exactReceived: boolean
  exactCount: number
  variablesReceived: boolean
  /** AI 阶段开始的毫秒时间戳 */
  aiStartedAt: number | null
  aiDone: boolean
  aiError: string | null
  verdicts: ParameterizeVerdict[]
  /** 用户点击"停止 AI" */
  stopped: boolean
  complete: boolean
}

export type ProcessStepStatus = 'pending' | 'running' | 'done' | 'error' | 'skipped'

export interface ProcessStep {
  key: 'exact' | 'variables' | 'ai' | 'verify'
  title: string
  status: ProcessStepStatus
  detail: string
}

export function elapsedSeconds(since: number | null, now: number): number {
  return since === null ? 0 : Math.max(0, Math.floor((now - since) / 1000))
}

/** 过程时间线：精确匹配 → 发送变量 → AI 思考 → 校验；detail 为计数 / 已等待秒数 / 丢弃计数 */
export function buildProcessSteps(s: ParameterizeProcessState, now: number): ProcessStep[] {
  const exact: ProcessStep = { key: 'exact', title: '本地精确匹配', status: 'pending', detail: '' }
  const variables: ProcessStep = { key: 'variables', title: '发送环境变量给 AI', status: 'pending', detail: '' }
  const ai: ProcessStep = { key: 'ai', title: 'AI 思考中', status: 'pending', detail: '' }
  const verify: ProcessStep = { key: 'verify', title: '校验 AI 结果', status: 'pending', detail: '' }

  if (s.exactReceived) { exact.status = 'done'; exact.detail = `${s.exactCount} 条候选` } else if (s.started) exact.status = 'running'

  if (s.variablesReceived) { variables.status = 'done' } else if (s.complete) { variables.status = 'skipped'; variables.detail = '环境无变量，未调用 AI' }

  const aiPending = variables.status === 'done'
  if (s.stopped) { ai.status = 'skipped'; ai.detail = '已停止' }
  else if (s.aiError) { ai.status = 'error'; ai.detail = s.aiError }
  else if (s.aiDone) { ai.status = 'done'; ai.detail = `返回 ${s.verdicts.length} 条映射` }
  else if (aiPending) { ai.status = 'running'; ai.detail = `已等待 ${elapsedSeconds(s.aiStartedAt, now)} 秒` }

  if (s.stopped) { verify.status = 'skipped' }
  else if (s.aiError) { verify.status = 'skipped'; verify.detail = '未校验' }
  else if (s.aiDone) {
    verify.status = 'done'
    verify.detail = `采纳 ${s.verdicts.filter(v => v.accepted).length} 条 / 丢弃 ${s.verdicts.filter(v => !v.accepted).length} 条`
  } else if (aiPending) verify.status = 'pending'

  if (!aiPending && variables.status === 'skipped') { ai.status = 'skipped'; verify.status = 'skipped' }
  return [exact, variables, ai, verify]
}
