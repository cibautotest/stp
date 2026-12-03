import request from './axios'

// ── NLP 自动参数化（本地精确匹配 + AI 语义补充） ──

export type ParameterizeKind = 'exact' | 'disambiguate' | 'semantic'

export interface ParameterizeOccurrence {
  /** 该片段在 NLP 中的第几次出现（0 起，apply 用同一规则定位） */
  index: number
  /** 所在行号（1 起） */
  line: number
  /** 所在行原文 */
  before: string
  /** 所在行替换为 ${variable} 后 */
  after: string
}

export interface ParameterizeItem {
  id: string
  variable: string
  kind: ParameterizeKind
  /** 原文片段 */
  text: string
  /** 变量当前值 */
  value: string | null
  /** 变量描述 */
  description: string | null
  /** disambiguate 时的全部候选变量 */
  candidates?: string[] | null
  occurrences: ParameterizeOccurrence[]
}

export interface ParameterizeProposal {
  environmentId?: string | null
  environmentName?: string | null
  /** AI 不可用时的原因（非空表示仅返回了精确匹配） */
  aiSkipped?: string | null
  items: ParameterizeItem[]
}

export interface ParameterizeSelection {
  variable: string
  text: string
  kind: ParameterizeKind
  /** 勾选的出现序号（来自 propose 响应） */
  occurrences: number[]
}

export interface ParameterizeApplyResult {
  nlp: string
  yaml: string | null
  nlpReplaced: number
  yamlReplaced: number
}

/** AI 一条映射的校验结论 */
export interface ParameterizeVerdict {
  /** mapping = 语义映射；disambiguate = 同值选变量 */
  type: 'mapping' | 'disambiguate'
  variable: string | null
  text: string | null
  accepted: boolean
  /** 丢弃原因（采纳时为 null） */
  reason: string | null
}

/** 发给 AI 的变量信息 */
export interface ParameterizeVariableInfo {
  name: string
  description: string | null
  valueIncluded: boolean
}

export interface ParameterizeStreamEvents {
  /** 精确匹配结果（毫秒级到达） */
  exact?: (items: ParameterizeItem[], elapsedMs: number) => void
  /** 发给 AI 的变量清单 */
  variables?: (variables: ParameterizeVariableInfo[], elapsedMs: number) => void
  /** AI 思考增量 */
  reasoning?: (delta: string) => void
  /** AI 映射与校验结论；error 非空表示 AI 不可用 */
  ai?: (payload: { verdicts: ParameterizeVerdict[]; error?: string; raw?: string; elapsedMs: number }) => void
  complete?: (proposal: ParameterizeProposal) => void
}

/** 计算替换候选；AI 不可用时后端降级为仅精确匹配（aiSkipped 非空） */
export const proposeParameterization = (data: { projectId: string; environmentId: string; nlp: string }) =>
  request.post<ParameterizeProposal>('/platform/parameterize/propose', data)

/**
 * 流式版：一次 SSE 连接看完整个过程（exact → variables → reasoning* → ai → complete）。
 * resolve 最终提案；abort 后 reject AbortError；服务端 error 事件 reject Error。
 */
export const streamParameterization = (
  data: { projectId: string; environmentId: string; nlp: string },
  events: ParameterizeStreamEvents,
  signal?: AbortSignal,
): Promise<ParameterizeProposal> => new Promise((resolve, reject) => {
  let reader: ReadableStreamDefaultReader<Uint8Array> | null = null
  const finish = (err?: unknown, proposal?: ParameterizeProposal) => {
    reader?.cancel().catch(() => {})
    if (err) reject(err); else resolve(proposal as ParameterizeProposal)
  }
  const run = async () => {
    const res = await fetch('/api/platform/parameterize/stream', {
      method: 'POST',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(data),
      signal,
    })
    if (!res.ok || !res.body) throw new Error(await res.text() || '参数化请求失败')
    reader = res.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''
    let complete: ParameterizeProposal | undefined
    for (;;) {
      const { value, done } = await reader.read()
      buffer += decoder.decode(value || new Uint8Array(), { stream: !done })
      const chunks = buffer.split(/\r?\n\r?\n/)
      buffer = chunks.pop() || ''
      for (const chunk of chunks) {
        const name = chunk.match(/^event:\s*(.+)$/m)?.[1]
        const raw = chunk.match(/^data:\s*([\s\S]*)$/m)?.[1] || ''
        if (name === 'ping' || name === 'started') continue
        let payload: any = raw
        try { payload = JSON.parse(raw) } catch { /* 纯文本事件 */ }
        if (name === 'exact') events.exact?.(payload.items || [], payload.elapsedMs || 0)
        else if (name === 'variables') events.variables?.(payload.variables || [], payload.elapsedMs || 0)
        else if (name === 'reasoning') events.reasoning?.(payload.delta || '')
        else if (name === 'ai') events.ai?.(payload)
        else if (name === 'complete') complete = payload
        else if (name === 'error') throw new Error(typeof payload === 'string' ? payload : (payload?.error || '参数化失败'))
      }
      if (complete) return finish(undefined, complete)
      if (done) break
    }
    if (complete) finish(undefined, complete); else finish(new Error('连接已结束但未收到结果'))
  }
  run().catch(err => finish(err))
})

/** 按勾选的映射套用到 NLP（仅勾选处）与 YAML（全部出现处）；纯函数，不调 AI */
export const applyParameterization = (data: { nlp: string; yamlScript?: string | null; selections: ParameterizeSelection[] }) =>
  request.post<ParameterizeApplyResult>('/platform/parameterize/apply', data)
