import request from './axios'
import { postSse } from '@/utils/sseStream'

/** 统一 NLP 优化服务：POST /platform/nlp/optimize（后端 NlpOptimizeResult） */
export type NlpOptimizeMode = 'full' | 'rewrite'

export interface NlpOptimizeSegment {
  type: 'text' | 'parameter' | 'escape'
  text: string
  name?: string
}

/** 批量填写步骤（operationMethod=formFill）里的一个字段动作 */
export interface NlpFormFillAction {
  type: 'input' | 'select' | 'check' | 'uncheck' | 'radio'
  field: string
  value: string
}

export interface NlpOptimizeStep {
  stepId?: number
  sourceIndex?: number
  sequence?: number
  operationMethod?: string
  operationType?: string
  target?: string
  instruction?: string
  dynamic?: boolean
  informationSource?: string
  confidence?: number
  status?: string
  issues?: string[]
  parameters?: string[]
  segments?: NlpOptimizeSegment[]
  /** operationMethod=formFill 时由后端从指令解析出的结构化动作 */
  actions?: NlpFormFillAction[]
  /** false = 该行是原文透传 / 回退（动态、文件、批量填写行或未优化的原步骤），不计入采纳率分母 */
  aiProduced?: boolean
}

/** 推测替换的一个候选变量（按可能性排序，第一个是当前使用的） */
export interface NlpOptimizeOption {
  variable: string
  /** 变量在所选环境里的当前值 */
  value?: string | null
  /** exact（值逐字匹配）/ ai（模型判断）/ rule（规则兜底）/ custom（用户自定义，仅前端） */
  source?: 'exact' | 'ai' | 'rule' | 'custom'
}

/** 一处推测出来的参数替换；用户可点击换成其它候选或自定义变量 */
export interface NlpOptimizeCandidate {
  id: string
  /** ambiguous（多个变量同值）/ semantic（按语义推测） */
  kind: 'ambiguous' | 'semantic'
  /** 被替换的原文片段 */
  text: string
  /** 当前使用的变量 */
  variable: string
  /** 按可能性从高到低的候选 */
  options: NlpOptimizeOption[]
  /** 用户已确认（前端状态） */
  confirmed?: boolean
}

/** AI 建议新增的环境变量：text → ${name} */
export interface NlpOptimizeNewParameter {
  text: string
  name: string
  reason?: string | null
  lines?: number[]
}

export interface NlpOptimizeResult {
  /** full：步骤优化 + 参数化；rewrite：仅步骤优化 */
  mode: NlpOptimizeMode
  /** optimized / needs_confirmation / manual_review（按是否全部通过给出整体状态） */
  status: string
  /** 优化后的"一步一行"文本，与 steps 一一对应 */
  nlp: string
  steps: NlpOptimizeStep[]
  parameters: string[]
  /** full 模式下已自动替换为 ${变量} 的变量名 */
  appliedParameters: string[]
  /** 需要人工判断是否参数化的建议（仅限优化后文本里已找不到片段、没能替换的项） */
  suggestions: string[]
  /** 按推测直接替换的变量（非精确匹配），对应步骤标为待确认 */
  guessedParameters?: string[]
  /** 推测替换的候选：当前变量 + 按可能性排序的其它候选 */
  candidates?: NlpOptimizeCandidate[]
  /** 环境里还没有对应变量的取值：AI 建议做成新变量，由用户决定是否加入执行环境 */
  newParameters?: NlpOptimizeNewParameter[]
  warnings: string[]
  summary: string
  /** 本次优化的记录 id：应用 / 放弃后通过 reportOptimizeAdoption 上报，用于统计采纳率 */
  optimizeId?: string | null
}

/** AI 优化采纳率：已应用的优化结果里原样保留的步骤占比；应用率 = 应用次数 / 优化次数 */
export interface NlpOptimizeStats {
  windowDays: number
  /** 优化次数（成功返回结果的） */
  optimizeCount: number
  appliedCount: number
  discardedCount: number
  /** appliedCount / optimizeCount 的百分比；无数据为 null */
  applyRate: number | null
  aiStepCount: number
  adoptedStepCount: number
  /** adoptedStepCount / aiStepCount 的百分比；没有应用记录为 null */
  stepAdoptionRate: number | null
  /** 近 7 日，按日期升序 */
  daily: { date: string; optimizeCount: number; appliedCount: number; stepAdoptionRate: number | null }[]
}

/**
 * 统一 NLP 优化。模型不可用或输出不可解析时后端返回 503，调用方必须提示失败，不能拿未优化内容当成功。
 * 思考型模型非流式调用实测 15~90 秒（full 模式更慢），调用期间需要加载态。
 */
export const optimizeNlp = (data: {
  nlp: string
  projectId?: string | null
  environmentId?: string | null
  caseVariables?: string | null
  mode?: NlpOptimizeMode
  /** 入口：create 创建页 / detail 用例详情（仅用于统计） */
  source?: 'create' | 'detail'
}) => {
  // 失败提示由调用方统一给出（503 文案更具操作性），不走全局错误弹窗；
  // 实测 full 模式可超过 60 秒，axios 默认超时会先于模型返回，这里放宽到 3 分钟
  return request.post<NlpOptimizeResult>('/platform/nlp/optimize', data, { skipErrorToast: true, timeout: 180000 })
}

/** 一处取值在文本里的某次出现（apply 用 index 定位，line/before/after 给界面看） */
export interface ParameterizeOccurrence {
  index: number
  line: number
  before: string
  after: string
}

/** 一条参数化候选：一个取值 + 推荐变量（同值多变量时 candidates 里还有其它可选） */
export interface ParameterizeItem {
  id: string
  /** 选中的变量（带来源前缀 env. / case.）；requireChoice 时为空，等用户选择来源 */
  variable: string | null
  /** 同一路径在用例变量与环境变量里都有：必须由用户在 candidates 里选择，不选则不参数化 */
  requireChoice?: boolean
  /** exact 逐字匹配 / disambiguate 同值多变量 / semantic 语义推测 */
  kind: 'exact' | 'disambiguate' | 'semantic'
  text: string
  value?: string | null
  candidates?: string[]
  alternatives?: string[]
  aiDecided?: boolean
  occurrences: ParameterizeOccurrence[]
}

/** 环境里没有对应变量的取值：建议新建变量（本方案里只作提示，不自动生效） */
export interface ParameterizeNewItem {
  text: string
  name: string
  reason?: string | null
  occurrences: ParameterizeOccurrence[]
}

export interface ParameterizeProposal {
  environmentId?: string | null
  environmentName?: string | null
  /** 非空表示 AI 语义补充不可用，只返回了本地精确匹配 */
  aiSkipped?: string | null
  items: ParameterizeItem[]
  newVariables: ParameterizeNewItem[]
}

/** 流式优化的阶段事件（stage=exact 时 items 是对原文的预览；stage=parameterize 时是最终结果） */
export interface NlpOptimizeStageEvent {
  stage: 'exact' | 'rewrite' | 'parameterize'
  elapsedMs: number
  items?: ParameterizeItem[]
  environmentId?: string | null
  environmentName?: string | null
}

export interface NlpOptimizeStreamComplete {
  result: NlpOptimizeResult
  proposal: ParameterizeProposal
  optimizeId?: string | null
}

/**
 * 三栏工作台的流式优化：事件 started → stage(exact) → stage(rewrite) → reasoning* → steps
 * → stage(parameterize) → parameterize → complete；error 事件由 postSse 统一抛错。
 * 该接口**不自动替换变量**，取值保持原样，候选由用户在中间栏决定是否生效。
 */
export const streamOptimize = (
  data: {
    nlp: string
    projectId?: string | null
    environmentId?: string | null
    caseVariables?: string | null
    mode?: NlpOptimizeMode
    source?: 'create' | 'detail'
  },
  onEvent: (name: string, payload: unknown) => void,
  signal?: AbortSignal,
) => postSse('/api/platform/nlp/optimize/stream', data, onEvent, { signal })

/**
 * 只做本地精确匹配（不调模型）：换环境后「重新识别变量」用，毫秒级返回。
 * 注意与 propose 的区别：后者还会调模型做语义补充。
 */
export const proposeParameterizationLocal = (data: { projectId: string; environmentId?: string | null; caseVariables?: string | null; nlp: string }) =>
  request.post<ParameterizeProposal>('/platform/parameterize/propose/local', data, { skipErrorToast: true })

/**
 * 中栏「AI 深度识别」：语义补充参数化候选（需要环境，否则后端 400）。
 * 事件：started → exact → variables → reasoning* → ai → complete(Proposal)。
 */
export const streamParameterize = (
  data: { projectId: string; environmentId?: string | null; caseVariables?: string | null; nlp: string },
  onEvent: (name: string, payload: unknown) => void,
  signal?: AbortSignal,
) => postSse('/api/platform/parameterize/stream', data, onEvent, { signal })

/** 上报用户对一次优化结果的处置。apply 时带最终步骤文本，采纳的步骤数由后端比对得出 */
export const reportOptimizeAdoption = (
  optimizeId: string | null | undefined,
  data: { action: 'apply' | 'discard'; caseId?: string; finalNlp?: string },
) => {
  if (!optimizeId) return Promise.resolve(null)
  return request.post(`/platform/nlp/${optimizeId}/adoption`, data, { skipErrorToast: true }).catch(() => null)
}

/** AI 优化采纳率统计 */
export const getOptimizeStats = (days = 30) =>
  request.get<NlpOptimizeStats>('/platform/nlp/stats', { params: { days }, skipErrorToast: true })
