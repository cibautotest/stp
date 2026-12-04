import request from './axios'

/** 统一 NLP 优化服务：POST /platform/nlp/optimize（后端 NlpOptimizeResult） */
export type NlpOptimizeMode = 'full' | 'rewrite'

export interface NlpOptimizeSegment {
  type: 'text' | 'parameter' | 'escape'
  text: string
  name?: string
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
  /** 需要人工判断是否参数化的建议 */
  suggestions: string[]
  warnings: string[]
  summary: string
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
}) => {
  // 失败提示由调用方统一给出（503 文案更具操作性），不走全局错误弹窗；
  // 实测 full 模式可超过 60 秒，axios 默认超时会先于模型返回，这里放宽到 3 分钟
  return request.post<NlpOptimizeResult>('/platform/nlp/optimize', data, { skipErrorToast: true, timeout: 180000 })
}
