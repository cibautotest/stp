import type { BubbleStep } from './stepBubbles'

/**
 * 步骤级补充上下文前端纯逻辑（与后端 StepContexts.java 规则保持一致）。
 * 落库字段 step_contexts 为 JSON 稀疏对象：{"<nlp 非空行 0-based 序号>": "<context>"}。
 */
export const MAX_STEP_CONTEXT_LENGTH = 2000
export const MAX_STEP_CONTEXTS_JSON_LENGTH = 20000

export type StepContextIndexMap = Record<number, string>

/** nlp 的非空行（trim 后非空），与后端/引擎步骤序号一致 */
export function nonEmptyLines(nlp: string): string[] {
  return (nlp || '').split(/\r?\n/).map(line => line.trim()).filter(Boolean)
}

/** 宽松解析 step_contexts（展示/编辑用）：容忍非法项，trim 值、丢弃空值，返回数字序号映射 */
export function parseStepContexts(raw?: string | Record<string, string> | null): StepContextIndexMap {
  if (!raw) return {}
  let source: unknown = raw
  if (typeof raw === 'string') {
    if (!raw.trim()) return {}
    try {
      source = JSON.parse(raw)
    } catch {
      return {}
    }
  }
  if (!source || typeof source !== 'object' || Array.isArray(source)) return {}
  const out: StepContextIndexMap = {}
  for (const [key, value] of Object.entries(source as Record<string, unknown>)) {
    if (!/^\d+$/.test(key) || typeof value !== 'string') continue
    const text = value.trim()
    if (!text) continue
    out[Number(key)] = text
  }
  return out
}

/** 规范序列化：键按数字升序、trim、丢弃空值；空映射输出 '{}' */
export function serializeStepContexts(contexts: StepContextIndexMap): string {
  const entries = Object.entries(contexts || {})
    .map(([key, value]) => [Number(key), String(value ?? '').trim()] as const)
    .filter(([index, text]) => Number.isInteger(index) && index >= 0 && text.length > 0)
    .sort((a, b) => a[0] - b[0])
  if (!entries.length) return '{}'
  const out: Record<string, string> = {}
  for (const [index, text] of entries) out[String(index)] = text
  return JSON.stringify(out)
}

/** 步骤数组（按非空指令的 0-based 序号）→ 上下文映射 */
export function contextsFromSteps(steps: BubbleStep[]): StepContextIndexMap {
  const out: StepContextIndexMap = {}
  let index = 0
  for (const step of steps || []) {
    const instruction = (step?.instruction ?? '').trim()
    if (!instruction) continue
    const context = (step?.context ?? '').trim()
    if (context) out[index] = context
    index++
  }
  return out
}

/** 把序号映射的上下文挂到步骤上（按非空指令顺序一一对应） */
export function applyContextsToSteps(steps: BubbleStep[], contexts: StepContextIndexMap): BubbleStep[] {
  let index = 0
  return (steps || []).map(step => {
    if (!(step?.instruction ?? '').trim()) return step
    const context = contexts[index]
    index++
    const { context: _drop, ...rest } = step
    return context ? { ...rest, context } : rest
  })
}

/**
 * 行匹配迁移（与后端 StepContexts.migrate 算法一致）：
 * 完全相同的行保留；两锚点之间行数相等的修改区间按位置沿用原行；行数不等（插入/删除/拆分）丢弃该区间上下文。
 */
export function reconcileContextsByLines(
  oldLines: string[],
  oldContexts: StepContextIndexMap,
  newLines: string[],
): StepContextIndexMap {
  const out: StepContextIndexMap = {}
  if (!oldContexts || Object.keys(oldContexts).length === 0) return out
  const oldL = (oldLines || []).map(line => (line ?? '').trim())
  const newL = (newLines || []).map(line => (line ?? '').trim())
  const m = oldL.length
  const n = newL.length
  if (m === 0 || n === 0) return out

  const dp: number[][] = Array.from({ length: m + 1 }, () => new Array<number>(n + 1).fill(0))
  for (let i = m - 1; i >= 0; i--) {
    for (let j = n - 1; j >= 0; j--) {
      dp[i][j] = oldL[i] === newL[j] ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1])
    }
  }
  const anchors: Array<[number, number]> = []
  let i = 0
  let j = 0
  while (i < m && j < n) {
    if (oldL[i] === newL[j]) {
      anchors.push([i, j])
      i++
      j++
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      i++
    } else {
      j++
    }
  }
  anchors.push([m, n])

  const copy = (oldIndex: number, newIndex: number) => {
    const text = (oldContexts[oldIndex] ?? '').trim()
    if (text) out[newIndex] = text
  }
  let prevOld = -1
  let prevNew = -1
  for (const [oi, nj] of anchors) {
    const oldGap = oi - prevOld - 1
    const newGap = nj - prevNew - 1
    if (oldGap > 0 && oldGap === newGap) {
      for (let k = 0; k < oldGap; k++) copy(prevOld + 1 + k, prevNew + 1 + k)
    }
    if (oi < m) copy(oi, nj)
    prevOld = oi
    prevNew = nj
  }
  return out
}

/**
 * NLP 优化工作台：按后端返回的 sourceIndex（原始非空行 1-based）把原步骤上下文映射到输出步骤：
 * 1:1 或一行拆多条（多条共享同一 sourceIndex）都继承同一 context；无 sourceIndex 的步骤不带。
 * 若结果完全没有可用的 sourceIndex（如后端只返回 nlp 文本的兜底），按行匹配迁移兜底。
 */
export function attachContextsBySourceIndex(
  steps: BubbleStep[],
  originalLines: string[],
  originalContexts: StepContextIndexMap,
): BubbleStep[] {
  if (!originalContexts || Object.keys(originalContexts).length === 0) return steps
  const totalLines = originalLines.length
  const hasValidSource = steps.some(s =>
    typeof s.sourceIndex === 'number' && s.sourceIndex >= 1 && s.sourceIndex <= totalLines)
  if (!hasValidSource) {
    const newLines = steps.filter(s => (s.instruction ?? '').trim()).map(s => s.instruction.trim())
    const mapped = reconcileContextsByLines(originalLines, originalContexts, newLines)
    let index = 0
    return steps.map(step => {
      if (!(step.instruction ?? '').trim()) return step
      const context = mapped[index++]
      return context ? { ...step, context } : step
    })
  }
  return steps.map(step => {
    const sourceIndex = step.sourceIndex
    if (typeof sourceIndex !== 'number' || sourceIndex < 1) return step
    const context = originalContexts[sourceIndex - 1]
    return context ? { ...step, context } : step
  })
}

/** 单步上下文长度校验；通过返回 null */
export function validateStepContextText(text: string): string | null {
  const length = (text ?? '').trim().length
  if (length > MAX_STEP_CONTEXT_LENGTH) return `单个步骤上下文不能超过 ${MAX_STEP_CONTEXT_LENGTH} 字符`
  return null
}

/** 步骤数组的上下文整体校验（单步 2000 / 序列化 JSON 20000）；通过返回 null */
export function validateStepsContexts(steps: BubbleStep[]): string | null {
  let index = 0
  for (const step of steps || []) {
    if (!(step?.instruction ?? '').trim()) continue
    index++
    const error = validateStepContextText(step?.context ?? '')
    if (error) return `第 ${index} 步：${error}`
  }
  const json = serializeStepContexts(contextsFromSteps(steps))
  if (json.length > MAX_STEP_CONTEXTS_JSON_LENGTH) {
    return `步骤上下文总长度不能超过 ${MAX_STEP_CONTEXTS_JSON_LENGTH} 字符`
  }
  return null
}

/** 步骤数组 → 可直接提交的 stepContexts JSON 字符串（无上下文返回 undefined，避免提交空对象） */
export function stepContextsPayload(steps: BubbleStep[]): string | undefined {
  const json = serializeStepContexts(contextsFromSteps(steps))
  return json === '{}' ? undefined : json
}
