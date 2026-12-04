import type { NlpOptimizeCandidate, NlpOptimizeOption } from '@/api/nlp'

/**
 * AI 优化结果里"推测出来的参数"的候选切换。
 * 后端把最可能的结果直接替换进步骤并标为待确认，这里负责用户点击后的换绑：
 * 所有步骤里的 ${旧变量} 一起换成 ${新变量}，同时清掉对应的"推测结果"提示。
 */
export interface PickableStep {
  instruction: string
  status: string
  issues: string[]
}

/** 后端给推测参数写的提示：参数 ${变量} 是推测结果，点击可更换 */
const GUESS_ISSUE = /参数 \$\{([^}]+)\} 是推测结果/

/** 只匹配完整的 ${name}，不匹配转义的 \${name}，也不把 a 匹配进 a.b */
const tokenRegex = (name: string) =>
  new RegExp(`(?<!\\\\)\\$\\{${name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\}`, 'g')

const isGuessIssue = (issue: string, name: string) => {
  const m = GUESS_ISSUE.exec(issue)
  return !!m && m[1] === name
}

/** 把所有步骤里的 ${from} 换成 ${to}；from === to 时只清除推测提示（相当于确认） */
export function rebindParameter<T extends PickableStep>(steps: T[], from: string, to: string): T[] {
  const token = tokenRegex(from)
  return steps.map(step => {
    if (!token.test(step.instruction)) return step
    const issues = step.issues.filter(issue => !isGuessIssue(issue, from))
    // 没有其它问题（低置信度、未知操作类型等都会留在 issues 里）才恢复为已优化
    const status = step.status === 'needs_confirmation' && issues.length === 0 ? 'optimized' : step.status
    return { ...step, instruction: step.instruction.replace(token, `\${${to}}`), issues, status }
  })
}

/**
 * 更新候选：当前变量换成 to；to 不在候选里（自定义）时加到第一位，原来的选择留在后面可切回。
 * from === to 表示用户确认了推测结果，只标记已确认。
 */
export function rebindCandidate(candidates: NlpOptimizeCandidate[], from: string, to: string): NlpOptimizeCandidate[] {
  return candidates.map(candidate => {
    if (candidate.variable !== from) return candidate
    const chosen = candidate.options.find(option => option.variable === to)
    const head: NlpOptimizeOption = chosen || { variable: to, value: null, source: 'custom' }
    return {
      ...candidate,
      variable: to,
      confirmed: true,
      options: [head, ...candidate.options.filter(option => option.variable !== to)],
    }
  })
}

/** 某个变量当前的候选（按可能性排序）；不是推测参数时返回 null */
export function optionsFor(candidates: NlpOptimizeCandidate[] | null | undefined, name: string): NlpOptimizeOption[] | null {
  return candidates?.find(candidate => candidate.variable === name)?.options ?? null
}

/** 还没确认过的推测变量 */
export function unconfirmedNames(candidates: NlpOptimizeCandidate[] | null | undefined): string[] {
  return (candidates || []).filter(candidate => !candidate.confirmed).map(candidate => candidate.variable)
}

const VARIABLE_PATH = /^[^\s${}[\].]+(?:\.[^\s${}[\].]+|\[\d+\])*$/

/** 自定义变量名的格式校验：段之间用 . 或 [n] 连接，不能出现空白和占位符符号 */
export function isValidVariablePath(path: string): boolean {
  return VARIABLE_PATH.test(path)
}
