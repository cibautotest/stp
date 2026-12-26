import { nlpToSteps, type BubbleStep } from './stepBubbles'
import { contextsFromSteps, reconcileContextsByLines } from './stepContexts'

/**
 * 用例详情页的步骤气泡。
 * 操作类型（aiTap / aiInput …）只存在于 AI 优化的结果里，用例落库的只有一步一行的文本；
 * 所以把"文本 → 气泡"时的操作类型按会话记在 sessionStorage 里，同一次浏览里从创建页进详情仍能看到操作类型。
 */
export const CASE_STEPS_STORAGE_PREFIX = 'stp.caseSteps.'

type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

const memoryOf = () => {
  try {
    return typeof sessionStorage !== 'undefined' ? sessionStorage : null
  } catch {
    return null
  }
}

/**
 * 把一步一行的文本拆成气泡：指令与已知步骤相同的行沿用它的操作类型，
 * 其余行不标操作类型（method 为空），`批量填写：` 行按格式识别为 formFill。
 */
export function stepsFromText(nlp: string, known: BubbleStep[] = []): BubbleStep[] {
  const base = nlpToSteps(nlp, 'manual', { unlabeled: true })
  const methodOf = new Map(known.filter(s => s.method).map(s => [s.instruction, s.method]))
  // 上下文按行匹配迁移：文本相同的行保留；等长替换沿用原行；插入/删除/拆分区间丢弃
  const knownLines = known.filter(s => (s.instruction ?? '').trim()).map(s => s.instruction.trim())
  const knownContexts = contextsFromSteps(known)
  const nextLines = base.map(s => s.instruction.trim())
  const migrated = reconcileContextsByLines(knownLines, knownContexts, nextLines)
  return base.map((step, index) => ({
    ...step,
    method: step.method === 'formFill' ? step.method : (methodOf.get(step.instruction) ?? ''),
    ...(migrated[index] ? { context: migrated[index] } : {}),
  }))
}

/** 记住某个用例当前气泡的操作类型（只存 method / instruction）；没标操作类型的行也存，行数和顺序才能与文本对上 */
export function saveCaseSteps(caseId: string, steps: BubbleStep[], storage: StorageLike | null = memoryOf()): void {
  if (!storage || !caseId) return
  try {
    const data = steps
      .filter(s => s.instruction.trim())
      .map(s => ({ method: s.method ?? '', instruction: s.instruction }))
    storage.setItem(CASE_STEPS_STORAGE_PREFIX + caseId, JSON.stringify(data))
  } catch {
    // 存储满了或被禁用：操作类型标签丢失不影响功能
  }
}

/** 取回某个用例的气泡；没存过、内容损坏，或文本已经和存下的步骤对不上时返回 null */
export function loadCaseSteps(caseId: string, nlp: string, storage: StorageLike | null = memoryOf()): BubbleStep[] | null {
  if (!storage || !caseId) return null
  let raw: string | null = null
  try {
    raw = storage.getItem(CASE_STEPS_STORAGE_PREFIX + caseId)
  } catch {
    return null
  }
  if (!raw) return null
  let saved: unknown
  try {
    saved = JSON.parse(raw)
  } catch {
    return null
  }
  if (!Array.isArray(saved)) return null
  const known: BubbleStep[] = []
  for (const item of saved) {
    if (!item || typeof item !== 'object') continue
    const { method, instruction } = item as Record<string, unknown>
    if (typeof method !== 'string' || typeof instruction !== 'string') continue
    known.push({ id: `saved-${known.length}`, method, instruction, status: 'optimized', issues: [], source: 'ai' })
  }
  const steps = stepsFromText(nlp, known)
  // 文本行数或顺序和存下的步骤对不上，说明文本在别处改过：操作类型已不可信
  if (steps.length !== known.length || steps.some((s, i) => s.instruction !== known[i].instruction)) return null
  return steps.map(s => ({ ...s, source: 'ai' as const }))
}
