<template>
  <el-dialog
    :model-value="modelValue"
    title="选择变量"
    width="720px"
    top="8vh"
    append-to-body
    class="vp-dialog"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @open="onOpen"
  >
    <div class="vp-head">
      <el-input
        v-model="keyword"
        placeholder="搜索变量路径或变量值，如 贷款 或 1212"
        clearable
        :prefix-icon="Search"
        class="vp-search"
      />
      <span class="vp-count">{{ leafCount }} 个变量</span>
    </div>

    <div class="vp-env" v-if="environmentName">环境：{{ environmentName }}</div>

    <div class="vp-body">
      <!-- 搜索态：扁平结果列表（点一条即插入） -->
      <template v-if="keyword.trim()">
        <div v-if="results.length" class="vp-results">
          <div v-for="item in results" :key="item.path" class="vp-result" @click="pick(item)">
            <span v-if="groupOf(item)" class="vp-tag" :class="`is-${groupOf(item)}`">{{ sourceLabel(item) }}</span>
            <code class="vp-path">{{ item.path }}</code>
            <span class="vp-value" :title="item.value">{{ item.value || '（空值）' }}</span>
            <el-button link type="primary" size="small">插入</el-button>
          </div>
          <div v-if="truncated" class="vp-more">结果过多，仅显示前 {{ results.length }} 条，请细化关键字</div>
        </div>
        <div v-else class="vp-empty">没有匹配的变量（已同时搜索路径与值；对象/数组不可直接插入）</div>
      </template>

      <!-- 浏览态：完整变量树，只有叶子可点 -->
      <el-tree
        v-else
        ref="treeRef"
        :data="treeData"
        node-key="path"
        :props="{ label: 'key', children: 'children' }"
        :default-expanded-keys="defaultExpanded"
        @node-click="onNodeClick"
      >
        <template #default="{ data }">
          <div class="vp-node" :class="[`is-${data.kind}`, { 'is-pickable': data.kind === 'leaf' }]">
            <!-- 带来源的变量树：顶层两个分组节点直接显示"用例变量 / 环境变量" -->
            <span v-if="isGroup(data)" class="vp-key is-group">{{ sourceLabel(data) }}</span>
            <span v-else class="vp-key">{{ data.key }}</span>
            <span v-if="!isGroup(data) && groupOf(data)" class="vp-tag" :class="`is-${groupOf(data)}`">{{ sourceLabel(data) }}</span>
            <span v-if="data.kind !== 'leaf'" class="vp-tag" :class="`is-${data.kind}`">{{ kindLabel(data.kind) }}</span>
            <span v-if="data.kind === 'leaf'" class="vp-value" :title="data.value">{{ data.value || '（空值）' }}</span>
            <span v-else-if="!isGroup(data)" class="vp-sub">{{ data.path }}</span>
          </div>
        </template>
      </el-tree>
      <div v-if="!treeData.length" class="vp-empty">没有可用的变量</div>
    </div>

    <template #footer>
      <span class="vp-tip">只能选择叶子节点：对象与数组仅用于展开，避免插入取不到值的路径</span>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Search } from '@element-plus/icons-vue'
import {
  buildPickerTree,
  pickerLeaves,
  searchPickerLeaves,
  type PickerNode,
} from '@/utils/variablePicker'
import type { JsonValue } from '@/utils/variableTree'
import { isNamespacedRoot, splitVariableName, VARIABLE_SOURCE_LABEL, type VariableSourcePrefix } from '@/utils/placeholder'

/**
 * 变量全景选择器：展示当前环境变量的完整树，支持路径 / 值搜索，点叶子即插入完整路径。
 * 由 PlaceholderEditor / CodeViewer / PlaceholderInput 在 `${` 联想列表里点击"展示全部变量…"打开。
 * 变量树带来源（{ case: 用例变量, env: 环境变量 }）时，顶层显示为两个分组，每个叶子标注来源。
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  variables?: JsonValue | null
  environmentName?: string | null
}>(), {
  variables: null,
  environmentName: null,
})

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  /** 选中叶子：返回完整路径 */
  (e: 'pick', path: string): void
}>()

const RESULT_LIMIT = 200

const keyword = ref('')
const treeRef = ref<any>(null)

/** 是否为带来源的虚拟变量树 */
const namespaced = computed(() => isNamespacedRoot(props.variables))

const treeData = computed<PickerNode[]>(() => {
  const nodes = buildPickerTree(props.variables)
  // 带来源时，空的分组（如还没有用例变量）不显示
  return namespaced.value ? nodes.filter((n) => n.path !== 'case' && n.path !== 'env' || (n.children?.length ?? 0) > 0) : nodes
})
const allLeaves = computed(() => pickerLeaves(treeData.value))
const leafCount = computed(() => allLeaves.value.length)

const results = computed(() => {
  const hit = searchPickerLeaves(treeData.value, keyword.value, RESULT_LIMIT)
  if (hit.length || !namespaced.value) return hit
  // 按分组名搜索（"用例变量" / "环境变量"）：返回该组全部叶子
  const q = keyword.value.trim()
  const group = (['case', 'env'] as VariableSourcePrefix[]).find((s) => q && VARIABLE_SOURCE_LABEL[s].includes(q))
  return group ? allLeaves.value.filter((leaf) => leaf.path.startsWith(group + '.')).slice(0, RESULT_LIMIT) : []
})
const truncated = computed(() => results.value.length >= RESULT_LIMIT)

/** 节点所属的变量组（带来源的变量树才有） */
const groupOf = (node: PickerNode): VariableSourcePrefix | null => {
  if (!namespaced.value) return null
  if (isGroup(node)) return node.path as VariableSourcePrefix
  return splitVariableName(node.path)?.source ?? null
}
/** 顶层分组节点（case / env） */
const isGroup = (node: PickerNode): boolean => namespaced.value && (node.path === 'case' || node.path === 'env')
const sourceLabel = (node: PickerNode): string => {
  const group = groupOf(node)
  return group ? VARIABLE_SOURCE_LABEL[group] : ''
}

/** 默认展开前两层，环境大时不至于一次铺开 */
const defaultExpanded = computed(() => {
  const out: string[] = []
  for (const node of treeData.value) {
    if (node.kind === 'leaf') continue
    out.push(node.path)
  }
  return out
})

const kindLabel = (kind: PickerNode['kind']) =>
  kind === 'object' ? '对象' : kind === 'array' ? '数组' : '变量'

const onOpen = () => {
  keyword.value = ''
}

/** 树里点节点：叶子即插入，非叶子由 el-tree 自己展开/收起 */
const onNodeClick = (data: PickerNode) => {
  if (data.kind === 'leaf') pick(data)
}

const pick = (node: PickerNode) => {
  emit('pick', node.path)
  emit('update:modelValue', false)
}

// 关闭后清空搜索，避免下次打开残留
watch(() => props.modelValue, (visible) => { if (!visible) keyword.value = '' })
</script>

<style scoped lang="scss">
.vp-head { display: flex; align-items: center; gap: 12px; }
.vp-search { flex: 1; min-width: 220px; }
.vp-count { font-size: 12px; color: var(--color-text-secondary); white-space: nowrap; }
.vp-env { margin-top: 8px; font-size: 12px; color: var(--color-text-secondary); }
.vp-body {
  margin-top: 10px;
  border: 1px solid var(--color-border-lighter);
  border-radius: 6px;
  height: 420px;
  overflow: auto;
  padding: 6px;
}
.vp-node {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  width: 100%;
  &.is-pickable { cursor: pointer; }
  &:hover.is-pickable .vp-key { color: var(--el-color-primary); }
}
.vp-key { font-family: Consolas, 'Courier New', monospace; color: var(--color-text-primary); white-space: nowrap; }
.vp-tag {
  flex: 0 0 auto;
  padding: 0 5px;
  border-radius: 3px;
  font-size: 11px;
  line-height: 16px;
  &.is-object { background: color-mix(in srgb, var(--color-info) 16%, transparent); color: var(--color-text-secondary); }
  &.is-array { background: color-mix(in srgb, var(--color-warning) 16%, transparent); color: var(--color-warning-text); }
  &.is-leaf { background: color-mix(in srgb, var(--color-primary) 14%, transparent); color: var(--color-primary-text); }
  /* 来源标签：用例变量 / 环境变量 */
  &.is-case { background: color-mix(in srgb, var(--color-success) 18%, transparent); color: var(--color-success); }
  &.is-env { background: color-mix(in srgb, var(--color-info) 16%, transparent); color: var(--color-text-secondary); }
}
.vp-key.is-group { font-weight: 600; color: var(--color-text-regular); }
.vp-value {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
  color: var(--color-text-secondary);
}
.vp-sub { font-size: 12px; color: var(--color-text-placeholder); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.vp-results { display: flex; flex-direction: column; }
.vp-result {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 8px;
  border-radius: 4px;
  cursor: pointer;
  &:hover { background: var(--color-primary-soft); }
}
.vp-path { flex: 1 1 auto; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--color-text-primary); }
.vp-more { padding: 8px; font-size: 12px; color: var(--color-text-placeholder); }
.vp-empty { padding: 40px 20px; text-align: center; color: var(--color-text-secondary); font-size: 12px; }
.vp-tip { margin-right: auto; font-size: 12px; color: var(--color-text-placeholder); }
</style>
