<template>
  <el-dialog
    :model-value="modelValue"
    title="导入变量"
    width="920px"
    top="6vh"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @open="reset"
  >
    <!-- 选文件 -->
    <el-upload
      v-if="!file"
      drag
      :auto-upload="false"
      :show-file-list="false"
      accept=".json,.csv,.txt,.tsv,.xlsx,.xls,.xlsm"
      :on-change="onFileChange"
    >
      <div class="iv-drop">
        <div class="iv-drop-title">把文件拖到这里，或点击选择</div>
        <div class="iv-drop-tip">支持 JSON / Excel(.xlsx/.xls) / CSV，单个文件不超过 2MB</div>
      </div>
    </el-upload>

    <template v-else>
      <div class="iv-file">
        <span class="iv-file-name">{{ file.name }}</span>
        <el-tag size="small" effect="plain">{{ kindLabel }}</el-tag>
        <span class="iv-file-size">{{ (file.size / 1024).toFixed(1) }} KB</span>
        <el-button link type="primary" @click="pickAnother">重新选择</el-button>
      </div>

      <!-- 表格：映射配置 -->
      <div v-if="kind !== 'json'" class="iv-controls">
        <label class="iv-field">
          <span>忽略前</span>
          <el-input-number v-model="mapping.skipRows" :min="0" :max="50" size="small" controls-position="right" @change="recompute" />
          <span>行</span>
        </label>
        <label class="iv-field">
          <span>变量名列</span>
          <el-select v-model="mapping.nameCol" size="small" class="iv-col" @change="recompute">
            <el-option v-for="c in columnOptions" :key="c.value" :label="c.label" :value="c.value" />
          </el-select>
        </label>
        <label class="iv-field">
          <span>变量值列</span>
          <el-select v-model="mapping.valueCol" size="small" class="iv-col" @change="recompute">
            <el-option v-for="c in columnOptions" :key="c.value" :label="c.label" :value="c.value" />
          </el-select>
        </label>
        <label v-if="kind === 'excel'" class="iv-field">
          <span>Sheet</span>
          <el-select v-model="sheet" size="small" class="iv-col" @change="onSheetChange">
            <el-option v-for="name in sheetNames" :key="name" :label="name" :value="name" />
          </el-select>
        </label>
        <label v-if="kind === 'csv'" class="iv-field">
          <span>分隔符</span>
          <el-select v-model="delimiter" size="small" class="iv-col" @change="onDelimiterChange">
            <el-option v-for="(label, value) in DELIMITER_LABEL" :key="value" :label="label" :value="value" />
          </el-select>
        </label>
        <label class="iv-field">
          <span>编码</span>
          <el-select v-model="encoding" size="small" class="iv-col" @change="onEncodingChange">
            <el-option label="自动" value="auto" />
            <el-option label="UTF-8" value="utf-8" />
            <el-option label="GBK" value="gbk" />
          </el-select>
        </label>
        <label class="iv-field">
          <span>数组下标</span>
          <el-select v-model="indexBase" size="small" class="iv-col" @change="onIndexBaseChange">
            <el-option label="从 0 开始" :value="0" />
            <el-option label="从 1 开始（自动减 1）" :value="1" />
          </el-select>
        </label>
      </div>

      <el-alert
        v-if="kind !== 'json' && indexBase === 1"
        class="iv-alert"
        type="warning"
        :closable="false"
        show-icon
        :title="detection.oneBased.length && !indexBaseTouched
          ? `检测到 ${detection.oneBased.length} 个数组从 1 开始编号，已自动选择换算：导入后下标会整体减 1`
          : '已按从 1 开始换算：文件里的 [1] 会存成 [0]'"
      >
        <div v-for="s in shiftSamples" :key="s.key" class="iv-shift">
          <code>{{ s.from }}</code> → <code>{{ s.to }}</code>
        </div>
      </el-alert>

      <!-- 表格预览 -->
      <div v-if="kind !== 'json'" class="iv-preview">
        <div class="iv-preview-head">
          预览（共 {{ matrix.length }} 行，仅显示前 {{ PREVIEW_LIMIT }} 行；<b>A</b> 列为变量名、<b>B</b> 列为变量值高亮）
        </div>
        <div class="iv-preview-body">
          <table class="iv-table">
            <tbody>
              <tr v-for="row in previewRows" :key="row.index" :class="{ 'is-skipped': row.index < mapping.skipRows }">
                <td class="iv-line">{{ row.index + 1 }}</td>
                <td
                  v-for="cell in row.cells"
                  :key="cell.col"
                  :class="{ 'is-name': cell.col === mapping.nameCol, 'is-value': cell.col === mapping.valueCol }"
                >{{ cell.text }}</td>
              </tr>
            </tbody>
          </table>
          <div v-if="!matrix.length" class="iv-empty">文件没有可解析的内容</div>
        </div>
      </div>

      <!-- JSON 摘要 -->
      <div v-else class="iv-json">
        <el-alert
          v-if="jsonParseError"
          type="error"
          :closable="false"
          show-icon
          :title="jsonParseError"
        />
        <template v-else>
          <div class="iv-json-row">
            <span class="iv-json-label">叶子变量</span>
            <b>{{ impact.leaves }}</b> 个
            <span class="iv-json-label">顶层变量</span>
            <code>{{ topLevelKeys }}</code>
          </div>
          <el-alert
            v-if="jsonWarnings.length"
            type="warning"
            :closable="false"
            show-icon
            :title="`含超长数字 ${jsonWarnings.join(', ')}，JSON 解析可能失真，建议在文件里用引号包裹`"
          />
        </template>
      </div>

      <!-- 合并方式 -->
      <div class="iv-merge">
        <el-radio-group v-model="mergeMode" size="small" @change="recompute">
          <el-radio-button label="merge">合并到现有变量</el-radio-button>
          <el-radio-button label="replace">清空后导入</el-radio-button>
        </el-radio-group>
        <span class="iv-merge-tip">
          {{ mergeMode === 'merge' ? '同名路径覆盖，其余保留；数组与对象类型冲突时整体替换' : '用文件内容整体替换当前变量表' }}
        </span>
      </div>

      <div class="iv-summary">
        <span>将导入 <b>{{ impact.leaves }}</b> 个变量</span>
        <span v-if="mergeMode === 'merge'">新增 <b>{{ impact.added }}</b> 个，覆盖 <b :class="{ 'is-warn': impact.overwritten > 0 }">{{ impact.overwritten }}</b> 个已有值</span>
        <span class="iv-hint">变量值统一按字符串保存（数字/ null 也会变成文本）</span>
      </div>

      <el-alert
        v-if="issues.length"
        type="error"
        :closable="false"
        show-icon
        class="iv-issues"
        :title="`共 ${issues.length} 行有问题，修正后才能导入`"
      >
        <div v-for="(issue, i) in issues.slice(0, 10)" :key="i" class="iv-issue">
          第 {{ issue.line }} 行：{{ issue.message }}
        </div>
        <div v-if="issues.length > 10" class="iv-issue">…还有 {{ issues.length - 10 }} 行</div>
      </el-alert>
      <el-alert v-else-if="fatal" type="error" :closable="false" show-icon :title="fatal" />
    </template>

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :disabled="!canImport" @click="confirm">确认导入</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadFile } from 'element-plus'
import {
  IMPORT_MAX_BYTES,
  DELIMITER_LABEL,
  importFileKind,
  decodeFile,
  detectDelimiter,
  detectIndexBase,
  parseCsv,
  mapTableRows,
  shiftArrayIndices,
  mergeTrees,
  mergeRowsForValidation,
  importImpact,
  parseJsonText,
  unsafeNumbersInText,
  columnLabel,
  type Delimiter,
  type EncodingChoice,
  type ImportFileKind,
  type ImportImpact,
  type IndexBase,
} from '@/utils/variableIO'
import { buildTree, validateTree, type JsonObject, type JsonValue } from '@/utils/variableTree'

/**
 * 变量导入弹窗：选文件 → （表格）配映射并预览 / （JSON）看统计 → 选合并方式 → 确认。
 * 只做解析与校验，结果交给宿主写进变量草稿（用户再点保存才落库）。
 * Excel 由 `xlsx` 动态加载解析，不进入首屏包。
 */
const props = defineProps<{
  modelValue: boolean
  /** 当前编辑器里的变量树（合并 / 冲突校验的基准） */
  currentTree: JsonObject
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'imported', tree: JsonObject): void
}>()

const PREVIEW_LIMIT = 200
const PREVIEW_COLS = 8

const file = ref<File | null>(null)
const kind = ref<ImportFileKind>('unknown')
const rawText = ref('')
const matrix = ref<string[][]>([])
const sheetNames = ref<string[]>([])
const sheet = ref('')
const delimiter = ref<Delimiter>(',')
const encoding = ref<EncodingChoice>('auto')
const mapping = reactive({ skipRows: 1, nameCol: 0, valueCol: 1 })
const jsonRoot = ref<JsonObject | null>(null)
const jsonParseError = ref<string | null>(null)
const jsonWarnings = ref<string[]>([])
const mergeMode = ref<'merge' | 'replace'>('merge')
/** 数组下标基数：仅作用于本次导入（存储与运行时始终 0 起） */
const indexBase = ref<IndexBase>(0)
/** 用户手动改过基数后不再被自动探测覆盖 */
const indexBaseTouched = ref(false)

const issues = ref<Array<{ line: number; message: string }>>([])
const fatal = ref<string | null>(null)
const impact = ref<ImportImpact>({ added: 0, overwritten: 0, leaves: 0 })
const nextTree = ref<JsonObject | null>(null)
let workbook: any = null

const kindLabel = computed(() =>
  kind.value === 'json' ? 'JSON' : kind.value === 'excel' ? 'Excel' : kind.value === 'csv' ? 'CSV' : '未知格式')

const columnOptions = computed(() => {
  const max = matrix.value.slice(0, 50).reduce((m, row) => Math.max(m, row.length), 0)
  const header = mapping.skipRows > 0 ? matrix.value[0] ?? [] : []
  return Array.from({ length: Math.max(max, 2) }, (_, i) => {
    const text = (header[i] ?? '').toString().trim()
    return { value: i, label: `${columnLabel(i)}${text ? ` · ${text.slice(0, 12)}` : ''}` }
  })
})

const previewRows = computed(() =>
  matrix.value.slice(0, PREVIEW_LIMIT).map((cells, index) => ({
    index,
    cells: Array.from({ length: Math.min(Math.max(cells.length, 2), PREVIEW_COLS) }, (_, col) => ({
      col,
      text: cells[col] ?? '',
    })),
  })))

const topLevelKeys = computed(() => {
  const keys = jsonRoot.value ? Object.keys(jsonRoot.value) : []
  if (!keys.length) return '（空）'
  return keys.slice(0, 10).join('、') + (keys.length > 10 ? ` 等 ${keys.length} 个` : '')
})

const canImport = computed(() => !issues.value.length && !fatal.value && !!nextTree.value)

/** 表格原始行（未换算基数） */
const baseRows = computed(() => (kind.value === 'json' ? [] : mapTableRows(matrix.value, { ...mapping })))
/** 基数探测结果（1 起编号时给提示并默认预选） */
const detection = computed(() => detectIndexBase(baseRows.value.map((r) => r.path)))
/** 换算后的行（1 起 → 下标减 1） */
const shifted = computed(() => shiftArrayIndices(baseRows.value, indexBase.value))
/** 换算示例（仅 1 起时展示，取前 5 条路径含下标的行） */
const shiftSamples = computed(() => {
  if (indexBase.value !== 1) return []
  const out: Array<{ key: number; from: string; to: string }> = []
  baseRows.value.forEach((row, i) => {
    if (out.length >= 5 || !row.path.includes('[')) return
    out.push({ key: i, from: row.path, to: shifted.value.rows[i]?.path ?? row.path })
  })
  return out
})

const reset = () => {
  file.value = null
  kind.value = 'unknown'
  rawText.value = ''
  matrix.value = []
  sheetNames.value = []
  sheet.value = ''
  encoding.value = 'auto'
  mapping.skipRows = 1
  mapping.nameCol = 0
  mapping.valueCol = 1
  jsonRoot.value = null
  jsonParseError.value = null
  jsonWarnings.value = []
  mergeMode.value = 'merge'
  indexBase.value = 0
  indexBaseTouched.value = false
  issues.value = []
  fatal.value = null
  impact.value = { added: 0, overwritten: 0, leaves: 0 }
  nextTree.value = null
  workbook = null
}

/** 基数选择：用户手动改过即锁定，不再被自动探测覆盖 */
const onIndexBaseChange = () => {
  indexBaseTouched.value = true
  recompute()
}

/** 自动探测：没手动改过时，按文件内容预选基数（只预选 + 提示，不静默改数据） */
const applyDetection = () => {
  if (indexBaseTouched.value || kind.value === 'json') return
  indexBase.value = detection.value.suggestion
}

const pickAnother = () => reset()

const applyText = (text: string) => {
  rawText.value = text
  if (kind.value === 'json') {
    const parsed = parseJsonText(text)
    jsonWarnings.value = unsafeNumbersInText(text)
    jsonParseError.value = parsed.error
    jsonRoot.value = parsed.root
  } else {
    if (!delimiter.value) delimiter.value = detectDelimiter(text)
    matrix.value = parseCsv(text, delimiter.value)
  }
}

const onFileChange = async (uploadFile: UploadFile) => {
  const raw = uploadFile.raw
  if (!raw) return
  if (raw.size > IMPORT_MAX_BYTES) {
    ElMessage.warning(`文件不能超过 ${IMPORT_MAX_BYTES / 1024 / 1024}MB`)
    return
  }
  file.value = raw
  kind.value = importFileKind(raw.name)
  if (kind.value === 'unknown') {
    fatal.value = '不支持的文件类型，请选择 .json / .csv / .xlsx / .xls'
    return
  }
  const buffer = await raw.arrayBuffer()
  if (kind.value === 'excel') {
    try {
      const XLSX = await import('xlsx')
      workbook = XLSX.read(new Uint8Array(buffer), { type: 'array' })
      sheetNames.value = workbook.SheetNames ?? []
      sheet.value = sheetNames.value[0] ?? ''
      loadSheet()
    } catch (e) {
      fatal.value = `Excel 解析失败：${(e as Error).message}`
      return
    }
  } else {
    delimiter.value = kind.value === 'csv' ? detectDelimiter(decodeFile(buffer, encoding.value).text) : ','
    applyText(decodeFile(buffer, encoding.value).text)
  }
  recompute()
}

const loadSheet = () => {
  if (!workbook || !sheet.value) return
  const ws = workbook.Sheets[sheet.value]
  if (!ws) { matrix.value = []; return }
  import('xlsx').then((XLSX) => {
    const rows = XLSX.utils.sheet_to_json<string[]>(ws, { header: 1, raw: false, defval: '' }) as unknown as unknown[][]
    matrix.value = rows.map((row) => (row ?? []).map((cell) => (cell === null || cell === undefined ? '' : String(cell))))
    recompute()
  })
}

const onSheetChange = () => loadSheet()

const onDelimiterChange = () => {
  matrix.value = parseCsv(rawText.value, delimiter.value)
  recompute()
}

const onEncodingChange = async () => {
  if (!file.value || kind.value === 'excel') return
  const decoded = decodeFile(await file.value.arrayBuffer(), encoding.value)
  applyText(decoded.text)
  recompute()
}

/** 重新计算：校验 → 结果树 → 影响统计 */
const recompute = () => {
  applyDetection()
  issues.value = []
  fatal.value = null
  nextTree.value = null
  const base = props.currentTree || {}

  if (kind.value === 'json') {
    if (jsonParseError.value || !jsonRoot.value) {
      fatal.value = jsonParseError.value || 'JSON 解析失败'
      impact.value = { added: 0, overwritten: 0, leaves: 0 }
      return
    }
    const result = mergeMode.value === 'merge' ? mergeTrees(base, jsonRoot.value) : jsonRoot.value
    const bad = validateTree(result)
    if (bad) { fatal.value = bad; return }
    impact.value = importImpact(base, jsonRoot.value)
    nextTree.value = result
    return
  }

  const rows = shifted.value.rows
  if (!rows.length) {
    fatal.value = '没有可导入的数据（检查"忽略前 N 行"与列选择）'
    return
  }
  const shiftErrors = shifted.value.errors
  if (shiftErrors.length) {
    issues.value = shiftErrors
    return
  }
  const imported = rows.map((r) => ({ path: r.path, value: r.value }))
  const own = buildTree(imported)
  // 合并模式下把"现有行 ∪ 导入行"一起校验，才能发现与现有结构的冲突
  const check = mergeMode.value === 'merge'
    ? mergeRowsForValidation(base, imported)
    : { rows: imported, offset: 0 }
  const checked = buildTree(check.rows)
  const tableIssues = Object.entries(checked.errors)
    .filter(([index]) => Number(index) >= check.offset)
    .map(([index, message]) => ({ line: rows[Number(index) - check.offset].line, message }))

  impact.value = importImpact(base, own.root)
  issues.value = tableIssues
  if (tableIssues.length) return

  const result = mergeMode.value === 'merge' ? mergeTrees(base, own.root) : own.root
  const bad = validateTree(result)
  if (bad) { fatal.value = bad; return }
  nextTree.value = result
}

const confirm = () => {
  if (!nextTree.value) return
  emit('imported', nextTree.value)
  emit('update:modelValue', false)
}
</script>

<style scoped lang="scss">
.iv-drop { padding: 26px 0; }
.iv-drop-title { font-size: 14px; color: var(--color-text-primary); }
.iv-drop-tip { margin-top: 6px; font-size: 12px; color: var(--color-text-secondary); }
.iv-file {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  background: var(--color-bg-page);
  border-radius: 6px;
  font-size: 13px;
}
.iv-file-name { font-weight: 600; color: var(--color-text-primary); }
.iv-file-size { font-size: 12px; color: var(--color-text-secondary); }
.iv-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
  margin: 12px 0 8px;
  font-size: 12px;
  color: var(--color-text-regular);
}
.iv-field { display: inline-flex; align-items: center; gap: 6px; }
.iv-col { width: 132px; }
.iv-preview { border: 1px solid var(--color-border-lighter); border-radius: 6px; overflow: hidden; }
.iv-preview-head {
  padding: 7px 10px;
  background: var(--color-bg-page);
  font-size: 12px;
  color: var(--color-text-regular);
  b { color: var(--el-color-primary); }
}
.iv-preview-body { max-height: 260px; overflow: auto; }
.iv-table {
  border-collapse: collapse;
  width: 100%;
  font-size: 12px;
  td {
    padding: 4px 8px;
    border-bottom: 1px solid var(--color-border-lighter);
    border-right: 1px solid var(--color-border-lighter);
    white-space: nowrap;
    max-width: 180px;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  tr.is-skipped td { color: var(--color-text-placeholder); background: var(--color-bg-page); }
  td.is-name { background: color-mix(in srgb, var(--color-primary) 12%, transparent); }
  td.is-value { background: color-mix(in srgb, var(--color-success) 12%, transparent); }
  .iv-line { color: var(--color-text-placeholder); text-align: right; width: 44px; background: var(--color-bg-card); }
}
.iv-empty { padding: 20px; text-align: center; color: var(--color-text-secondary); font-size: 12px; }
.iv-json { margin: 12px 0; font-size: 13px; }
.iv-json-row { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; }
.iv-json-label { color: var(--color-text-secondary); font-size: 12px; }
.iv-merge { display: flex; align-items: center; gap: 12px; margin: 12px 0 8px; }
.iv-merge-tip { font-size: 12px; color: var(--color-text-secondary); }
.iv-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
  font-size: 12px;
  color: var(--color-text-regular);
  margin-bottom: 8px;
  b { color: var(--color-text-primary); }
  b.is-warn { color: var(--color-warning); }
}
.iv-hint { color: var(--color-text-placeholder); }
.iv-issues { margin-top: 6px; }
.iv-issue { font-size: 12px; line-height: 1.7; }
.iv-alert { margin-bottom: 8px; }
.iv-shift {
  font-size: 12px;
  line-height: 1.7;
  color: var(--color-text-regular);
  code { color: var(--color-text-primary); background: var(--color-bg-page); padding: 0 4px; border-radius: 3px; }
}
</style>
