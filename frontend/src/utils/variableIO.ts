import { flattenLeaves, normalizeTree, parsePath, type JsonObject, type JsonValue, type LeafRow } from './variableTree'

/**
 * 环境变量导入 / 导出的纯函数集（不依赖 DOM，便于单测）。
 *
 * 约定（见 openspec/changes/variable-import-export/design.md）：
 * - 变量值一律按字符串保存（`null` → `"null"`），表格导入天然是字符串，JSON 导入也走 `normalizeTree`；
 * - 表格导入只支持「键值表」：一列路径 + 一列值；
 * - 合并时对象递归合并、数组与标量整体替换（不做逐元素合并）。
 */

// ── 文件与编码 ──

export const IMPORT_MAX_BYTES = 2 * 1024 * 1024

export type ImportFileKind = 'json' | 'excel' | 'csv' | 'unknown'

/** 按扩展名判定解析方式（.json / .xlsx|.xls / .csv|.txt 其它） */
export function importFileKind(filename: string): ImportFileKind {
  const name = (filename || '').toLowerCase()
  if (name.endsWith('.json')) return 'json'
  if (name.endsWith('.xlsx') || name.endsWith('.xls') || name.endsWith('.xlsm')) return 'excel'
  if (name.endsWith('.csv') || name.endsWith('.txt') || name.endsWith('.tsv')) return 'csv'
  return 'unknown'
}

export type EncodingChoice = 'auto' | 'utf-8' | 'gbk'
export type DecodedEncoding = 'utf-8' | 'gbk' | 'utf-16le'

export interface DecodedText {
  text: string
  encoding: DecodedEncoding
}

/**
 * 解码文本文件：auto 时先看 BOM，再试 UTF-8（严格），失败回退 GBK
 * （Excel 另存 CSV 默认 GBK，是最常见的乱码来源）。
 */
export function decodeFile(buffer: ArrayBuffer, choice: EncodingChoice = 'auto'): DecodedText {
  const bytes = new Uint8Array(buffer)
  const decode = (label: DecodedEncoding, fatal = false) => new TextDecoder(label, { fatal }).decode(bytes)
  if (choice === 'gbk') return { text: decode('gbk'), encoding: 'gbk' }
  if (choice === 'utf-8') return { text: decode('utf-8'), encoding: 'utf-8' }
  if (bytes.length >= 2 && bytes[0] === 0xff && bytes[1] === 0xfe) {
    return { text: decode('utf-16le'), encoding: 'utf-16le' }
  }
  try {
    return { text: decode('utf-8', true), encoding: 'utf-8' }
  } catch {
    try {
      return { text: decode('gbk'), encoding: 'gbk' }
    } catch {
      return { text: decode('utf-8'), encoding: 'utf-8' }
    }
  }
}

// ── CSV ──

export type Delimiter = ',' | ';' | '\t'

export const DELIMITER_LABEL: Record<Delimiter, string> = {
  ',': '逗号 ,',
  ';': '分号 ;',
  '\t': '制表符 Tab',
}

/** 自动探测分隔符：取前 10 个非空行中（引号外）出现次数最多的分隔符，全为 0 时按逗号 */
export function detectDelimiter(text: string): Delimiter {
  const sample = (text || '').replace(/^\uFEFF/, '').split(/\r?\n/).filter((l) => l.trim()).slice(0, 10)
  const counts: Record<Delimiter, number> = { ',': 0, ';': 0, '\t': 0 }
  for (const line of sample) {
    let quoted = false
    for (const ch of line) {
      if (ch === '"') quoted = !quoted
      else if (!quoted && (ch === ',' || ch === ';' || ch === '\t')) counts[ch]++
    }
  }
  const best = (Object.keys(counts) as Delimiter[]).sort((a, b) => counts[b] - counts[a])[0]
  return counts[best] > 0 ? best : ','
}

/** 解析 CSV 文本为二维数组：支持引号包裹、`""` 转义、CRLF，行内换行按单元格内容处理 */
export function parseCsv(text: string, delimiter: Delimiter = ','): string[][] {
  const src = (text || '').replace(/^\uFEFF/, '')
  const rows: string[][] = []
  let row: string[] = []
  let cell = ''
  let quoted = false
  let started = false
  for (let i = 0; i < src.length; i++) {
    const ch = src[i]
    if (quoted) {
      if (ch === '"') {
        if (src[i + 1] === '"') { cell += '"'; i++ } else quoted = false
      } else cell += ch
      continue
    }
    if (ch === '"' && cell === '') { quoted = true; started = true; continue }
    if (ch === delimiter) { row.push(cell); cell = ''; started = true; continue }
    if (ch === '\r') continue
    if (ch === '\n') { row.push(cell); rows.push(row); row = []; cell = ''; started = false; continue }
    cell += ch
    started = true
  }
  if (started || cell !== '' || row.length) { row.push(cell); rows.push(row) }
  return rows
}

/** 单个 CSV 单元格转义 */
export function csvCell(value: string): string {
  const text = value ?? ''
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

// ── 表格 → 路径行 ──

export interface TableMapping {
  /** 忽略前 N 行（默认 1 = 忽略表头） */
  skipRows: number
  /** 变量名（路径）所在列，0 起 */
  nameCol: number
  /** 变量值所在列，0 起 */
  valueCol: number
}

export interface MappedRow {
  path: string
  value: string
  /** 文件中的行号（1 起，含被忽略的标题行），用于报错定位 */
  line: number
}

/** 二维表格 → 路径行：跳过前 N 行、跳过全空行，路径 trim、值不 trim */
export function mapTableRows(matrix: string[][], mapping: TableMapping): MappedRow[] {
  const out: MappedRow[] = []
  const skip = Math.max(0, mapping.skipRows || 0)
  matrix.forEach((cells, idx) => {
    if (idx < skip) return
    const path = (cells[mapping.nameCol] ?? '').trim()
    const value = cells[mapping.valueCol] ?? ''
    if (!path && !value.trim()) return
    out.push({ path, value, line: idx + 1 })
  })
  return out
}

/** 表格列序号 → Excel 列字母（0 → A） */
export function columnLabel(index: number): string {
  let n = Math.max(0, index)
  let label = ''
  do {
    label = String.fromCharCode(65 + (n % 26)) + label
    n = Math.floor(n / 26) - 1
  } while (n >= 0)
  return label
}

/** Excel 列字母 → 列序号（A → 0，大小写不敏感）；非法返回 -1 */
export function columnIndex(label: string): number {
  const text = (label || '').trim().toUpperCase()
  if (!/^[A-Z]{1,2}$/.test(text)) return -1
  let n = 0
  for (const ch of text) n = n * 26 + (ch.charCodeAt(0) - 64)
  return n - 1
}

// ── 合并 / 影响统计 ──

const isPlainObject = (v: unknown): v is JsonObject => !!v && typeof v === 'object' && !Array.isArray(v)

/**
 * 深合并：两边都是对象时逐 key 合并；数组、标量、类型互斥一律**整体替换**。
 * 入参不做归一化，调用方负责传入归一化后的树。
 */
export function mergeTrees(existing: JsonValue | null | undefined, incoming: JsonValue | null | undefined): JsonObject {
  const out: JsonObject = isPlainObject(existing) ? { ...existing } : {}
  if (!isPlainObject(incoming)) return out
  for (const [key, value] of Object.entries(incoming)) {
    const current = out[key]
    out[key] = isPlainObject(current) && isPlainObject(value) ? mergeTrees(current, value) : value
  }
  return out
}

export interface ImportImpact {
  /** 导入后新增的路径数 */
  added: number
  /** 会覆盖已有值的路径数 */
  overwritten: number
  /** 导入的叶子总数 */
  leaves: number
}

/** 合并影响统计（用于预览提示"将覆盖 N 个已有值"） */
export function importImpact(existing: JsonValue | null | undefined, incoming: JsonValue | null | undefined): ImportImpact {
  const before = new Set(flattenLeaves(existing).map((r) => r.path))
  const rows = flattenLeaves(incoming)
  let overwritten = 0
  for (const row of rows) if (before.has(row.path)) overwritten++
  return { added: rows.length - overwritten, overwritten, leaves: rows.length }
}

/**
 * 合并校验用的行集合：现有行中剔除"被导入路径覆盖"的那些，再接上导入行。
 * 返回的 offset 为导入行在合并数组中的起始下标（用于把 buildTree 的错误下标映射回行号）。
 */
export function mergeRowsForValidation(
  existing: JsonValue | null | undefined,
  imported: Array<{ path: string; value: string }>,
): { rows: LeafRow[]; offset: number } {
  const importedPaths = new Set(imported.map((r) => r.path))
  const kept = flattenLeaves(existing).filter((r) => !importedPaths.has(r.path))
  return { rows: [...kept, ...imported.map((r) => ({ path: r.path, value: r.value }))], offset: kept.length }
}

/** 行集合里语法非法的路径（用于"格式没问题但路径不合法"的快速预览提示） */
export function invalidPathsOf(rows: Array<{ path: string }>): Array<{ path: string; reason: string }> {
  const out: Array<{ path: string; reason: string }> = []
  for (const row of rows) {
    const parsed = parsePath(row.path)
    if (!parsed.ok) out.push({ path: row.path, reason: parsed.reason })
  }
  return out
}

// ── 数组下标基数（仅导入期换算） ──

export type IndexBase = 0 | 1

export interface IndexBaseDetection {
  /** 建议的基数：文件里的数组全部从 1 开始且没有 0 时建议 1 */
  suggestion: IndexBase
  /** 下标全部 ≥1 的数组父路径（疑似 1 起） */
  oneBased: string[]
  /** 出现下标 0 的数组父路径（0 起） */
  zeroBased: string[]
}

/** 收集每行路径里"数组父路径 → 出现过的下标集合" */
function indexSetsOf(paths: string[]): Map<string, Set<number>> {
  const sets = new Map<string, Set<number>>()
  for (const path of paths) {
    const re = /\[(\d+)\]/g
    let m: RegExpExecArray | null
    while ((m = re.exec(path || '')) !== null) {
      const parent = path.slice(0, m.index)
      const set = sets.get(parent) ?? new Set<number>()
      set.add(Number(m[1]))
      sets.set(parent, set)
    }
  }
  return sets
}

/**
 * 探测文件里的数组下标是否从 1 开始（业务人员在 Excel 里常按"第 1 笔"写 `贷款[1]`）。
 * 判定：某个数组出现过的下标全部 ≥1 且不含 0 → 疑似 1 起；全部数组都疑似时才建议切到 1。
 */
export function detectIndexBase(paths: string[]): IndexBaseDetection {
  const sets = indexSetsOf(paths)
  const oneBased: string[] = []
  const zeroBased: string[] = []
  for (const [parent, set] of sets) {
    if (!set.size) continue
    if (set.has(0)) zeroBased.push(parent)
    else oneBased.push(parent)
  }
  return { suggestion: oneBased.length > 0 && zeroBased.length === 0 ? 1 : 0, oneBased, zeroBased }
}

/**
 * 按基数换算路径里的数组下标（只作用于导入，存储与运行时始终 0 起）：
 * - base = 0：原样返回；
 * - base = 1：所有 `[n]` 换成 `[n-1]`；出现 `[0]` 视为非法（1 起模式下标至少为 1）并返回该行错误。
 */
export function shiftArrayIndices(
  rows: MappedRow[],
  base: IndexBase,
): { rows: MappedRow[]; errors: Array<{ line: number; message: string }> } {
  if (base === 0) return { rows, errors: [] }
  const errors: Array<{ line: number; message: string }> = []
  const out = rows.map((row) => {
    let invalidZero = false
    const path = row.path.replace(/\[(\d+)\]/g, (_all, digits: string) => {
      const n = Number(digits)
      if (n === 0) invalidZero = true
      return `[${n - 1}]`
    })
    if (invalidZero) {
      errors.push({ line: row.line, message: `按下标从 1 开始换算时不允许 [0]：${row.path}（1 起模式下标至少为 1）` })
      return row
    }
    return { ...row, path }
  })
  return { rows: out, errors }
}

// ── JSON 文本 ──

/** 解析 JSON 文件文本：必须是对象，返回归一化后的树 */
export function parseJsonText(text: string): { root: JsonObject | null; error: string | null } {
  const src = (text || '').replace(/^\uFEFF/, '').trim()
  if (!src) return { root: null, error: '文件内容为空' }
  let parsed: unknown
  try {
    parsed = JSON.parse(src)
  } catch (e) {
    return { root: null, error: `JSON 语法错误：${(e as Error).message}` }
  }
  if (!isPlainObject(parsed)) return { root: null, error: '顶层必须是 JSON 对象（不能是数组或标量）' }
  return { root: normalizeTree(parsed) as JsonObject, error: null }
}

/**
 * 大数告警：JSON 文本里**未加引号**且超过 15 位的整数，在 `JSON.parse` 时会被 double 截断。
 * 必须在解析前扫原文（解析后就查不出原值了）。返回原始字面量（去重，最多 5 个）。
 */
export function unsafeNumbersInText(text: string): string[] {
  const out: string[] = []
  const re = /(?:^|[:[,])\s*(-?\d{16,})(?=\s*[,}\]])/g
  let m: RegExpExecArray | null
  while ((m = re.exec(text || '')) !== null) {
    if (!out.includes(m[1])) out.push(m[1])
    if (out.length >= 5) break
  }
  return out
}

// ── 导出 ──

/** 树 → CSV 文本（两列：变量名 / 变量值；CRLF 换行，供 Excel 直接打开） */
export function treeToCsv(root: JsonValue | null | undefined): string {
  const lines = ['变量名,变量值']
  for (const row of flattenLeaves(root)) lines.push(`${csvCell(row.path)},${csvCell(row.value)}`)
  return lines.join('\r\n')
}

/** 树 → 格式化 JSON 文本 */
export function treeToJson(root: JsonValue | null | undefined): string {
  return JSON.stringify(root ?? {}, null, 2)
}

/** 是否含空对象 / 空数组（CSV 无法表达，导出前提示） */
export function hasEmptyContainer(node: JsonValue | null | undefined): boolean {
  if (isPlainObject(node)) {
    const keys = Object.keys(node)
    if (!keys.length) return true
    return keys.some((k) => hasEmptyContainer(node[k]))
  }
  if (Array.isArray(node)) {
    if (!node.length) return true
    return node.some((v) => hasEmptyContainer(v))
  }
  return false
}

const pad = (n: number) => String(n).padStart(2, '0')

/** 导出文件名：{环境名}-变量-{yyyyMMdd-HHmm}.{ext}，环境名中的非法字符替换为下划线 */
export function exportFileName(envName: string, ext: 'csv' | 'json', now: Date = new Date()): string {
  const safe = (envName || '环境').replace(/[\\/:*?"<>|\s]+/g, '_')
  const stamp = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}`
  return `${safe}-变量-${stamp}.${ext}`
}
