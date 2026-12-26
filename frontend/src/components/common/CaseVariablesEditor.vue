<template>
  <div class="cve">
    <div class="cve-toolbar">
      <el-radio-group v-model="viewMode" size="small" @change="onViewModeChange">
        <el-radio-button label="list">列表</el-radio-button>
        <el-radio-button label="json">JSON</el-radio-button>
      </el-radio-group>
      <span class="cve-tip">
        只在当前用例内生效，用 <code>{{ refExample }}</code> 引用（环境变量写 <code>{{ envExample }}</code>）；
        保存后生效
      </span>
      <el-button size="small" plain @click="importVisible = true">导入</el-button>
      <el-dropdown size="small" :disabled="!leafCount" @command="onExport">
        <el-button size="small" plain :disabled="!leafCount">导出<el-icon class="el-icon--right"><ArrowDown /></el-icon></el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="csv">导出 CSV</el-dropdown-item>
            <el-dropdown-item command="json">导出 JSON</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <el-button v-if="viewMode === 'list'" size="small" type="primary" plain @click="addRow">+ 添加变量</el-button>
    </div>

    <el-alert
      v-if="reservedError"
      class="cve-alert"
      type="error"
      :closable="false"
      show-icon
      :title="reservedError"
    />
    <el-alert
      v-else-if="viewMode === 'list' && opaqueTip"
      class="cve-alert"
      type="info"
      :closable="false"
      show-icon
      :title="opaqueTip"
    />

    <div v-show="viewMode === 'list'" class="cve-table">
      <div class="cve-row cve-head">
        <span>变量路径</span><span>变量值</span><span>来源</span><span>本用例引用</span><span>操作</span>
      </div>
      <div class="cve-body">
        <div v-for="(row, idx) in rows" :key="idx" class="cve-row" :class="{ 'is-error': rowErrors[idx] }">
          <div class="cve-path-cell">
            <el-input v-model="row.path" placeholder="如 订单.编号 或 贷款[0].贷款编号" maxlength="200" @change="onRowsChanged" />
            <div v-if="rowErrors[idx]" class="cve-error">{{ rowErrors[idx] }}</div>
          </div>
          <el-input v-model="row.value" placeholder="值（一律按文本保存）" maxlength="1000" @change="onRowsChanged" />
          <div class="cve-source">
            <el-tag size="small" :type="sourceOf(row.path) === 'import' ? 'warning' : 'info'" effect="plain" disable-transitions>
              {{ SOURCE_LABELS[sourceOf(row.path)] }}
            </el-tag>
          </div>
          <div class="cve-ref">
            <el-button link :type="referenceCount(row.path) ? 'primary' : 'info'">
              {{ referenceCount(row.path) ? `${referenceCount(row.path)} 处` : '无引用' }}
            </el-button>
          </div>
          <div class="cve-actions">
            <el-button link type="primary" :disabled="!isValidPath(row.path) || !!reservedError" @click="copyRef(row)">复制引用</el-button>
            <el-button link type="danger" @click="removeRow(idx)">删除</el-button>
          </div>
        </div>
        <div v-if="!rows.length" class="cve-empty">
          暂无用例变量，点击"添加变量"；变量路径用 <code>.</code> 表示下一级、<code>[n]</code> 表示数组第 n+1 个元素
        </div>
      </div>
    </div>

    <div v-show="viewMode === 'json'" class="cve-json">
      <JsonVariableEditor v-model="jsonText" height="360px" @update:parsed="onJsonParsed" @update:error="onJsonError" />
    </div>

    <ImportVariablesDialog v-model="importVisible" :current-tree="tree" @imported="onImported" />
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowDown } from '@element-plus/icons-vue'
import JsonVariableEditor from '@/components/env/JsonVariableEditor.vue'
import ImportVariablesDialog from '@/components/env/ImportVariablesDialog.vue'
import {
  buildTree,
  countLeaves,
  isValidPath,
  normalizeTree,
  rowsOfTree,
  type JsonObject,
  type LeafRow,
} from '@/utils/variableTree'
import { exportFileName, hasEmptyContainer, treeToCsv, treeToJson } from '@/utils/variableIO'
import type { VariableSource } from '@/types'

/**
 * 用例变量编辑器（创建页 / 用例详情页的"用例变量"页签）：
 * 能力与环境变量一致（列表 / JSON 双视图、导入、导出），但不单独保存——
 * 修改通过 v-model 写回页面的草稿，随用例保存一并提交（openspec/changes/case-variables design D6）。
 * 与环境变量的差异：顶层变量名不能是保留名 case / env（它们是用例变量 / 环境变量的引用前缀）。
 */
const props = withDefaults(defineProps<{
  /** 用例变量 JSON 字符串（嵌套对象）；空 = 没有用例变量 */
  modelValue?: string | null
  /** 来源标记 JSON 字符串（变量路径 → manual / import），只用于展示 */
  sources?: string | null
  /** 本用例内对某个变量路径的引用数（按 `${case.路径}` 统计页面草稿文本） */
  referenceCount?: (path: string) => number
}>(), {
  modelValue: null,
  sources: null,
  referenceCount: () => 0,
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: string | null): void
  (e: 'update:sources', value: string | null): void
}>()

const viewMode = ref<'list' | 'json'>('list')
const rows = ref<LeafRow[]>([])
const rowErrors = ref<Record<number, string>>({})
const tree = ref<JsonObject>({})
const variableSources = ref<Record<string, VariableSource>>({})
const jsonText = ref('{}')
const jsonError = ref<string | null>(null)
const importVisible = ref(false)

const SOURCE_LABELS: Record<VariableSource, string> = { manual: '手工', import: '导入', plugin: '插件录制' }
const sourceOf = (path: string): VariableSource => variableSources.value[path] ?? 'manual'

/** 占位符写法示例（拼好避免模板里字面 $ 与插值混用） */
const refExample = '$' + '{case.订单.编号}'
const envExample = '$' + '{env.baseUrl}'

const leafCount = computed(() => countLeaves(tree.value))

/** 顶层保留名：case / env 是引用前缀，不能再作为变量名 */
const reservedError = computed(() => {
  for (const row of rows.value) {
    const top = (row.path || '').trim().split(/[.[]/, 1)[0]
    if (top === 'case' || top === 'env') {
      return `变量名 ${top} 是保留名（case 表示用例变量、env 表示环境变量的引用前缀），请换一个名字`
    }
  }
  if (viewMode.value === 'json') {
    for (const key of Object.keys(tree.value)) {
      if (key === 'case' || key === 'env') {
        return `变量名 ${key} 是保留名（case 表示用例变量、env 表示环境变量的引用前缀），请换一个名字`
      }
    }
  }
  return ''
})

/** 列表视图无法表达的结构（空对象 / 空数组）：提示改用 JSON 视图 */
const opaqueTip = computed(() =>
  hasEmptyContainer(tree.value) ? '含空对象或空数组，列表视图无法展示这些节点，请切到 JSON 视图编辑' : '')

const parseTree = (json: string | null | undefined): JsonObject => {
  try {
    const parsed = JSON.parse(json || '{}') as unknown
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {}
    return normalizeTree(parsed as never) as JsonObject
  } catch {
    return {}
  }
}

const parseSources = (json: string | null | undefined): Record<string, VariableSource> => {
  try {
    const parsed = JSON.parse(json || '{}') as Record<string, unknown>
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {}
    const out: Record<string, VariableSource> = {}
    for (const [path, value] of Object.entries(parsed)) {
      if (value === 'manual' || value === 'import' || value === 'plugin') out[path] = value
    }
    return out
  } catch {
    return {}
  }
}

/** 外部值变化（如重新加载用例）时重建编辑状态 */
const load = () => {
  tree.value = parseTree(props.modelValue)
  variableSources.value = parseSources(props.sources)
  rows.value = rowsOfTree(tree.value)
  rowErrors.value = {}
  jsonText.value = JSON.stringify(tree.value, null, 2)
  jsonError.value = null
}

/** 把当前合法的树写回草稿；没有叶子时写回 null（= 没有用例变量） */
const emitTree = () => {
  const leaves = rowsOfTree(tree.value)
  if (!leaves.length) {
    emit('update:modelValue', null)
    emit('update:sources', null)
    return
  }
  emit('update:modelValue', treeToJson(tree.value))
  // 来源表与变量树对齐：仍存在的路径保留原标记，其余删除
  const next: Record<string, VariableSource> = {}
  for (const leaf of leaves) next[leaf.path] = variableSources.value[leaf.path] ?? 'manual'
  variableSources.value = next
  emit('update:sources', JSON.stringify(next))
}

// ── 列表视图 ──

const addRow = () => {
  rows.value.push({ path: '', value: '' })
}

const onRowsChanged = () => {
  const built = buildTree(rows.value)
  rowErrors.value = built.errors
  // 有冲突时保留上一次的合法树，避免把半成品写进草稿
  if (!built.firstError) {
    tree.value = normalizeTree(built.root) as JsonObject
    jsonText.value = JSON.stringify(tree.value, null, 2)
    emitTree()
  }
}

const removeRow = (idx: number) => {
  rows.value.splice(idx, 1)
  onRowsChanged()
}

const copyRef = async (row: LeafRow) => {
  try {
    await navigator.clipboard.writeText('${case.' + row.path + '}')
    ElMessage.success('已复制引用')
  } catch {
    ElMessage.warning('复制失败，请手动输入 ${case.' + row.path + '}')
  }
}

// ── JSON 视图 ──

const onViewModeChange = () => {
  if (viewMode.value === 'json') jsonText.value = JSON.stringify(tree.value, null, 2)
}

const onJsonParsed = (value: unknown) => {
  // 列表视图下 JSON 编辑器仅处于隐藏挂载态：其 onMounted 的首次解析回调不是用户编辑，
  // 忽略它，避免一打开用例/抽屉就被误判为「有未保存修改」。
  if (viewMode.value !== 'json') return
  if (jsonError.value || !value || typeof value !== 'object' || Array.isArray(value)) return
  tree.value = normalizeTree(value as never) as JsonObject
  rows.value = rowsOfTree(tree.value)
  rowErrors.value = {}
  emitTree()
}

const onJsonError = (error: string | null) => {
  if (viewMode.value !== 'json') return
  jsonError.value = error
}

// ── 导入 / 导出 ──

/** 导入结果写进草稿（不落库）：同步列表行、JSON 文本与来源标记 */
const applyTree = (next: JsonObject) => {
  tree.value = normalizeTree(next) as JsonObject
  rows.value = rowsOfTree(tree.value)
  rowErrors.value = {}
  jsonText.value = JSON.stringify(tree.value, null, 2)
  jsonError.value = null
}

const onImported = (next: JsonObject) => {
  const previous = new Set(rowsOfTree(tree.value).map((row) => row.path))
  applyTree(next)
  for (const row of rows.value) {
    if (!previous.has(row.path)) variableSources.value[row.path] = 'import'
  }
  emitTree()
  ElMessage.success(`已导入 ${countLeaves(tree.value)} 个变量，保存后生效`)
}

const download = (text: string, filename: string, mime: string, withBom = false) => {
  const blob = new Blob(withBom ? ['\uFEFF', text] : [text], { type: `${mime};charset=utf-8` })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}

const onExport = (format: string) => {
  if (!leafCount.value) return
  if (format === 'json') download(treeToJson(tree.value), exportFileName('用例变量', 'json'), 'application/json')
  else download(treeToCsv(tree.value), exportFileName('用例变量', 'csv'), 'text/csv', true)
}

// 外部草稿变化时重建；忽略自己刚写回的那一份数值，避免输入过程中光标跳动
let lastEmitted: string | null = null
watch(() => [props.modelValue, props.sources] as const, ([value, sources]) => {
  const key = `${value ?? ''}\u0000${sources ?? ''}`
  if (key === lastEmitted) return
  lastEmitted = key
  load()
}, { immediate: true })
</script>

<style scoped lang="scss">
.cve { display: flex; flex-direction: column; gap: 10px; }
.cve-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.cve-tip { flex: 1 1 240px; min-width: 0; font-size: 12px; color: var(--color-text-secondary); }
.cve-tip code, .cve-empty code { padding: 0 4px; border-radius: 3px; background: var(--color-bg-hover); font-family: Consolas, Monaco, monospace; }
.cve-alert { margin: 0; }
.cve-table { border: 1px solid var(--color-border-lighter); border-radius: 6px; overflow: hidden; }
.cve-row { display: grid; grid-template-columns: minmax(220px, 1.6fr) minmax(160px, 1fr) 76px 88px 150px; gap: 8px; align-items: start; padding: 8px 12px; }
.cve-row + .cve-row { border-top: 1px solid var(--color-border-lighter); }
.cve-row.is-error { background: var(--color-danger-soft); }
.cve-head { font-size: 12px; color: var(--color-text-secondary); background: var(--color-bg-page); }
.cve-path-cell { min-width: 0; }
.cve-error { margin-top: 2px; font-size: 12px; color: var(--color-danger); line-height: 1.4; word-break: break-all; }
.cve-source, .cve-ref, .cve-actions { display: flex; align-items: center; min-height: 32px; }
.cve-actions { gap: 2px; }
.cve-actions .el-button + .el-button { margin-left: 2px; }
.cve-empty { padding: 28px 16px; text-align: center; font-size: 12px; color: var(--color-text-secondary); }
</style>
