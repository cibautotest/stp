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
  /** Midscene 操作类型（aiInput / aiTap / aiAssert …）；formFill = 表单批量填写（结构化任务）；空字符串 = 未知（气泡不显示操作类型） */
  method: string
  /** 步骤指令，同时就是 NLP 里的一行 */
  instruction: string
  /** 步骤级补充上下文：仅作为该步 Midscene 提示，不进入业务描述（NLP）文本 */
  context?: string
  /** NLP 优化结果对应的原始步骤行号（1-based，仅优化结果气泡携带，用于上下文回挂） */
  sourceIndex?: number
  status: BubbleStatus
  issues: string[]
  /** ai：由优化服务产出；manual：由用户输入的 NLP 按行拆出 */
  source: 'ai' | 'manual'
}

/** 气泡上操作类型旁的中文说明；没登记的方法只显示方法名 */
export const METHOD_LABELS: Record<string, string> = {
  aiTap: '点击',
  aiInput: '输入',
  aiClearInput: '清空输入框',
  aiKeyboardPress: '按键',
  aiScroll: '滚动',
  aiHover: '悬停',
  aiDoubleClick: '双击',
  aiRightClick: '右键',
  aiAssert: '验证页面状态',
  aiWaitFor: '等待页面状态',
  sleep: '固定等待',
  aiAct: 'AI 操作',
  uploadFile: '上传文件',
  downloadFile: '下载文件',
  assertFile: '断言文件',
  formFill: '表单批量填写',
}

export const FORM_FILL_METHOD = 'formFill'

export interface BubbleFormFillAction {
  type: 'input' | 'select' | 'check' | 'uncheck' | 'radio'
  field: string
  value: string
}

/** 批量填写步骤描述语法（与后端 FormFillInstruction、执行引擎 form-fill.ts 一致） */
const FORM_FILL_HEAD_RE = /^\s*(?:[【\[]动态[】\]]\s*)?批量填写\s*[：:]/
const FORM_FILL_ACTION_RE = /^(输入|选择|勾选|取消勾选|单选)\[(.+?)\](?:=(.*))?$/
/** 取值里又出现"动作[字段]"：多半是逗号分隔的多个字段被写进了同一个取值，与后端、引擎一样不接受 */
const FORM_FILL_ACTION_IN_VALUE_RE = /(输入|选择|勾选|取消勾选|单选)\[/
const FORM_FILL_TYPE: Record<string, BubbleFormFillAction['type']> = {
  输入: 'input', 选择: 'select', 勾选: 'check', 取消勾选: 'uncheck', 单选: 'radio',
}
/** 字段动作类型在气泡上的说明 */
export const FORM_FILL_TYPE_LABELS: Record<BubbleFormFillAction['type'], string> = {
  input: '输入', select: '选择', check: '勾选', uncheck: '取消勾选', radio: '单选',
}

/** 是不是「批量填写：…」步骤 */
export function isFormFillInstruction(text: string): boolean {
  return FORM_FILL_HEAD_RE.test(text ?? '')
}

/** 解析批量填写步骤里的字段动作；不是这个格式或格式不对时返回 null */
export function parseFormFill(text: string): BubbleFormFillAction[] | null {
  if (!isFormFillInstruction(text)) return null
  const body = text.trim().replace(FORM_FILL_HEAD_RE, '')
  if (!body) return null
  const actions: BubbleFormFillAction[] = []
  for (const part of body.split(/[；;]/).map(s => s.trim()).filter(Boolean)) {
    const m = FORM_FILL_ACTION_RE.exec(part)
    if (!m) return null
    if (FORM_FILL_ACTION_IN_VALUE_RE.test(m[3] ?? '')) return null
    actions.push({ type: FORM_FILL_TYPE[m[1]], field: m[2].trim(), value: (m[3] ?? '').trim() })
  }
  return actions.length ? actions : null
}

/** 气泡里的批量填写字段行；不是合规的批量填写步骤时为空 */
export function formFillRows(step: Pick<BubbleStep, 'instruction'>): BubbleFormFillAction[] {
  return parseFormFill(step.instruction) ?? []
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

/**
 * 一步一行的文本 → 气泡。
 * options.unlabeled：普通行不标操作类型（method 为空），用于操作类型未知的文本（如已落库的用例描述）。
 */
export function nlpToSteps(nlp: string, source: BubbleStep['source'] = 'manual', options: { unlabeled?: boolean } = {}): BubbleStep[] {
  return nlp
    .split(/\r?\n/)
    .map(line => line.trim())
    .filter(Boolean)
    .map(instruction => ({
      id: `${source}-${Date.now().toString(36)}-${manualSeq++}`,
      // 「批量填写：…」行本身就是结构化步骤，按 formFill 气泡展示
      method: parseFormFill(instruction) ? FORM_FILL_METHOD : (options.unlabeled ? '' : 'aiAct'),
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
    const method = s?.operationMethod?.trim() || 'aiAct'
    return {
      id: `ai-${s?.stepId ?? index}-${index}`,
      method: parseFormFill(instruction) ? FORM_FILL_METHOD : method,
      instruction,
      ...(typeof s?.sourceIndex === 'number' ? { sourceIndex: s.sourceIndex } : {}),
      status: instruction ? status : 'manual_review',
      issues: Array.isArray(s?.issues) ? s.issues.filter(Boolean) : [],
      source: 'ai' as const,
    }
  })
}

/**
 * 用户已确认（AI 优化「应用」/ 智能参数化「采纳」）后的步骤：状态归为 optimized、清空 issue。
 * 采纳即代表用户已逐条看过并接受，详情页不该再挂「需人工检查 / 待确认」标红与报错文案；
 * 空指令的步骤没有可执行内容，仍保留需人工处理标记。
 */
export function confirmSteps(steps: BubbleStep[]): BubbleStep[] {
  return steps.map(step => ({
    ...step,
    status: step.instruction.trim() ? 'optimized' : 'manual_review',
    issues: [],
  }))
}

/** 移动步骤，返回新数组；越界或原位移动时返回等价数组 */
export function moveStep<T>(steps: T[], from: number, to: number): T[] {
  if (from === to || from < 0 || to < 0 || from >= steps.length || to >= steps.length) return [...steps]
  const next = [...steps]
  const [moved] = next.splice(from, 1)
  next.splice(to, 0, moved)
  return next
}

export type DropPosition = 'before' | 'after'

/** 在指定位置插入步骤，返回新数组（不修改原数组）；位置越界时收敛到首/尾 */
export function insertStep<T>(steps: T[], at: number, step: T): T[] {
  const pos = Number.isFinite(at) ? Math.max(0, Math.min(steps.length, Math.trunc(at))) : steps.length
  return [...steps.slice(0, pos), step, ...steps.slice(pos)]
}

/** 拖拽放置：把 from 处的步骤插到 over 处的前/后，返回新数组 */
export function dropStep<T>(steps: T[], from: number, over: number, position: DropPosition): T[] {
  if (from === over || from < 0 || over < 0 || from >= steps.length || over >= steps.length) return [...steps]
  const to = position === 'before'
    ? (over > from ? over - 1 : over)
    : (over > from ? over : over + 1)
  return moveStep(steps, from, to)
}
