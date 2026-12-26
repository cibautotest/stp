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
    <!-- 带来源的虚拟树：用例变量 / 环境变量分成两个页签，列表与 JSON 视图都只展示当前页签 -->
    <el-tabs
      v-if="namespaced"
      :model-value="activeTab"
      class="vp-tabs"
      @update:model-value="onTabChange"
    >
      <el-tab-pane v-for="tab in SOURCE_TABS" :key="tab" :name="tab">
        <template #label>
          <span class="vp-tab-label">{{ VARIABLE_SOURCE_LABEL[tab] }}</span>
          <span class="vp-tab-count">{{ tabLeafCount[tab] }}</span>
        </template>
      </el-tab-pane>
    </el-tabs>

    <div class="vp-head">
      <el-input
        v-if="viewMode === 'list'"
        v-model="keyword"
        :placeholder="searchPlaceholder"
        clearable
        :prefix-icon="Search"
        class="vp-search"
      />
      <div v-else class="vp-json-tools">
        <span class="vp-json-title">{{ jsonTitle }}</span>
        <el-button link type="primary" size="small" @click="expandAll">展开全部</el-button>
        <el-button link type="primary" size="small" @click="collapseAll">折叠全部</el-button>
        <el-button link type="primary" size="small" @click="copyJson">复制 JSON</el-button>
      </div>
      <el-radio-group v-model="viewMode" size="small" class="vp-mode">
        <el-radio-button label="list">列表</el-radio-button>
        <el-radio-button label="json">JSON</el-radio-button>
      </el-radio-group>
      <span class="vp-count">{{ leafCount }} 个变量</span>
    </div>

    <div class="vp-env" v-if="environmentName">环境：{{ environmentName }}</div>

    <div class="vp-body">
      <!-- JSON 视图：当前页签变量的可折叠 / 展开变量树，点叶子直接引用（根对象不再包 case / env） -->
      <div v-if="viewMode === 'json'" class="vp-json">
        <template v-if="jsonLines.length">
          <div
            v-for="line in jsonLines"
            :key="line.id"
            class="vp-json-line"
            :class="{ 'is-leaf': !!line.leafPath, 'is-container': line.isContainer, 'is-close': line.isClose }"
            :style="{ paddingLeft: line.depth * 14 + 'px' }"
            :title="jsonLineTitle(line)"
            @click="onJsonLineClick(line)"
          >
            <span v-if="line.isContainer" class="vp-json-arrow">{{ line.collapsed ? '▸' : '▾' }}</span>
            <span v-else class="vp-json-arrow is-placeholder">▾</span>
            <span v-if="line.key" class="vp-json-key">{{ line.key }}</span>
            <span v-if="line.key" class="vp-json-colon">: </span>
            <span class="vp-json-value" :class="line.leafPath ? 'is-string' : 'is-punct'">{{ line.value }}</span>
            <span v-if="line.comma" class="vp-json-comma">,</span>
            <span v-if="line.leafPath" class="vp-json-insert">插入引用</span>
          </div>
        </template>
        <div v-else class="vp-empty">没有可用的变量</div>
      </div>

      <!-- 搜索态：当前页签的扁平结果列表（点一条即插入） -->
      <template v-else-if="keyword.trim()">
        <div v-if="results.length" class="vp-results">
          <div v-for="item in results" :key="item.path" class="vp-result" @click="pick(item)">
            <code class="vp-path">{{ item.path }}</code>
            <span class="vp-value" :title="item.value">{{ item.value || '（空值）' }}</span>
            <el-button link type="primary" size="small">插入</el-button>
          </div>
          <div v-if="truncated" class="vp-more">结果过多，仅显示前 {{ results.length }} 条，请细化关键字</div>
        </div>
        <div v-else class="vp-empty">没有匹配的变量（已同时搜索路径与值；对象/数组不可直接插入）</div>
      </template>

      <!-- 浏览态：当前页签的完整变量树，只有叶子可点 -->
      <el-tree
        v-else
        ref="treeRef"
        :key="activeTab"
        :data="activeNodes"
        node-key="path"
        :props="{ label: 'key', children: 'children' }"
        :default-expanded-keys="defaultExpanded"
        @node-click="onNodeClick"
      >
        <template #default="{ data }">
          <div class="vp-node" :class="[`is-${data.kind}`, { 'is-pickable': data.kind === 'leaf' }]">
            <span class="vp-key">{{ data.key }}</span>
            <span v-if="data.kind !== 'leaf'" class="vp-tag" :class="`is-${data.kind}`">{{ kindLabel(data.kind) }}</span>
            <span v-if="data.kind === 'leaf'" class="vp-value" :title="data.value">{{ data.value || '（空值）' }}</span>
            <span v-else class="vp-sub">{{ data.path }}</span>
          </div>
        </template>
      </el-tree>
      <div v-if="viewMode === 'list' && !keyword.trim() && !activeNodes.length" class="vp-empty">没有可用的变量</div>
    </div>

    <template #footer>
      <span class="vp-tip">{{ viewMode === 'json' ? '点击叶子节点直接引用变量；点击对象 / 数组节点折叠或展开（仅叶子可引用）' : '只能选择叶子节点：对象与数组仅用于展开，避免插入取不到值的路径' }}</span>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import {
  buildJsonViewLines,
  pickerJsonText,
  pickerLeaves,
  searchPickerLeaves,
  splitPickerSources,
  type PickerJsonLine,
  type PickerNode,
  type PickerSource,
} from '@/utils/variablePicker'
import type { JsonValue } from '@/utils/variableTree'
import { VARIABLE_SOURCE_LABEL } from '@/utils/placeholder'

/**
 * 变量全景选择器：展示当前环境变量的完整树，支持路径 / 值搜索，点叶子即插入完整路径。
 * 由 PlaceholderEditor / CodeViewer / PlaceholderInput 在 `${` 联想列表里点击"展示全部变量…"打开。
 * 变量树带来源（{ case: 用例变量, env: 环境变量 }）时，分成「用例变量 / 环境变量」两个页签，
 * 列表与 JSON 视图都只展示当前页签：JSON 根对象直接是该来源的变量树，不再包 case / env 外层。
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
const SOURCE_TABS: PickerSource[] = ['case', 'env']

const keyword = ref('')
const treeRef = ref<any>(null)
/** 当前页签（仅带来源的虚拟树有两个页签） */
const activeTab = ref<PickerSource>('case')
/** 视图模式：列表（树 + 搜索，默认）/ JSON（只读完整变量树） */
const viewMode = ref<'list' | 'json'>('list')

/** 按来源拆分的变量数据：节点路径保留 case. / env. 前缀，JSON 用各自子树 */
const pickerSources = computed(() => splitPickerSources(props.variables))
/** 是否为带来源的虚拟变量树 */
const namespaced = computed(() => pickerSources.value.namespaced)
const sourceView = computed(() => pickerSources.value.sources[activeTab.value])

const activeNodes = computed<PickerNode[]>(() => sourceView.value.nodes)
const tabLeafCount = computed<Record<PickerSource, number>>(() => ({
  case: pickerLeaves(pickerSources.value.sources.case.nodes).length,
  env: pickerLeaves(pickerSources.value.sources.env.nodes).length,
}))
const allLeaves = computed(() => pickerLeaves(activeNodes.value))
const leafCount = computed(() => allLeaves.value.length)
const jsonText = computed(() => pickerJsonText(sourceView.value.tree))
/** JSON 视图中已折叠的容器路径集合 */
const collapsed = ref<Set<string>>(new Set())
const jsonLines = computed(() => buildJsonViewLines(activeNodes.value, collapsed.value))

const results = computed(() => searchPickerLeaves(activeNodes.value, keyword.value, RESULT_LIMIT))
const truncated = computed(() => results.value.length >= RESULT_LIMIT)

const searchPlaceholder = computed(() => namespaced.value
  ? `在${VARIABLE_SOURCE_LABEL[activeTab.value]}中搜索变量路径或值`
  : '搜索变量路径或变量值，如 贷款 或 1212')
const jsonTitle = computed(() => namespaced.value
  ? `${VARIABLE_SOURCE_LABEL[activeTab.value]}（只读 JSON）`
  : '完整变量树（只读 JSON）')

/** 默认展开当前页签顶层容器，环境大时不至于一次铺开 */
const defaultExpanded = computed(() => {
  const out: string[] = []
  for (const node of activeNodes.value) {
    if (node.kind === 'leaf') continue
    out.push(node.path)
  }
  return out
})

const kindLabel = (kind: PickerNode['kind']) =>
  kind === 'object' ? '对象' : kind === 'array' ? '数组' : '变量'

const onTabChange = (name: string | number) => {
  if (name !== 'case' && name !== 'env') return
  if (activeTab.value === name) return
  activeTab.value = name
  // 页签内容完全独立：切换时清空搜索与折叠态
  keyword.value = ''
  collapsed.value = new Set()
}

const onOpen = () => {
  keyword.value = ''
  viewMode.value = 'list'
  collapsed.value = new Set()
  // 默认停在有内容的页签：用例变量为空时直接展示环境变量
  activeTab.value = pickerSources.value.namespaced && tabLeafCount.value.case === 0 && tabLeafCount.value.env > 0
    ? 'env'
    : 'case'
}

/** 树里点节点：叶子即插入，非叶子由 el-tree 自己展开/收起 */
const onNodeClick = (data: PickerNode) => {
  if (data.kind === 'leaf') pick(data)
}

const pickPath = (path: string) => {
  emit('pick', path)
  emit('update:modelValue', false)
}

const pick = (node: PickerNode) => pickPath(node.path)

// ── JSON 视图：折叠 / 展开 / 点叶子引用 ──

/** 全部容器节点路径（供"折叠全部"） */
const containerPathsOf = (list: PickerNode[]): string[] => {
  const out: string[] = []
  const walk = (nodes: PickerNode[]) => {
    for (const node of nodes) {
      if (node.kind === 'leaf') continue
      out.push(node.path)
      walk(node.children ?? [])
    }
  }
  walk(list)
  return out
}

const toggleCollapse = (path: string) => {
  const next = new Set(collapsed.value)
  if (next.has(path)) next.delete(path)
  else next.add(path)
  collapsed.value = next
}

const expandAll = () => { collapsed.value = new Set() }
const collapseAll = () => { collapsed.value = new Set(containerPathsOf(activeNodes.value)) }

const onJsonLineClick = (line: PickerJsonLine) => {
  if (line.leafPath) { pickPath(line.leafPath); return }
  if (line.isContainer) toggleCollapse(line.path)
}

const jsonLineTitle = (line: PickerJsonLine): string => {
  if (line.leafPath) return `点击引用 ${'${' + line.leafPath + '}'}`
  if (line.isContainer) return line.collapsed ? '点击展开' : '点击折叠'
  return ''
}

const copyJson = async () => {
  try {
    await navigator.clipboard.writeText(jsonText.value)
    ElMessage.success('已复制 JSON')
  } catch {
    ElMessage.warning('复制失败，请手动选择复制')
  }
}

// 关闭后清空搜索与折叠态，避免下次打开残留
watch(() => props.modelValue, (visible) => {
  if (!visible) {
    keyword.value = ''
    collapsed.value = new Set()
  }
})
</script>

<style scoped lang="scss">
.vp-tabs :deep(.el-tabs__header) { margin-bottom: 10px; }
.vp-tabs :deep(.el-tabs__nav-wrap::after) { height: 1px; }
.vp-tab-label { font-weight: 500; }
.vp-tab-count {
  margin-left: 6px;
  padding: 0 5px;
  border-radius: 8px;
  font-size: 11px;
  line-height: 16px;
  background: var(--color-primary-soft);
  color: var(--color-primary-text);
}
.vp-head { display: flex; align-items: center; gap: 12px; }
.vp-search { flex: 1; min-width: 220px; }
.vp-json-tools { flex: 1; min-width: 0; display: flex; align-items: center; gap: 2px; }
.vp-json-title { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 12px; color: var(--color-text-secondary); }
.vp-json-tools :deep(.el-button) { margin-left: 0; padding: 0 4px; }
.vp-mode { flex: 0 0 auto; }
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
.vp-json {
  height: 100%;
  overflow: auto;
  padding: 4px;
  box-sizing: border-box;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 12px;
  line-height: 1.7;
}
.vp-json-line {
  display: flex;
  align-items: center;
  min-height: 22px;
  padding-right: 6px;
  border-radius: 3px;
  white-space: pre;
  color: var(--color-text-primary);
  &.is-container, &.is-leaf { cursor: pointer; }
  &:hover { background: var(--color-primary-soft); }
}
.vp-json-arrow {
  flex: 0 0 14px;
  width: 14px;
  font-size: 11px;
  color: var(--color-text-secondary);
  user-select: none;
  &.is-placeholder { visibility: hidden; }
}
.vp-json-key { color: var(--color-info); }
.vp-json-colon, .vp-json-comma, .vp-json-value.is-punct { color: var(--color-text-secondary); }
.vp-json-value.is-string { color: var(--color-success); }
.vp-json-insert {
  margin-left: 10px;
  padding: 0 5px;
  border-radius: 3px;
  font-size: 11px;
  line-height: 16px;
  color: var(--el-color-primary);
  background: var(--color-primary-soft);
  opacity: 0;
  transition: opacity .15s;
}
.vp-json-line.is-leaf:hover .vp-json-insert { opacity: 1; }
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
