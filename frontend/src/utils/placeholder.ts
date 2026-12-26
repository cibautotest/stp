import type { Environment, PlaceholderResolution, PlaceholderSource } from '@/types'
import { flattenLeaves, isValidPath, lookupPath, parsePath, type JsonValue, type PathSegment } from '@/utils/variableTree'

/**
 * 占位符工具（前端纯函数）。
 * 语法与后端 PlaceholderScanner / 执行引擎 placeholder.ts 一致（见 nested-variable-paths design D3）：
 * `${路径}`（`贷款[0].主贷人.姓名`）；`$${路径}` 转义不计入；内容 1~500 字符、不含 } 与换行即视为占位符，
 * 语法是否合法、能否取到值由路径解析判定。
 */

export const PLACEHOLDER_RE = /\$\$\{([^}\n]{1,500})\}|\$\{([^}\n]{1,500})\}/g

export type TokenType = 'text' | 'escape' | 'placeholder'

export interface PlaceholderToken {
  type: TokenType
  /** 原文片段 */
  text: string
  /** 占位符 / 转义 token 的路径；文本 token 为 null */
  name: string | null
  /** 在原文中的区间 [from, to) */
  from: number
  to: number
}

/** 切分 token（含位置，供编辑器做高亮装饰） */
export function scanPlaceholders(text: string): PlaceholderToken[] {
  const tokens: PlaceholderToken[] = []
  if (!text) return tokens
  PLACEHOLDER_RE.lastIndex = 0
  let last = 0
  let m: RegExpExecArray | null
  while ((m = PLACEHOLDER_RE.exec(text)) !== null) {
    if (m.index > last) tokens.push({ type: 'text', text: text.slice(last, m.index), name: null, from: last, to: m.index })
    const isEscape = m[1] !== undefined
    tokens.push({ type: isEscape ? 'escape' : 'placeholder', text: m[0], name: isEscape ? m[1] : m[2], from: m.index, to: m.index + m[0].length })
    last = m.index + m[0].length
  }
  if (last < text.length) tokens.push({ type: 'text', text: text.slice(last), name: null, from: last, to: text.length })
  return tokens
}

/** 一个或多个文本中的占位符路径（去重，保持首次出现顺序） */
export function placeholderNames(text: string | string[] | null | undefined): string[] {
  const texts = Array.isArray(text) ? text : text ? [text] : []
  const out: string[] = []
  for (const t of texts) {
    for (const token of scanPlaceholders(t)) {
      if (token.type === 'placeholder' && token.name !== null && !out.includes(token.name)) out.push(token.name)
    }
  }
  return out
}

/**
 * 去掉整行注释（以 // 开头的行），用于扫描录制脚本：脚本头部的说明文字里会出现示例写法的占位符，
 * 它们不是用例引用的参数。只处理整行注释，行尾注释与字符串里的 "//"（如网址）原样保留。
 */
export function stripLineComments(text: string | null | undefined): string {
  return (text || '').replace(/^[ \t]*\/\/[^\n]*/gm, '')
}

/**
 * 把文本里的某个取值改成 ${变量}：按原文逐字查找，只替换"完整出现"的片段
 * （取值首尾是字母 / 数字 / 下划线时，两侧不能紧挨同类字符），已有占位符区域不动。
 */
export function replaceLiteralWithPlaceholder(text: string, literal: string, name: string): string {
  if (!text || !literal) return text || ''
  const placeholder = '${' + name + '}'
  // 已有占位符 / 转义的区域不参与替换
  const protectedRanges: Array<[number, number]> = []
  for (const m of text.matchAll(/\$\{[^}]*\}|\\\$/g)) {
    protectedRanges.push([m.index!, m.index! + m[0].length])
  }
  const overlapsProtected = (start: number, end: number) => protectedRanges.some(([s, e]) => start < e && s < end)
  const isWordChar = (c?: string) => !!c && /[A-Za-z0-9_]/.test(c)
  const headWord = isWordChar(literal[0])
  const tailWord = isWordChar(literal[literal.length - 1])
  let out = ''
  let from = 0
  let cursor = 0
  while (cursor <= text.length - literal.length) {
    const at = text.indexOf(literal, cursor)
    if (at < 0) break
    const end = at + literal.length
    cursor = end
    // 不满足边界 / 命中已有占位符：跳过这一处，不消耗任何文本
    if (headWord && isWordChar(text[at - 1])) continue
    if (tailWord && isWordChar(text[end])) continue
    if (overlapsProtected(at, end)) continue
    out += text.slice(from, at) + placeholder
    from = end
  }
  return out + text.slice(from)
}

// ── 环境变量树（供校验时给出精确原因） ──

let activeVariables: JsonValue | null = null

/**
 * 设置当前页面生效的环境变量树（由 usePlaceholderSuggestions 在环境切换时写入）。
 * 仅用于把"无值"细化成"路径不存在 / 越界 / 引用了对象"等具体原因；解析取值仍以 /params/resolve 为准。
 */
export function setActiveVariables(variables: JsonValue | null): void {
  activeVariables = variables
}

export const getActiveVariables = (): JsonValue | null => activeVariables

// ── 状态与原因 ──

/** ok = 有值；unresolved = 合法路径但取不到值；invalid = 语法非法 / 不可用（引用对象或数组） */
export type PlaceholderStatus = 'ok' | 'unresolved' | 'invalid'

export interface PlaceholderRow {
  name: string
  status: PlaceholderStatus
  /** 解析值（无来源时 undefined） */
  value?: string
  /** 具体原因（status 非 ok 时） */
  reason?: string
}

/** 单个占位符的状态：优先看解析结果，其次用本地变量树判定语法 */
export function placeholderStatusOf(name: string, resolution?: PlaceholderResolution | null): PlaceholderStatus {
  if (resolution?.values?.[name] !== undefined) return 'ok'
  const reason = resolution?.unresolvedReasons?.[name]
  if (reason && reason.startsWith('语法非法')) return 'invalid'
  if (!isValidPath(name)) return 'invalid'
  const local = localLookup(name)
  if (local && !local.ok && (local.kind === 'syntax' || local.kind === 'notLeaf')) return 'invalid'
  return 'unresolved'
}

/** 占位符不可用 / 取不到值的具体原因 */
export function placeholderReasonOf(name: string, resolution?: PlaceholderResolution | null): string {
  if (resolution?.values?.[name] !== undefined) return ''
  const remote = resolution?.unresolvedReasons?.[name]
  if (remote) {
    // 不带前缀的引用只查环境变量；用例变量里有同路径时提示可改写，不自动回退
    const suggestion = resolution?.suggestions?.[name]
    return suggestion ? `${remote}；用例变量中有同名变量，可改写为 \${${suggestion}}` : remote
  }
  const local = localLookup(name)
  if (local) return local.ok ? '' : local.reason
  return variableSourceOf(name) === 'case' ? '用例变量中没有该路径' : '当前用例未设置环境或环境中没有该路径'
}

/** 解析结果给出的改写建议：不带前缀的名字 → 建议改写成的带前缀名字 */
export const rewriteSuggestionOf = (name: string, resolution?: PlaceholderResolution | null): string | null =>
  resolution?.values?.[name] === undefined ? resolution?.suggestions?.[name] ?? null : null

function localLookup(name: string) {
  if (!activeVariables) return null
  if (isNamespacedRoot(activeVariables)) {
    // 带前缀按"来源.路径"查；不带前缀只查环境变量（env 子树）
    const lookupName = splitVariableName(name) ? name : `env.${name}`
    const result = lookupPath(activeVariables, lookupName)
    return result.ok ? result : { ...result, reason: result.reason.replace(`env.${name}`, name) }
  }
  return lookupPath(activeVariables, name)
}

/** 一批占位符的状态（用于输入框状态点 / 弹层列表） */
export function classifyPlaceholders(names: string[], resolution?: PlaceholderResolution | null): PlaceholderRow[] {
  return names.map((name) => {
    const status = placeholderStatusOf(name, resolution)
    return {
      name,
      status,
      value: resolution?.values?.[name],
      reason: status === 'ok' ? undefined : placeholderReasonOf(name, resolution),
    }
  })
}

/** 执行弹窗参数表 → 覆盖值（留空 = 不覆盖；key 为变量路径） */
export function buildParamOverrides(rows: Array<{ name: string; value?: string | null }>): Record<string, string> {
  const out: Record<string, string> = {}
  for (const r of rows) {
    if (r.name && r.value !== undefined && r.value !== null && r.value.trim() !== '') out[r.name] = r.value
  }
  return out
}

// ── 路径联想补全 ──

/** 联想列表里"展示全部变量…"那一项的显示名（编辑器与输入框共用） */
export const SHOW_ALL_LABEL = '展示全部变量…'

/** 光标所在的占位符上下文：已完成前缀 + 正在输入的片段 */
export interface PathContext {
  /** 已完成的前缀路径（如 `贷款[0]`），空串表示顶层 */
  prefix: string
  /** 正在输入的片段（key 前缀或下标数字） */
  segment: string
  /** 片段在 textBeforeCursor 中的起点 */
  from: number
  /** key：正在输入字段名；index：正在输入数组下标 */
  mode: 'key' | 'index'
}

const KEY_FRAGMENT_RE = /^[^.[\]()"'`\\${}]*$/

/**
 * 光标前文本 → 正在输入的占位符上下文。
 * 仅当光标处于"未闭合的 `${` 之后且没有 `}` / 换行"时命中；刚输入 `${` 时前缀与片段都为空。
 */
export function placeholderQueryAt(textBeforeCursor: string): PathContext | null {
  const open = textBeforeCursor.lastIndexOf('${')
  if (open < 0) return null
  if (open > 0 && textBeforeCursor[open - 1] === '$') return null
  const content = textBeforeCursor.slice(open + 2)
  if (/[}\n\r]/.test(content) || content.length > 200) return null

  const lastOpen = content.lastIndexOf('[')
  const lastClose = content.lastIndexOf(']')
  if (lastOpen > lastClose) {
    const prefixRaw = content.slice(0, lastOpen)
    const segment = content.slice(lastOpen + 1)
    if (prefixRaw && !isValidPath(prefixRaw)) return null
    if (!/^\d*$/.test(segment)) return null
    return { prefix: prefixRaw, segment, from: open + 2 + lastOpen + 1, mode: 'index' }
  }

  const dot = content.lastIndexOf('.')
  const prefixRaw = dot >= 0 ? content.slice(0, dot) : ''
  const segment = dot >= 0 ? content.slice(dot + 1) : content
  if (prefixRaw && !isValidPath(prefixRaw)) return null
  if (segment && !KEY_FRAGMENT_RE.test(segment)) return null
  return { prefix: prefixRaw, segment, from: open + 2 + (dot + 1), mode: 'key' }
}

export interface PathCandidate {
  /** 显示文本：字段名或 `[n]` */
  label: string
  kind: 'object' | 'array' | 'leaf'
  /** 完整路径（已含前缀与下标） */
  path: string
  /** 叶子当前值 */
  value?: string
  /** 所属变量组：用例变量 / 环境变量（只在带来源的变量树下出现） */
  source?: VariableSourcePrefix
}

const isObj = (v: unknown): v is Record<string, JsonValue> => !!v && typeof v === 'object' && !Array.isArray(v)

// ── 来源前缀：case. 用例变量 / env. 环境变量（openspec/changes/case-variables design D2） ──

export type VariableSourcePrefix = 'case' | 'env'

export const VARIABLE_SOURCE_LABEL: Record<VariableSourcePrefix, string> = {
  case: '用例变量',
  env: '环境变量',
}

/** 带来源的变量树上的标记（不可枚举，避免被当成变量） */
const NS_FLAG = '__stpNamespaced'

/** 拆分带来源前缀的占位符名：`case.订单.编号` → { source: 'case', path: '订单.编号' }；无前缀返回 null */
export function splitVariableName(name: string): { source: VariableSourcePrefix; path: string } | null {
  for (const source of ['case', 'env'] as VariableSourcePrefix[]) {
    if (name.startsWith(source + '.') && name.length > source.length + 1) {
      return { source, path: name.slice(source.length + 1) }
    }
  }
  return null
}

/** 占位符名所指的变量组：带前缀按前缀；不带前缀（存量写法）指环境变量 */
export function variableSourceOf(name: string): VariableSourcePrefix {
  return splitVariableName(name)?.source ?? 'env'
}

/** 把用例变量树与环境变量树合成一棵带来源的虚拟树：{ case: …, env: … } */
export function namespacedTree(
  caseTree: Record<string, JsonValue> | null | undefined,
  envTree: Record<string, JsonValue> | null | undefined,
): Record<string, JsonValue> {
  const root: Record<string, JsonValue> = { case: caseTree ?? {}, env: envTree ?? {} }
  Object.defineProperty(root, NS_FLAG, { value: true, enumerable: false })
  return root
}

/** 变量树里某个变量组的子树（普通环境变量树返回 null） */
export function subtreeOf(root: JsonValue | null | undefined, source: VariableSourcePrefix): Record<string, JsonValue> | null {
  if (!isNamespacedRoot(root)) return null
  const sub = root[source]
  return isObj(sub) ? sub : {}
}

export const isNamespacedRoot = (root: JsonValue | null | undefined): root is Record<string, JsonValue> =>
  isObj(root) && (root as Record<string, unknown>)[NS_FLAG] === true

/** 用例变量 JSON 字符串 → 变量树（解析失败返回空对象） */
export function caseVariablesTree(caseVariables: string | null | undefined): Record<string, JsonValue> {
  if (!caseVariables) return {}
  try {
    const parsed = JSON.parse(caseVariables) as JsonValue
    return isObj(parsed) ? parsed : {}
  } catch {
    return {}
  }
}

/**
 * 把文本里不带前缀的占位符 `${name}` 改写成 `${target}`（如 `订单.编号` → `case.订单.编号`）。
 * 只改未转义的占位符，整名精确匹配。
 */
export function rewritePlaceholder(text: string, name: string, target: string): string {
  if (!text || !name) return text || ''
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  return text.replace(new RegExp(`(?<!\\$)\\$\\{${escaped}\\}`, 'g'), '${' + target + '}')
}

/** 走到前缀对应的节点；失败返回 undefined */
function nodeAt(root: JsonValue | null | undefined, segments: PathSegment[]): JsonValue | undefined {
  let cur: JsonValue | undefined = root ?? undefined
  for (const seg of segments) {
    if ('key' in seg) {
      if (!isObj(cur)) return undefined
      cur = cur[seg.key]
    } else {
      if (!Array.isArray(cur)) return undefined
      cur = cur[seg.index]
    }
    if (cur === undefined) return undefined
  }
  return cur
}

const kindOf = (v: JsonValue): 'object' | 'array' | 'leaf' => isObj(v) ? 'object' : Array.isArray(v) ? 'array' : 'leaf'

/** 按上下文从变量树取候选：前缀匹配优先、其次包含；最多 limit 条 */
export function suggestPaths(
  root: JsonValue | null | undefined,
  ctx: PathContext | null,
  limit = 12,
): PathCandidate[] {
  if (!root || !ctx) return []
  const parsed = ctx.prefix ? parsePath(ctx.prefix) : { ok: true as const, segments: [] as PathSegment[] }
  if (!parsed.ok) return []
  const node = nodeAt(root, parsed.segments)
  if (node === undefined) return []

  if (ctx.mode === 'index') {
    if (!Array.isArray(node)) return []
    const source = sourceOfPrefix(root, ctx.prefix)
    return node.slice(0, Math.max(limit, 12)).map((v, idx) => ({
      label: `[${idx}]`,
      kind: kindOf(v),
      path: `${ctx.prefix}[${idx}]`,
      value: kindOf(v) === 'leaf' && v !== null ? String(v) : undefined,
      source,
    }))
  }

  if (!isObj(node)) return []
  const q = ctx.segment.toLowerCase()
  // 顶层 + 带来源的变量树：两套变量的顶层键合并列出，每项标注"用例变量 / 环境变量"，路径自动带前缀
  const groups: Array<{ sub: Record<string, JsonValue>; source: VariableSourcePrefix | undefined; base: string }> =
    ctx.prefix || !isNamespacedRoot(node)
      ? [{ sub: node, source: sourceOfPrefix(root, ctx.prefix), base: ctx.prefix }]
      : [
          { sub: subtreeOf(node, 'case') ?? {}, source: 'case', base: 'case' },
          { sub: subtreeOf(node, 'env') ?? {}, source: 'env', base: 'env' },
        ]
  const all = groups.flatMap(({ sub, source, base }) =>
    Object.entries(sub).map(([key, v]) => ({
      label: key,
      kind: kindOf(v),
      path: base ? `${base}.${key}` : key,
      value: kindOf(v) === 'leaf' && v !== null ? String(v) : undefined,
      source,
    })),
  )
  const starts = all.filter((c) => c.label.toLowerCase().startsWith(q)).sort((a, b) => a.label.localeCompare(b.label))
  const contains = all.filter((c) => !c.label.toLowerCase().startsWith(q) && c.label.toLowerCase().includes(q)).sort((a, b) => a.label.localeCompare(b.label))
  return [...starts, ...contains].slice(0, limit)
}

/**
 * 变量名模糊搜索：在变量树的全部叶子中按路径 / 值包含关键字过滤（大小写不敏感），
 * 供 `${` 联想弹窗顶部的搜索框使用。带来源的虚拟树路径保留 `case.` / `env.` 前缀并带 source，
 * 路径命中排在仅值命中之前；最多返回 limit 条。
 */
export function searchVariableCandidates(
  root: JsonValue | null | undefined,
  keyword: string,
  limit = 50,
): PathCandidate[] {
  const q = (keyword || '').trim().toLowerCase()
  if (!q || !root) return []
  const namespaced = isNamespacedRoot(root)
  const byPath: PathCandidate[] = []
  const byValue: PathCandidate[] = []
  for (const leaf of flattenLeaves(root)) {
    const pathHit = leaf.path.toLowerCase().includes(q)
    const valueHit = !pathHit && leaf.value.toLowerCase().includes(q)
    if (!pathHit && !valueHit) continue
    const candidate: PathCandidate = {
      label: leaf.path,
      kind: 'leaf',
      path: leaf.path,
      value: leaf.value,
      source: namespaced ? variableSourceOf(leaf.path) : undefined,
    }
    if (pathHit) byPath.push(candidate)
    else byValue.push(candidate)
  }
  return [...byPath, ...byValue].slice(0, limit)
}

/** 前缀路径所属的变量组：`case.订单` → case；`env` → env；普通环境变量树返回 undefined */
function sourceOfPrefix(root: JsonValue | null | undefined, prefix: string): VariableSourcePrefix | undefined {
  if (!isNamespacedRoot(root)) return undefined
  const first = prefix.split(/[.[]/, 1)[0]
  return first === 'case' || first === 'env' ? first : undefined
}

/**
 * 选中候选后要插入的文本（替换正在输入的片段之后的增量）：
 * 对象补 "."、数组补 "["、叶子补 "}"；下标模式用户已输入 "["，只需补 "n]"。
 * 插入的是候选路径里当前前缀之后的部分（顶层合并联想时路径带 `case.` / `env.`，不能只插字段名）。
 */
export function insertTextFor(candidate: PathCandidate, ctx: PathContext): string {
  const base = ctx.mode === 'index'
    ? `${candidate.label.replace(/^\[|\]$/g, '')}]`
    : ctx.prefix ? candidate.path.slice(ctx.prefix.length + 1) : candidate.path
  if (candidate.kind === 'object') return `${base}.`
  if (candidate.kind === 'array') return `${base}[`
  return `${base}}`
}

/**
 * 全景选择器用：把光标所在占位符的内容整段替换为完整路径（并补右括号）。
 * 与 completePlaceholder 的区别是替换范围从 `${` 之后开始，而不是当前片段。
 */
export function replacePathAt(value: string, caret: number, path: string): { value: string; caret: number } | null {
  const head = value.slice(0, caret)
  const open = head.lastIndexOf('${')
  if (open < 0) return null
  if (open > 0 && head[open - 1] === '$') return null
  const rest = value.slice(caret)
  const hasClose = rest.startsWith('}')
  const insert = hasClose ? path : `${path}}`
  return {
    value: value.slice(0, open + 2) + insert + rest,
    caret: open + 2 + insert.length + (hasClose ? 1 : 0),
  }
}

/** 用候选补全：替换光标处正在输入的片段；不在占位符内返回 null */
export function completePlaceholder(value: string, caret: number, candidate: PathCandidate): { value: string; caret: number } | null {
  const ctx = placeholderQueryAt(value.slice(0, caret))
  if (!ctx) return null
  const insert = insertTextFor(candidate, ctx)
  // 已存在右括号时不再重复补，光标落到右括号之后
  const rest = value.slice(caret)
  const hasClose = insert.endsWith('}') && rest.startsWith('}')
  const text = hasClose ? insert.slice(0, -1) : insert
  return {
    value: value.slice(0, ctx.from) + text + rest,
    caret: ctx.from + text.length + (hasClose ? 1 : 0),
  }
}

/**
 * 测试地址格式是否可接受：以 http:// 或 https:// 开头，**或以占位符开头**
 * （如 `${baseUrl}/order`——协议与域名在执行时由环境变量补出，前端不能按字面量校验）。
 */
export function isTestUrlAcceptable(url: string): boolean {
  const text = (url || '').trim()
  if (!text) return false
  if (/^https?:\/\//i.test(text)) return true
  const first = scanPlaceholders(text)[0]
  return first?.type === 'placeholder' && first.from === 0
}

/** 环境对象 → 变量树（解析失败返回空对象） */
export function environmentTree(environment: Environment | null | undefined): Record<string, JsonValue> {
  if (!environment?.variables) return {}
  try {
    const parsed = JSON.parse(environment.variables) as JsonValue
    return isObj(parsed) ? parsed : {}
  } catch {
    return {}
  }
}

// ── 参数替换预览 ──

export type PreviewSegment =
  | { kind: 'text'; text: string }
  /** 被参数值替换而来的内容：高亮展示，悬浮显示由哪个参数、什么来源替换而来 */
  | { kind: 'replaced'; text: string; name: string; source: PlaceholderSource }
  /** 无取值的占位符：执行时原样输出 */
  | { kind: 'unresolved'; text: string; name: string }

/**
 * 占位符替换预览（与执行引擎渲染规则一致：单遍、不递归，`$${路径}` 转义按字面量 `${路径}` 输出）。
 * 相邻占位符各自独立分段（同一段高亮对应一个来源）；无解析结果时占位符标记为未解析。
 */
export function resolvePreview(text: string | null | undefined, resolution: PlaceholderResolution | null | undefined): PreviewSegment[] {
  const out: PreviewSegment[] = []
  if (!text) return out
  const values = resolution?.values ?? {}
  const sources = resolution?.sources ?? {}
  const pushText = (t: string) => {
    if (!t) return
    const last = out[out.length - 1]
    if (last && last.kind === 'text') last.text += t
    else out.push({ kind: 'text', text: t })
  }
  for (const token of scanPlaceholders(text)) {
    if (token.type === 'escape') { pushText('${' + (token.name ?? '') + '}'); continue }
    if (token.type === 'placeholder' && token.name !== null) {
      const value = values[token.name]
      if (value !== undefined) out.push({ kind: 'replaced', text: value, name: token.name, source: sources[token.name] ?? 'env' })
      else out.push({ kind: 'unresolved', text: token.text, name: token.name })
      continue
    }
    pushText(token.text)
  }
  return out
}

/** 替换后的纯文本（分段拼接） */
export function resolvePreviewText(text: string | null | undefined, resolution: PlaceholderResolution | null | undefined): string {
  return resolvePreview(text, resolution).map((s) => s.text).join('')
}
