import { computed, ref, watch, type ComputedRef, type Ref } from 'vue'
import { getEnvironments } from '@/api'
import { useProjectStore } from '@/stores'
import { environmentTree, setActiveVariables } from '@/utils/placeholder'
import type { JsonValue } from '@/utils/variableTree'
import type { Environment } from '@/types'

/** 项目 → 环境列表缓存：项目下全部环境的变量表一次取回，切换环境时变量树即时可用 */
const envCache = new Map<string, Environment[]>()
let loadSeq = 0

/**
 * 占位符上下文：按用例所属项目**提前加载**环境列表（含嵌套变量表），
 * 再按用例当前选择的环境算出变量树，供联想补全与状态判定使用。
 * - 环境在任一入口被增删改后（`projectStore.environmentsVersion` 变化）缓存失效并重新加载；
 * - 网络失败时保留上次结果，变量树为空时不弹候选，不影响输入。
 */
export function usePlaceholderSuggestions(
  projectId: Ref<string | null | undefined> | ComputedRef<string | null | undefined>,
  environmentId: Ref<string | null | undefined> | ComputedRef<string | null | undefined>,
) {
  const projectStore = useProjectStore()
  const envs = ref<Environment[]>([])

  const load = async (pid: string) => {
    const seq = ++loadSeq
    const cached = envCache.get(pid)
    if (cached) envs.value = cached
    try {
      const list = await getEnvironments(pid) as unknown as Environment[]
      // 期间项目已切换则丢弃过期结果
      if (seq !== loadSeq) return
      const next = Array.isArray(list) ? list : []
      envCache.set(pid, next)
      envs.value = next
    } catch (error) {
      console.error('加载环境变量失败:', error)
    }
  }

  watch(projectId, (pid) => {
    if (pid) load(pid)
    else envs.value = []
  }, { immediate: true })

  watch(() => projectStore.environmentsVersion, () => {
    envCache.clear()
    const pid = projectId.value
    if (pid) load(pid)
  })

  const environment = computed<Environment | null>(() => envs.value.find((e) => e.id === environmentId.value) ?? null)

  /** 当前环境的嵌套变量树（无环境 → 空对象） */
  const variables = computed<Record<string, JsonValue>>(() => environmentTree(environment.value))

  /** 同步到占位符工具，用于把"取不到值"细化为"路径不存在 / 越界 / 引用了对象" */
  watch(variables, (v) => setActiveVariables(v), { immediate: true, deep: true })

  return { variables, environment }
}
