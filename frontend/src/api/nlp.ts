import request from './axios'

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
  mode?: NlpOptimizeMode
  /** 入口：create 创建页 / detail 用例详情（仅用于统计） */
  source?: 'create' | 'detail'
}) => {
  // 失败提示由调用方统一给出（503 文案更具操作性），不走全局错误弹窗；
  // 实测 full 模式可超过 60 秒，axios 默认超时会先于模型返回，这里放宽到 3 分钟
  return request.post<NlpOptimizeResult>('/platform/nlp/optimize', data, { skipErrorToast: true, timeout: 180000 })
}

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
