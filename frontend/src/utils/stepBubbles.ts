import type { NlpOptimizeResult, NlpOptimizeStep } from '@/api/nlp'

/**
 * 步骤气泡的纯逻辑：优化结果 ↔ 气泡列表 ↔ "一步一行"NLP 文本的相互转换。
 * 不依赖组件，便于单测。气泡上的编辑最终都回写到 NLP 文本，NLP 文本始终是落库的唯一内容。
 */

export type BubbleStatus = 'optimized' | 'needs_confirmation' | 'manual_review'

export interface BubbleSegment {
  type: 'text' | 'parameter'
  text: string
  name?: string
}

export interface BubbleStep {
  id: string
  /** Midscene 操作类型（aiInput / aiTap / aiAssert …） */
  method: string
  /** 步骤指令，同时就是 NLP 里的一行 */
  instruction: string
  status: BubbleStatus
  issues: string[]
  /** ai：由优化服务产出；manual：由用户输入的 NLP 按行拆出 */
  source: 'ai' | 'manual'
}

/** 形如 ${名称} 的占位符；前面带反斜杠的 \${…} 是转义，不算参数 */
const PLACEHOLDER_RE = /\\\$\{[^}]*\}|\$\{[^}]+\}/g
const PARAMETER_RE = /^\$\{([^}]+)\}$/
const DYNAMIC_PREFIX_RE = /^\s*[【\[]动态[】\]]/

export function tokenizeInstruction(text: string): BubbleSegment[] {
  const out: BubbleSegment[] = []
  let last = 0
  for (const match of text.matchAll(PLACEHOLDER_RE)) {
    const raw = match[0]
    const start = match.index ?? 0
    if (start > last) out.push({ type: 'text', text: text.slice(last, start) })
    const name = PARAMETER_RE.exec(raw)?.[1]
    out.push(name ? { type: 'parameter', text: raw, name } : { type: 'text', text: raw })
    last = start + raw.length
  }
  if (last < text.length) out.push({ type: 'text', text: text.slice(last) })
  return out
}

/** 步骤里引用的参数名，按出现顺序去重 */
export function parametersOf(text: string): string[] {
  const names: string[] = []
  for (const seg of tokenizeInstruction(text)) {
    if (seg.type === 'parameter' && seg.name && !names.includes(seg.name)) names.push(seg.name)
  }
  return names
}

export function isDynamicInstruction(text: string): boolean {
  return DYNAMIC_PREFIX_RE.test(text)
}

/** 一步不能跨行：编辑时输入的换行压成空格 */
export function normalizeInstruction(text: string): string {
  return text.replace(/\s*[\r\n]+\s*/g, ' ').trim()
}

export function stepsToNlp(steps: BubbleStep[]): string {
  return steps.map(s => s.instruction.trim()).filter(Boolean).join('\n')
}

let manualSeq = 0

export function nlpToSteps(nlp: string, source: BubbleStep['source'] = 'manual'): BubbleStep[] {
  return nlp
    .split(/\r?\n/)
    .map(line => line.trim())
    .filter(Boolean)
    .map(instruction => ({
      id: `${source}-${Date.now().toString(36)}-${manualSeq++}`,
      method: 'aiAct',
      instruction,
      status: 'optimized' as BubbleStatus,
      issues: [],
      source,
    }))
}

const STATUS_SET: BubbleStatus[] = ['optimized', 'needs_confirmation', 'manual_review']

/** 优化结果 → 气泡列表；后端没给出结构化步骤时按 nlp 文本拆行兜底 */
export function resultToSteps(result: NlpOptimizeResult): BubbleStep[] {
  const raw = Array.isArray(result?.steps) ? result.steps : []
  if (raw.length === 0) return nlpToSteps(result?.nlp || '', 'ai')
  return raw.map((s: NlpOptimizeStep, index) => {
    const instruction = normalizeInstruction(s?.instruction ?? '')
    const status = STATUS_SET.includes(s?.status as BubbleStatus) ? (s?.status as BubbleStatus) : 'needs_confirmation'
    return {
      id: `ai-${s?.stepId ?? index}-${index}`,
      method: s?.operationMethod?.trim() || 'aiAct',
      instruction,
      status: instruction ? status : 'manual_review',
      issues: Array.isArray(s?.issues) ? s.issues.filter(Boolean) : [],
      source: 'ai' as const,
    }
  })
}

/** 移动步骤，返回新数组；越界或原位移动时返回等价数组 */
export function moveStep<T>(steps: T[], from: number, to: number): T[] {
  if (from === to || from < 0 || to < 0 || from >= steps.length || to >= steps.length) return [...steps]
  const next = [...steps]
  const [moved] = next.splice(from, 1)
  next.splice(to, 0, moved)
  return next
}
