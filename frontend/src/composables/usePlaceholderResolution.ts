import { ref, watch, type Ref } from 'vue'
import { resolvePlaceholders } from '@/api'
import type { PlaceholderResolution } from '@/types'

/**
 * 占位符来源分析（供编辑器悬停/点击、输入框状态点、执行弹窗使用）。
 * 依赖变化时防抖 300ms 重新解析；解析失败保持上次结果（不影响编辑）。
 * 取值来源：执行传入 > 环境变量 / 用例变量（按占位符前缀 case. / env. 区分；不带前缀只查环境变量）。
 */
export interface UsePlaceholderResolutionOptions {
  /** 防抖毫秒，默认 300 */
  debounce?: number
  /** 不解析（如项目未选择） */
  disabled?: Ref<boolean>
  /** 用例变量 JSON 字符串（页面草稿）；传入后解析接口按 ${case.路径} 取值 */
  caseVariables?: Ref<string | null | undefined>
  /** 立即解析一次（默认 true） */
  immediate?: boolean
}

export function usePlaceholderResolution(
  projectId: Ref<string | null | undefined>,
  texts: Ref<string[] | string | null | undefined>,
  environmentId?: Ref<string | null | undefined>,
  options: UsePlaceholderResolutionOptions = {},
) {
  const resolution = ref<PlaceholderResolution | null>(null)
  const loading = ref(false)
  let timer: ReturnType<typeof setTimeout> | null = null
  let seq = 0

  const resolveNow = async () => {
    const pid = projectId.value
    const list = texts.value
    const arr = Array.isArray(list) ? list : list ? [list] : []
    if (!pid || options.disabled?.value) { resolution.value = null; return }
    const current = ++seq
    loading.value = true
    try {
      const res = await resolvePlaceholders({
        projectId: pid,
        environmentId: environmentId?.value || undefined,
        caseVariables: options.caseVariables?.value || undefined,
        texts: arr,
      }) as unknown as PlaceholderResolution
      if (current === seq) resolution.value = res
    } catch (error) {
      console.warn('占位符解析失败:', error)
    } finally {
      if (current === seq) loading.value = false
    }
  }

  const schedule = () => {
    if (timer) clearTimeout(timer)
    timer = setTimeout(resolveNow, options.debounce ?? 300)
  }

  const envRef = environmentId ?? ref(null)
  watch([projectId, texts, envRef, () => options.caseVariables?.value, () => !!options.disabled?.value], schedule, { deep: true, immediate: options.immediate ?? true })

  const environmentName = ref<string | null>(null)
  watch(resolution, (r) => { environmentName.value = r?.environmentName ?? null })

  return { resolution, loading, environmentName, refresh: resolveNow }
}
