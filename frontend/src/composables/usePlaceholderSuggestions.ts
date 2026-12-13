import { computed, ref, watch, type ComputedRef, type Ref } from 'vue'
import { getEnvironments } from '@/api'
import { useProjectStore } from '@/stores'
import { caseVariablesTree, environmentTree, namespacedTree, setActiveVariables } from '@/utils/placeholder'
import type { JsonValue } from '@/utils/variableTree'
import type { Environment } from '@/types'

/** 项目 → 环境列表缓存：项目下全部环境的变量表一次取回，切换环境时变量树即时可用 */
const envCache = new Map<string, Environment[]>()
let loadSeq = 0

/**
 * 占位符上下文：按用例所属项目**提前加载**环境列表（含嵌套变量表），
 * 再按用例当前选择的环境算出变量树，供联想补全与状态判定使用。
 * - 环境在任一入口被增删改后（`projectStore.environmentsVersion` 变化）缓存失效并重新加载；
 * - 网络失败时保留上次结果，变量树为空时不弹候选，不影响输入；
 * - 传入 `caseVariables`（用例变量的 JSON 字符串，页面草稿即可）时，变量树是带来源的虚拟树
 *   `{ case: 用例变量, env: 环境变量 }`：联想同时列出两套变量并标注来源，路径自动带 `case.` / `env.` 前缀。
 *   不传则仍是纯环境变量树（登录方式等只能引用环境变量的字段）。
 */
export function usePlaceholderSuggestions(
  projectId: Ref<string | null | undefined> | ComputedRef<string | null | undefined>,
  environmentId: Ref<string | null | undefined> | ComputedRef<string | null | undefined>,
  caseVariables?: Ref<string | null | undefined> | ComputedRef<string | null | undefined>,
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

  /** 当前环境的嵌套变量树（无环境 → 空对象），登录方式等只能引用环境变量的字段使用 */
  const envVariables = computed<Record<string, JsonValue>>(() => environmentTree(environment.value))

  /** 当前环境的变量树；带来源时补上环境的 baseUrl（后端解析时同样包含） */
  const envTree = computed<Record<string, JsonValue>>(() => {
    const tree = environmentTree(environment.value)
    const base = (environment.value?.baseUrl || '').trim()
    return base && tree.baseUrl === undefined ? { baseUrl: base, ...tree } : tree
  })

  const caseTree = computed<Record<string, JsonValue>>(() => caseVariablesTree(caseVariables?.value))

  /**
   * 供联想与状态判定使用的变量树：有用例变量上下文 → 带来源的虚拟树；否则 → 纯环境变量树
   */
  const variables = computed<Record<string, JsonValue>>(() =>
    caseVariables ? namespacedTree(caseTree.value, envTree.value) : environmentTree(environment.value))

  /** 同步到占位符工具，用于把"取不到值"细化为"路径不存在 / 越界 / 引用了对象" */
  watch(variables, (v) => setActiveVariables(v), { immediate: true, deep: true })

  return { variables, envVariables, environment }
}
