/**
 * 嵌套变量树工具（前端纯函数）。规则与后端 `util/VariablePath.java` 对称：
 * - 路径 = key ( "." key | "[" index "]" )*，index 从 0 起、禁前导零与负数；
 * - key 禁 . [ ] ( ) " ' ` \ $ { }，长度 1~100，允许中文 / 空格 / 全角括号；
 * - 顶层必须是 JSON 对象；叶子保留原类型，null 视为无值；
 * - 上限：叶子 ≤ 500、深度 ≤ 10、单数组长度 ≤ 200、单值 ≤ 1000 字符、JSON ≤ 200000 字符；
 * - 禁稀疏数组（新增只能追加到末尾）。
 * 变更记录：openspec/changes/nested-variable-paths/design.md D1 / D2 / D5。
 */

export type JsonValue = string | number | boolean | null | JsonObject | JsonValue[]
export interface JsonObject { [key: string]: JsonValue }

export const FORBIDDEN_KEY_CHARS = '.[]()"\'`\\${}'
export const MAX_KEY_LENGTH = 100
export const MAX_PATH_LENGTH = 200
export const MAX_LEAVES = 500
export const MAX_DEPTH = 10
export const MAX_ARRAY_LENGTH = 200
export const MAX_VALUE_LENGTH = 1000
export const MAX_JSON_LENGTH = 200000

export type PathSegment = { key: string } | { index: number }

/** 列表视图的一行：叶子路径 + 值（变量值一律按字符串保存） */
export interface LeafRow {
  path: string
  value: string
}

export type LeafType = 'string' | 'number' | 'boolean' | 'null'

export const leafTypeOf = (v: JsonValue | undefined): LeafType => {
  if (v === null) return 'null'
  if (typeof v === 'number') return 'number'
  if (typeof v === 'boolean') return 'boolean'
  return 'string'
}

export const typeLabelOf = (t: LeafType): string =>
  t === 'number' ? '数字' : t === 'boolean' ? '布尔' : t === 'null' ? '空值' : '文本'

/** 标量叶子 → 文本（null → "null"）：变量值一律按字符串保存 */
export const leafText = (v: JsonValue | undefined): string => (v === null || v === undefined ? 'null' : String(v))

/**
 * 归一化变量树：所有标量叶子转字符串（null → "null"），空对象 / 空数组保持原结构。
 * 与后端 VariablePath.normalize 行为一致；前端所有入草稿入口（列表重建、JSON 视图、导入）都要过一遍。
 * 返回新结构，不修改入参。
 */
export function normalizeTree(root: JsonValue | undefined | null): JsonValue {
  if (isObject(root)) {
    const out: JsonObject = {}
    for (const [key, value] of Object.entries(root)) out[key] = normalizeTree(value)
    return out
  }
  if (isArray(root)) return root.map((v) => normalizeTree(v))
  return leafText(root ?? null)
}

// ── key / 路径语法 ──

/** key 是否合法；合法返回 null，否则返回原因（与后端文案对齐） */
export function keyInvalidReason(key: string): string | null {
  if (!key) return '变量名不能为空'
  if (!key.trim()) return '变量名不能全为空格'
  if (key.length > MAX_KEY_LENGTH) return `变量名长度不能超过 ${MAX_KEY_LENGTH}：${key}`
  for (const ch of key) {
    if (FORBIDDEN_KEY_CHARS.includes(ch)) return `变量名不能包含字符 '${ch}'：${key}（禁止 ${FORBIDDEN_KEY_CHARS}）`
  }
  return null
}

/** 解析路径；非法返回原因（消息即原因） */
export function parsePath(path: string): { ok: true; segments: PathSegment[] } | { ok: false; reason: string } {
  if (!path) return { ok: false, reason: '路径不能为空' }
  if (path.length > MAX_PATH_LENGTH) return { ok: false, reason: `路径长度不能超过 ${MAX_PATH_LENGTH}` }
  const segments: PathSegment[] = []
  let i = 0
  let expectKey = true
  while (i < path.length) {
    const ch = path[i]
    if (ch === '[') {
      if (expectKey) return { ok: false, reason: '路径必须以变量名开头，不能直接以下标开始' }
      const close = path.indexOf(']', i)
      if (close < 0) return { ok: false, reason: "数组下标缺少 ']'" }
      const digits = path.slice(i + 1, close)
      if (!digits) return { ok: false, reason: '数组下标不能为空' }
      if (!/^\d+$/.test(digits)) return { ok: false, reason: `数组下标必须是数字：${digits}` }
      if (digits.length > 1 && digits.startsWith('0')) return { ok: false, reason: `数组下标不能有前导零：${digits}` }
      if (digits.length > 6) return { ok: false, reason: `数组下标过大：${digits}` }
      segments.push({ index: Number(digits) })
      i = close + 1
      expectKey = false
      if (i < path.length && path[i] !== '.' && path[i] !== '[') return { ok: false, reason: "数组下标后只能是 '.' 或 '['" }
      continue
    }
    if (ch === '.') {
      if (expectKey) return { ok: false, reason: "路径中出现空段（'.' 后缺少变量名）" }
      i++
      expectKey = true
      continue
    }
    const start = i
    while (i < path.length && path[i] !== '.' && path[i] !== '[') i++
    const key = path.slice(start, i)
    const reason = keyInvalidReason(key)
    if (reason) return { ok: false, reason }
    segments.push({ key })
    expectKey = false
    if (i < path.length && path[i] === '[') continue
    if (i < path.length && path[i] === '.') {
      i++
      expectKey = true
    }
  }
  if (expectKey) return { ok: false, reason: "路径不能以 '.' 结尾" }
  return { ok: true, segments }
}

export const isValidPath = (path: string): boolean => parsePath(path).ok

/** 段列表 → 规范路径 */
export function formatPath(segments: PathSegment[]): string {
  return segments
    .map((s, idx) => ('key' in s ? (idx === 0 ? s.key : `.${s.key}`) : `[${s.index}]`))
    .join('')
}

const isObject = (v: unknown): v is JsonObject => !!v && typeof v === 'object' && !Array.isArray(v)
const isArray = (v: unknown): v is JsonValue[] => Array.isArray(v)
const isLeaf = (v: unknown): boolean => !isObject(v) && !isArray(v)

// ── 展开 / 查找 ──

/**
 * 嵌套对象 → 叶子行（顺序与 JSON 书写顺序一致，数组按下标）。
 * 值一律转字符串（null → "null"），与后端 VariablePath.normalize 对齐。
 */
export function flattenLeaves(root: JsonValue | undefined | null): LeafRow[] {
  const out: LeafRow[] = []
  const walk = (node: JsonValue, prefix: string) => {
    if (isObject(node)) {
      for (const [key, value] of Object.entries(node)) {
        const path = prefix ? `${prefix}.${key}` : key
        if (isLeaf(value)) out.push({ path, value: leafText(value) })
        else walk(value as JsonValue, path)
      }
      return
    }
    if (isArray(node)) {
      node.forEach((value, idx) => {
        const path = `${prefix}[${idx}]`
        if (isLeaf(value)) out.push({ path, value: leafText(value) })
        else walk(value as JsonValue, path)
      })
    }
  }
  if (root === null || root === undefined) return out
  if (!isObject(root)) return out
  walk(root, '')
  return out
}

/** 变量树的叶子数量 */
export const countLeaves = (root: JsonValue | undefined | null): number => flattenLeaves(root).length

export type LookupResult =
  | { ok: true; value: string }
  | { ok: false; kind: 'syntax' | 'missing' | 'notLeaf' | 'outOfRange'; reason: string }

/** 按路径求值：区分语法非法 / 路径不存在 / 越界 / 引用了对象或数组 */
export function lookupPath(root: JsonValue | undefined | null, path: string): LookupResult {
  const parsed = parsePath(path)
  if (!parsed.ok) return { ok: false, kind: 'syntax', reason: `语法非法：${parsed.reason}` }
  let cur: JsonValue | undefined = root ?? undefined
  let walked = ''
  for (const seg of parsed.segments) {
    if ('key' in seg) {
      if (isArray(cur)) {
        return { ok: false, kind: 'missing', reason: `「${walked || '根'}」是数组，不能用 .${seg.key} 续接；请写 ${walked}[0].${seg.key}` }
      }
      if (!isObject(cur)) {
        return { ok: false, kind: 'missing', reason: `「${walked}」已经是值，不能再取下一级` }
      }
      walked = walked ? `${walked}.${seg.key}` : seg.key
      cur = cur[seg.key]
      if (cur === undefined) {
        const walkedSegs: PathSegment[] = []
        for (const s of parsed.segments) {
          walkedSegs.push(s)
          if (s === seg) break
        }
        return { ok: false, kind: 'missing', reason: `路径不存在：${formatPath(walkedSegs)}` }
      }
    } else {
      if (isObject(cur)) {
        return { ok: false, kind: 'missing', reason: `「${walked || '根'}」是对象，不能用 [${seg.index}] 取值` }
      }
      if (!isArray(cur)) {
        return { ok: false, kind: 'missing', reason: `「${walked}」已经是值，不能再用下标取值` }
      }
      if (seg.index >= cur.length) {
        return { ok: false, kind: 'outOfRange', reason: `数组「${walked}」只有 ${cur.length} 个元素（下标 0-${cur.length - 1}），[${seg.index}] 越界` }
      }
      walked = `${walked}[${seg.index}]`
      cur = cur[seg.index]
    }
  }
  if (isObject(cur)) return { ok: false, kind: 'notLeaf', reason: `「${walked}」是对象，不是叶子节点` }
  if (isArray(cur)) return { ok: false, kind: 'notLeaf', reason: `「${walked}」是数组，不是叶子节点` }
  if (cur === null || cur === undefined) return { ok: false, kind: 'missing', reason: `「${walked}」没有值` }
  return { ok: true, value: String(cur) }
}

// ── 校验（与后端 Light 版对齐，供保存前拦截） ──

/** 变量树结构校验；合法返回 null */
export function validateTree(root: JsonValue | undefined | null): string | null {
  if (!isObject(root)) return '环境变量必须是 JSON 对象（顶层不能是数组或标量）'
  let leaves = 0
  let tooDeep = false
  let tooMany = false

  const visit = (node: JsonValue, depth: number) => {
    if (isObject(node)) {
      if (depth > MAX_DEPTH) { tooDeep = true; return }
      for (const [key, value] of Object.entries(node)) {
        const reason = keyInvalidReason(key)
        if (reason) throw new Error(reason)
        visit(value, depth + 1)
      }
      return
    }
    if (isArray(node)) {
      if (depth > MAX_DEPTH) { tooDeep = true; return }
      if (node.length > MAX_ARRAY_LENGTH) throw new Error(`数组长度不能超过 ${MAX_ARRAY_LENGTH}`)
      node.forEach((v) => visit(v, depth + 1))
      return
    }
    leaves++
    if (leaves > MAX_LEAVES) tooMany = true
    if (node !== null && String(node).length > MAX_VALUE_LENGTH) throw new Error(`单个变量值长度不能超过 ${MAX_VALUE_LENGTH}`)
  }

  try {
    visit(root, 1)
  } catch (e) {
    return (e as Error).message
  }
  if (tooDeep) return `变量嵌套层级不能超过 ${MAX_DEPTH}`
  if (tooMany) return `变量叶子节点数量不能超过 ${MAX_LEAVES}`
  return null
}

// ── 列表行 → 变量树（实时重建 + 冲突提示） ──

export interface BuildTreeResult {
  root: JsonObject
  /** 行下标 → 错误文案（该行不会写入树） */
  errors: Record<number, string>
  firstError: string | null
}

/** 路径的父路径（用于报错定位）；顶层返回 "根" */
const parentPath = (path: string): string => {
  const parsed = parsePath(path)
  if (!parsed.ok || parsed.segments.length <= 1) return '根'
  return formatPath(parsed.segments.slice(0, -1))
}

/**
 * 叶子行 → 变量树。逐行写入，冲突行记入 errors 并跳过（其它行照常生效，便于边改边看）。
 * 冲突类型：路径语法非法 / 重复 / 跳号新增 / 节点已是数组却用 "." 续接 / 节点已是对象却用下标 / 节点已是值却继续取下级。
 */
export function buildTree(rows: LeafRow[]): BuildTreeResult {
  const root: JsonObject = {}
  const errors: Record<number, string> = {}
  let firstError: string | null = null

  const fail = (index: number, message: string) => {
    errors[index] = message
    if (!firstError) firstError = `第 ${index + 1} 行：${message}`
  }

  rows.forEach((row, index) => {
    const path = (row.path || '').trim()
    if (!path) {
      // 全空行（新增但未填写）忽略
      if (row.value.trim()) fail(index, '变量路径不能为空')
      return
    }
    const parsed = parsePath(path)
    if (!parsed.ok) { fail(index, parsed.reason); return }

    let cur: JsonObject | JsonValue[] = root
    for (let s = 0; s < parsed.segments.length; s++) {
      const seg = parsed.segments[s]
      const walked = formatPath(parsed.segments.slice(0, s + 1))
      const isLastSeg = s === parsed.segments.length - 1

      if ('key' in seg) {
        if (isArray(cur)) {
          fail(index, isLastSeg
            ? `「${parentPath(walked)}」是数组，不能用 .${seg.key} 续接；请写 ${parentPath(walked)}[0].${seg.key}`
            : `「${parentPath(walked)}」是数组，不能用 .${seg.key} 续接`)
          return
        }
        const obj = cur as JsonObject
        const existing = obj[seg.key]
        if (isLastSeg) {
          if (isObject(existing) || isArray(existing)) {
            fail(index, `「${walked}」已经是${isArray(existing) ? '数组' : '对象'}，不能再赋标量值`)
            return
          }
          if (existing !== undefined) {
            fail(index, `路径重复：${walked}`)
            return
          }
          obj[seg.key] = row.value
          return
        }
        if (existing === undefined) {
          const next = parsed.segments[s + 1]
          obj[seg.key] = 'index' in next ? [] : {}
          cur = obj[seg.key] as JsonObject | JsonValue[]
          continue
        }
        if (isLeaf(existing)) {
          fail(index, `「${walked}」已经是值，不能再取下一级`)
          return
        }
        cur = existing as JsonObject | JsonValue[]
        continue
      }

      // 数组下标段
      if (isObject(cur)) {
        fail(index, `「${walked}」是对象，不能用 [${seg.index}] 取值`)
        return
      }
      const arr = cur as JsonValue[]
      if (seg.index > arr.length) {
        const where = arr.length
          ? `当前只有 ${arr.length} 个元素（下标 0-${arr.length - 1}）`
          : '还是空的（应从 [0] 开始）'
        fail(index, `数组「${parentPath(walked)}」${where}，不能跳号新增 [${seg.index}]；若按 1 开始编号，请整体减 1（导入时可选择"从 1 开始"）`)
        return
      }
      if (isLastSeg) {
        if (seg.index < arr.length) { fail(index, `路径重复：${walked}`); return }
        arr.push(row.value)
        return
      }
      if (seg.index === arr.length) {
        const next = parsed.segments[s + 1]
        arr.push('index' in next ? [] : {})
        cur = arr[seg.index] as JsonObject | JsonValue[]
        continue
      }
      const node = arr[seg.index]
      if (isLeaf(node)) {
        fail(index, `「${walked}」已经是值，不能再取下一级`)
        return
      }
      cur = node as JsonObject | JsonValue[]
    }
  })

  return { root, errors, firstError }
}

/** 树 → 叶子行（供列表视图初始化 / JSON 改动后同步） */
export function rowsOfTree(root: JsonValue | undefined | null): LeafRow[] {
  return flattenLeaves(root)
}
