import request from './axios'
import type { TestCase, BatchExecuteResult, BatchProgress, CaseCacheShard, PlaceholderResolution } from '@/types'
import type { ExecutionStatus } from '@/utils/executionPolling'

// 获取所有用例 - 后端直接返回数组
export const getCases = () => {
  return request.get<TestCase[]>('/platform/cases')
}

export interface CaseDirectory { id: string; projectId: string; parentId?: string; name: string }
export const getCaseDirectories = (projectId: string) => request.get<CaseDirectory[]>('/platform/case-directories', { params: { projectId } })
export const createCaseDirectory = (data: { projectId: string; parentId?: string; name: string }) => request.post<CaseDirectory>('/platform/case-directories', data)
export const updateCaseDirectory = (id: string, data: { name: string; parentId?: string | null }) => request.put<CaseDirectory>(`/platform/case-directories/${encodeURIComponent(id)}`, data)
export const deleteCaseDirectory = (id: string) => request.delete(`/platform/case-directories/${encodeURIComponent(id)}`)

// ── 登录方式（按项目维度，跨用例复用） ──
export type LoginMethodType = 'none' | 'cas' | 'local'
export interface LoginMethod {
  id: string
  projectId: string
  name: string
  type: LoginMethodType
  loginUrl?: string
  roleName?: string
  username?: string
  password?: string
  stepsNlp?: string
  yamlScript?: string
  cacheStatus?: 'uncached' | 'cached'
  /** 是否启用统一登录：1 启用（默认）/ 0 禁用（由用例脚本自行登录） */
  enabled?: number
}
export const getLoginMethods = (projectId: string) => request.get<LoginMethod[]>('/platform/login-methods', { params: { projectId } })
export const createLoginMethod = (data: Omit<LoginMethod, 'id' | 'cacheStatus'>) => request.post<LoginMethod>('/platform/login-methods', data)
export const updateLoginMethod = (id: string, data: Partial<LoginMethod>) => request.put<LoginMethod>(`/platform/login-methods/${encodeURIComponent(id)}`, data)
export const deleteLoginMethod = (id: string) => request.delete(`/platform/login-methods/${encodeURIComponent(id)}`)

// 创建用例 - 与后端 TestCase 实体匹配
export const createCase = (data: {
  projectId: string
  directoryId: string
  loginMethodId?: string
  name: string
  description?: string
  nlp: string
  /** 步骤级补充上下文 JSON 稀疏对象（键为 nlp 非空行 0-based 序号） */
  stepContexts?: string
  /** 统一步骤列表 JSON 数组字符串（唯一真相源）；nlp 由其派生 */
  steps?: string
  yamlFlow?: string
  /** 用例自己的执行环境 */
  environmentId?: string
  /** 目标网址（不用登录时必填；执行时优先于 YAML 的 web.url） */
  url?: string
  executionMode?: 'NLP' | 'YAML' | 'CODE'
  /** 请求侧标记：nlp 已由统一 NLP 优化服务产出，创建时不再二次标准化 */
  nlpOptimized?: boolean
  /** 用例变量 JSON 字符串（嵌套对象，规则同环境变量），引用写法 ${case.路径} */
  caseVariables?: string
  /** 用例变量来源 JSON 字符串（变量路径 → manual / import） */
  caseVariableSources?: string
  aiConfig?: any
}) => {
  return request.post<TestCase>('/platform/cases', data)
}

// 更新用例 - 后端不支持，保留接口
export const updateCase = (id: string, data: Partial<TestCase>) => {
  return request.put<TestCase>(`/platform/cases/${encodeURIComponent(id)}`, data)
}

// 删除用例
export const deleteCase = (id: string) => {
  return request.delete<{ success: boolean }>(`/platform/cases/${encodeURIComponent(id)}`)
}

// 执行已有用例 - 调用 POST /api/platform/execute/cases/{id}
export type ExecutionMode = 'NLP' | 'YAML' | 'CODE'
export interface ExecuteOptions {
  /** 环境 ID（空 → 项目当前环境） */
  environmentId?: string | null
  /** 参数覆盖值（留空 = 不覆盖） */
  params?: Record<string, string>
  /** 本次执行临时使用的登录账户：不传 / null = 不覆盖（按用例绑定或环境默认）；空串 = 本次不登录；其余 = 账户 id */
  loginMethodId?: string | null
  /** Midscene 深度定位（true = 开启；不带 = 关闭） */
  deepLocate?: boolean
  /** Midscene 每步重规划次数上限（1–50）；不带 = 默认 */
  replanningCycleLimit?: number
  /** 执行方式：平台节点 / 本地执行机；不带 = 按用例执行配置或用户地址默认规则 */
  dispatchMode?: 'PLATFORM' | 'LOCAL'
}
export const executeCase = (id: string, customYaml?: string, headless?: boolean, executionMode: ExecutionMode = 'NLP', options?: ExecuteOptions) => {
  return request.post<{ caseId: string; executionId: string; reportId?: number | null }>(`/platform/execute/cases/${encodeURIComponent(id)}`, {
    customYaml: customYaml || '',
    headless,
    executionMode,
    environmentId: options?.environmentId || undefined,
    params: options?.params && Object.keys(options.params).length ? options.params : undefined,
    // 空串有含义（本次不登录），不能用 || undefined 吞掉
    loginMethodId: options?.loginMethodId ?? undefined,
    deepLocate: options?.deepLocate === true ? true : undefined,
    replanningCycleLimit: typeof options?.replanningCycleLimit === 'number' ? options.replanningCycleLimit : undefined,
    dispatchMode: options?.dispatchMode || undefined
  })
}

// 获取单个用例
export const getCase = (id: string) => {
  return request.get<TestCase>(`/platform/cases/${encodeURIComponent(id)}`)
}
export const getCaseCache = (id: string) => request.get<string>(`/platform/cases/${encodeURIComponent(id)}/cache`, { responseType: 'text' })

// 用例缓存：单一缓存 + 各环境分片缓存（含占位符的用例按环境保存）
export const getCaseCaches = (id: string) =>
  request.get<{ caseId: string; cacheContent: string; shards: CaseCacheShard[] }>(`/platform/cases/${encodeURIComponent(id)}/caches`)

// 删除缓存：单一基础缓存 / 单个环境分片 / 全部缓存（基础 + 所有分片）
export const deleteCaseBaseCache = (id: string) =>
  request.delete<{ success: boolean }>(`/platform/cases/${encodeURIComponent(id)}/cache`)

export const deleteCaseCacheShard = (id: string, cacheKey: string) =>
  request.delete<{ success: boolean }>(`/platform/cases/${encodeURIComponent(id)}/caches/${encodeURIComponent(cacheKey)}`)

export const deleteAllCaseCaches = (id: string) =>
  request.delete<{ success: boolean }>(`/platform/cases/${encodeURIComponent(id)}/caches`)

// 占位符来源分析：返回每个 ${路径} 的取值、来源（override > env）与未解析项
export interface ResolvePlaceholdersRequest {
  projectId: string
  environmentId?: string | null
  /** 用例变量 JSON 字符串（页面草稿） */
  caseVariables?: string | null
  /** 参与扫描的文本（nlp / yaml / script / url / 登录方式字段） */
  texts?: string[]
}
export const resolvePlaceholders = (data: ResolvePlaceholdersRequest) =>
  request.post<PlaceholderResolution>('/platform/params/resolve', data)

// 最终下发执行机的 Midscene 脚本预览（后端按执行链路组装：剔除登录 task / 剥离登录前缀 / 提取 targetUrl / 登录 YAML 模板）
export interface FinalScriptPreview {
  executionMode: ExecutionMode
  yamlScript?: string
  nlp?: string
  script?: string
  scriptStatus?: 'NONE' | 'RECORDED' | 'STALE'
  targetUrl?: string
  headless?: boolean
  timeout?: number
  loginMethod?: {
    id: string
    type: LoginMethodType
    loginUrl?: string
    username?: string
    password?: string
    stepsNlp?: string
    yamlScript?: string
  }
  loginYamlPreview?: string
  warnings?: string[]
}
export const getFinalScript = (id: string) => request.get<FinalScriptPreview>(`/platform/cases/${encodeURIComponent(id)}/final-script`)
// 批量标准化项目下存量用例的 NLP 步骤说明
export const standardizeBatch = (projectId: string) => request.post<{ total: number; changed: number; failed: number }>('/platform/cases/standardize-batch', null, { params: { projectId } })

// 创建用例并异步执行
export const createAndExecute = (data: {
  projectId: string
  directoryId: string
  loginMethodId?: string
  name: string
  description?: string
  nlp: string
  customYaml?: string
  headless?: boolean
  executionMode?: ExecutionMode
  environmentId?: string | null
}) => {
  return request.post<{ caseId: string; executionId: string | null; reportId?: number | null; success: boolean; error?: string }>('/platform/execute/create-and-execute', data)
}

// 调试当前草稿：仅执行，不创建测试用例。
export const debugExecute = (data: { projectId: string; name?: string; nlp: string; stepContexts?: string; yamlScript?: string; headless?: boolean; executionMode?: ExecutionMode; environmentId?: string | null; params?: Record<string, string> }) => {
  return request.post<{ executionId: string; status: string }>('/platform/execute/debug', data)
}
export const cancelDebugExecute = (executionId: string) => request.post(`/platform/execute/debug/${encodeURIComponent(executionId)}/cancel`)

// 查询执行状态（平台转发到实际执行机）。轮询期间失败不弹全局提示，由轮询器统一给出结论。
export const getExecutionStatus = (executionId: string) => {
  return request.get<ExecutionStatus>(`/platform/execute/${encodeURIComponent(executionId)}/status`, { skipErrorToast: true })
}

// 批量执行用例（可指定环境；空 → 各用例项目的当前环境）
export const batchExecuteCases = (caseIds: string[], environmentId?: string | null) => {
  return request.post<BatchExecuteResult>('/platform/execute/batch', { caseIds, environmentId: environmentId || undefined })
}

// 查询批量执行进度
export const getBatchProgress = (batchId: string) => {
  return request.get<BatchProgress>(`/platform/execute/batch/${batchId}/progress`)
}

// NLP → Action 步骤拆解
export interface ActionStep {
  type: string
  prompt: string
  value?: string
  dynamic?: boolean // 动态内容（验证码/日期/随机值等）→ 生成 YAML 时输出 cacheable: false
}
export const nlpToActions = (nlp: string) => {
  return request.post<ActionStep[]>('/platform/cases/nlp-to-actions', { nlp })
}

export const streamNlpToYaml = async (
  nlp: string,
  onChunk: (chunk: string) => void,
  onReasoning?: (chunk: string) => void,
  stepContexts?: string,
): Promise<string> => {
  const body: Record<string, unknown> = { nlp }
  if (stepContexts && stepContexts !== '{}') body.stepContexts = stepContexts
  const response = await fetch('/api/platform/cases/nlp-to-yaml/stream', {
    method: 'POST',
    credentials: 'include',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  })
  if (!response.ok || !response.body) throw new Error(await response.text() || '脚本生成请求失败')
  const reader = response.body.getReader(); const decoder = new TextDecoder(); let buffer = ''; let complete = ''
  while (true) {
    const { value, done } = await reader.read(); buffer += decoder.decode(value || new Uint8Array(), { stream: !done })
    const events = buffer.split(/\r?\n\r?\n/); buffer = events.pop() || ''
    for (const event of events) { const name = event.match(/^event:\s*(.+)$/m)?.[1]; const data = event.match(/^data:\s*([\s\S]*)$/m)?.[1] || ''; if (name === 'chunk') onChunk(data); else if (name === 'reasoning') onReasoning?.(data); else if (name === 'complete') complete = data; else if (name === 'error') throw new Error(data) }
    if (done) break
  }
  return complete
}

/** 流式生成统一步骤列表（保守结构化；AI 失败后端降级为机械 act 步）。返回步骤 JSON 数组字符串。 */
export const streamNlpToSteps = async (
  nlp: string,
  onChunk?: (chunk: string) => void,
  onReasoning?: (chunk: string) => void,
  onFallback?: (msg: string) => void,
): Promise<string> => {
  const response = await fetch('/api/platform/cases/nlp-to-steps/stream', {
    method: 'POST',
    credentials: 'include',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ nlp })
  })
  if (!response.ok || !response.body) throw new Error(await response.text() || '步骤生成请求失败')
  const reader = response.body.getReader(); const decoder = new TextDecoder(); let buffer = ''; let complete = ''
  while (true) {
    const { value, done } = await reader.read(); buffer += decoder.decode(value || new Uint8Array(), { stream: !done })
    const events = buffer.split(/\r?\n\r?\n/); buffer = events.pop() || ''
    for (const event of events) {
      const name = event.match(/^event:\s*(.+)$/m)?.[1]; const data = event.match(/^data:\s*([\s\S]*)$/m)?.[1] || ''
      if (name === 'chunk') onChunk?.(data)
      else if (name === 'reasoning') onReasoning?.(data)
      else if (name === 'fallback') onFallback?.(data)
      else if (name === 'complete') complete = data
      else if (name === 'error') throw new Error(data)
    }
    if (done) break
  }
  return complete
}

// ── 变量引用（只与叶子路径有关，与环境无关） ──
export interface VariableUsageCase {
  caseId: string
  caseName: string
  executionMode?: string
  directoryId?: string
}

export interface VariableUsageResponse {
  /** 变量路径 → 引用它的用例 */
  usages: Record<string, VariableUsageCase[]>
  /** 有引用的路径数 */
  paths: number
}

export const getVariableUsage = (projectId: string) =>
  request.get<VariableUsageResponse>('/platform/cases/variable-usage', { params: { projectId } })

/** 重建项目内用例的引用索引（历史数据补齐 / 漂移兜底） */
export const rebuildVariableRefs = (projectId: string) =>
  request.post<{ updated: number }>('/platform/cases/rebuild-variable-refs', null, { params: { projectId } })