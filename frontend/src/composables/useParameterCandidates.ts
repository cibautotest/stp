import { computed, ref, type Ref } from 'vue'
import type { NlpOptimizeCandidate, NlpOptimizeOption } from '@/api/nlp'
import {
  isValidVariablePath, optionsFor, rebindCandidate, rebindParameter, unconfirmedNames, type PickableStep,
} from '@/utils/parameterCandidates'

export interface ParameterPicker {
  /** 某个变量当前的候选（按可能性排序）；不是推测参数时为 null */
  optionsFor: (name: string) => NlpOptimizeOption[] | null
  /** 是否是尚未确认的推测参数 */
  isGuessed: (name: string) => boolean
  /** 把 ${from} 换成 ${to}；返回 null 表示成功，否则是给用户看的原因 */
  rebind: (from: string, to: string) => string | null
}

/**
 * AI 优化结果里"推测参数"的候选状态：创建页与详情页的优化弹窗共用。
 * 步骤列表由调用方持有（v-model 的那一份），换绑时直接改它，调用方的 NLP 文本随之同步。
 */
export function useParameterCandidates<S extends PickableStep>(steps: Ref<S[]>) {
  const candidates = ref<NlpOptimizeCandidate[]>([]) as Ref<NlpOptimizeCandidate[]>

  /** 用一次优化结果重置候选 */
  const reset = (list?: NlpOptimizeCandidate[] | null) => {
    candidates.value = (list || []).map(candidate => ({ ...candidate }))
  }

  const guessedNames = computed(() => unconfirmedNames(candidates.value))

  const rebind = (from: string, to: string): string | null => {
    const target = to.trim()
    if (!isValidVariablePath(target)) {
      return '变量名只能包含汉字、字母、数字、下划线，多级用 . 或 [n] 连接，例如 customer.name'
    }
    steps.value = rebindParameter(steps.value, from, target) as S[]
    candidates.value = rebindCandidate(candidates.value, from, target)
    return null
  }

  const picker: ParameterPicker = {
    optionsFor: name => optionsFor(candidates.value, name),
    isGuessed: name => unconfirmedNames(candidates.value).includes(name),
    rebind,
  }

  return { candidates, guessedNames, picker, reset, rebind }
}
