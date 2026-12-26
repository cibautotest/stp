import yaml from 'js-yaml'
import type { CaseCacheShard } from '@/types'

/** 缓存内容中的一个节点（Midscene cache 顶层 caches[] 的一项） */
export interface CacheNodeView {
  index: number
  type: string
  prompt: string
  meta: string
  body: string
}

export interface ParsedCacheView {
  nodes: CacheNodeView[]
  raw: string
  parseError?: string
}

export type CacheTabKind = 'legacy' | 'shard'

export interface CacheTab {
  key: string
  kind: CacheTabKind
  cacheKey?: string
  label: string
  /** 分片原始 cacheKey（用于副标题展示） */
  sublabel?: string
  content: string
  bytes: number
}

/** 删除单个缓存页签的事件载荷 */
export interface DeleteCacheTabPayload {
  kind: CacheTabKind
  cacheKey?: string
  key: string
  label: string
}

export const LEGACY_CACHE_TAB_KEY = '__legacy__'

// ── 缓存文本代码视图（语法高亮 + 行内折叠，类似 JSON Viewer） ──

export interface CodeToken {
  text: string
  /** 语法着色类别：key / str / num / bool / op / punct / comment / ws / plain */
  cls: string
}

export interface CacheCodeLine {
  /** 原始行号（1-based） */
  no: number
  indent: number
  raw: string
  tokens: CodeToken[]
  /** 该行可折叠时对应的折叠区域 id */
  foldId?: number
  /** 折叠时隐藏的行数 */
  foldCount?: number
  /** 折叠后展示的摘要（节点 prompt） */
  foldSummary?: string
  /** 是否为缓存节点首行（- type: ...） */
  isNodeHeader?: boolean
  /** `locate: xxx` 引用及其匹配到的顶层 locate 节点数据 */
  locateRef?: LocateRefView
}

export interface LocateRefView {
  /** locate 行引用的 prompt */
  prompt: string
  /** 是否匹配到 `type: locate` 缓存节点 */
  matched: boolean
  /** 匹配到的节点序号（caches[] 内 1-based） */
  nodeIndex?: number
  /** locate 节点 cache.xpaths */
  xpaths?: string[]
  /** 整个 locate 节点数据（type/prompt/cache 等全部字段，YAML 文本） */
  nodeYaml?: string
}

export interface CacheCodeFold {
  id: number
  start: number
  end: number
  isNodeHeader: boolean
  summary?: string
}

export interface CacheCodeView {
  lines: CacheCodeLine[]
  folds: CacheCodeFold[]
}

const splitComment = (text: string): { code: string; comment: string } => {
  let quote: string | null = null
  for (let i = 0; i < text.length; i++) {
    const c = text[i]
    if (quote) {
      if (c === quote && text[i - 1] !== '\\') quote = null
      continue
    }
    if (c === '"' || c === "'") { quote = c; continue }
    if (c === '#' && (i === 0 || /\s/.test(text[i - 1]))) {
      return { code: text.slice(0, i), comment: text.slice(i) }
    }
  }
  return { code: text, comment: '' }
}

const valueTokens = (value: string): CodeToken[] => {
  if (!value) return []
  if (/^(['"]).*\1$/.test(value)) return [{ text: value, cls: 'str' }]
  if (/^(true|false|null|~)$/i.test(value)) return [{ text: value, cls: 'bool' }]
  if (/^-?\d+(\.\d+)*$/.test(value)) return [{ text: value, cls: 'num' }]
  if (/^[|>][-+]?\d*$/.test(value)) return [{ text: value, cls: 'op' }]
  return [{ text: value, cls: 'str' }]
}

/** 单行 YAML 语法着色（轻量词法，满足缓存查看的可读性需求） */
export function tokenizeYamlLine(raw: string): CodeToken[] {
  const tokens: CodeToken[] = []
  const lead = raw.match(/^\s*/)?.[0] || ''
  if (lead) tokens.push({ text: lead, cls: 'ws' })
  let rest = raw.slice(lead.length)
  if (rest.startsWith('- ') || rest === '-') {
    tokens.push({ text: '-', cls: 'punct' })
    if (rest.length > 1) tokens.push({ text: ' ', cls: 'ws' })
    rest = rest.slice(1).replace(/^ /, '')
  }
  const { code, comment } = splitComment(rest)
  const trimmed = code.replace(/\s+$/, '')
  const trailing = code.slice(trimmed.length)
  const kv = trimmed.match(/^([^\s:'"][^:]*?):(\s*)(.*)$/)
  if (kv) {
    tokens.push({ text: kv[1], cls: 'key' })
    tokens.push({ text: ':', cls: 'punct' })
    if (kv[2]) tokens.push({ text: kv[2], cls: 'ws' })
    tokens.push(...valueTokens(kv[3]))
  } else if (trimmed) {
    tokens.push({ text: trimmed, cls: code.trimStart().startsWith('/') ? 'str' : 'plain' })
  }
  if (trailing) tokens.push({ text: trailing, cls: 'ws' })
  if (comment) tokens.push({ text: comment, cls: 'comment' })
  return tokens
}

const indentOf = (raw: string): number => (raw.match(/^\s*/)?.[0] || '').length

const stripQuotes = (text: string): string => text.trim().replace(/^(['"])(.*)\1$/, '$2').trim()

/** 从缓存 YAML 中收集顶层 `type: locate` 节点（prompt → cache 数据） */
const collectLocateNodes = (content: string): Map<string, LocateRefView> => {
  const map = new Map<string, LocateRefView>()
  let doc: unknown
  try {
    doc = yaml.load(content || '')
  } catch {
    return map
  }
  if (!isRecord(doc) || !Array.isArray(doc.caches)) return map
  doc.caches.forEach((item, idx) => {
    if (!isRecord(item)) return
    if (asText(item.type).trim() !== 'locate') return
    const prompt = stripQuotes(asText(item.prompt))
    if (!prompt || map.has(prompt)) return
    const cacheObj = isRecord(item.cache) ? item.cache : null
    const xpaths = Array.isArray(cacheObj?.xpaths) ? cacheObj!.xpaths.map(asText) : []
    map.set(prompt, {
      prompt,
      matched: true,
      nodeIndex: idx + 1,
      xpaths,
      nodeYaml: dumpYaml(item),
    })
  })
  return map
}

/**
 * 将 Midscene 缓存 YAML 转成代码视图数据：
 * - 每行带语法着色 token
 * - 按缩进识别父子关系，任何有子行的节点都可折叠（类似 JSON Viewer 的文本折叠）
 * - 缓存节点首行（`- type:`）标记为节点折叠，并提取其后 `prompt` 作为折叠摘要
 */
export function buildCacheCodeView(content: string): CacheCodeView {
  const rawLines = (content || '').replace(/\r\n?/g, '\n').split('\n')
  while (rawLines.length && !rawLines[rawLines.length - 1].trim()) rawLines.pop()
  const lines: CacheCodeLine[] = rawLines.map((raw, i) => ({
    no: i + 1,
    indent: indentOf(raw),
    raw,
    tokens: tokenizeYamlLine(raw),
  }))
  const folds: CacheCodeFold[] = []

  // `locate: xxx` 引用（多出现在 plan 节点的 yamlWorkflow 内）→ 关联顶层 locate 缓存节点
  const locateMap = collectLocateNodes(content)
  rawLines.forEach((raw, i) => {
    const m = raw.match(/^(\s*locate:\s*)(.+?)\s*$/)
    if (!m) return
    const prompt = stripQuotes(m[2])
    if (!prompt) return
    const found = locateMap.get(prompt)
    lines[i].locateRef = found
      ? { ...found }
      : { prompt, matched: false }
  })

  for (let i = 0; i < rawLines.length; i++) {
    if (!rawLines[i].trim()) continue
    const indent = lines[i].indent
    let next = i + 1
    while (next < rawLines.length && !rawLines[next].trim()) next++
    if (next >= rawLines.length || lines[next].indent <= indent) continue
    let end = next
    for (let k = next + 1; k < rawLines.length; k++) {
      if (!rawLines[k].trim()) continue
      if (lines[k].indent <= indent) break
      end = k
    }
    // 折叠区间不包含尾部空行
    while (end > next && !rawLines[end].trim()) end--

    const trimmed = rawLines[i].trim()
    const isNodeHeader = /^-\s+type:/.test(trimmed)
    let summary: string | undefined
    if (isNodeHeader) {
      for (let k = next; k <= end; k++) {
        const m = rawLines[k].match(/^\s*prompt:\s*(.*?)\s*$/)
        if (m?.[1]) {
          const text = m[1].replace(/^(['"])(.*)\1$/, '$2').trim()
          summary = text.length > 42 ? `${text.slice(0, 42)}…` : text
          break
        }
      }
    }
    const fold: CacheCodeFold = {
      id: folds.length,
      start: i,
      end,
      isNodeHeader,
      summary,
    }
    folds.push(fold)
    lines[i].foldId = fold.id
    lines[i].foldCount = end - i
    lines[i].foldSummary = summary
    if (isNodeHeader) lines[i].isNodeHeader = true
  }

  return { lines, folds }
}

const isRecord = (v: unknown): v is Record<string, unknown> =>
  !!v && typeof v === 'object' && !Array.isArray(v)

const asText = (v: unknown): string => (typeof v === 'string' ? v : v == null ? '' : String(v))

const dumpYaml = (value: unknown): string => {
  try {
    return yaml.dump(value, { lineWidth: -1, noRefs: true }).trimEnd()
  } catch {
    return String(value)
  }
}

const describeCacheData = (cache: Record<string, unknown>): string => {
  const xpaths = Array.isArray(cache.xpaths) ? cache.xpaths.length : 0
  if (xpaths > 0) return `${xpaths} 个 xpath`
  const keys = Object.keys(cache)
  return keys.length ? `缓存字段：${keys.join(' / ')}` : '缓存数据'
}

const toNodeView = (item: unknown, i: number): CacheNodeView => {
  if (!isRecord(item)) {
    return { index: i, type: 'node', prompt: `节点 ${i + 1}`, meta: '', body: dumpYaml(item) }
  }
  const type = asText(item.type).trim() || 'node'
  const prompt = asText(item.prompt).trim() || `节点 ${i + 1}`
  if (typeof item.yamlWorkflow === 'string') {
    return {
      index: i,
      type,
      prompt,
      meta: 'yamlWorkflow',
      body: item.yamlWorkflow.trimEnd(),
    }
  }
  if (isRecord(item.cache)) {
    return {
      index: i,
      type,
      prompt,
      meta: describeCacheData(item.cache),
      body: dumpYaml(item.cache),
    }
  }
  const rest: Record<string, unknown> = { ...item }
  delete rest.type
  delete rest.prompt
  return {
    index: i,
    type,
    prompt,
    meta: Object.keys(rest).length ? Object.keys(rest).join(' / ') : '',
    body: dumpYaml(rest),
  }
}

/** 解析 Midscene 缓存 YAML：按 caches[] 节点拆分（供折叠展示）；异常时退回原始文本 */
export function parseCacheContent(content: string): ParsedCacheView {
  const raw = content || ''
  if (!raw.trim()) return { nodes: [], raw }
  let doc: unknown
  try {
    doc = yaml.load(raw)
  } catch (e: any) {
    return { nodes: [], raw, parseError: e?.message || 'YAML 解析失败' }
  }
  const list = isRecord(doc) && Array.isArray(doc.caches) ? doc.caches : null
  if (!list) return { nodes: [], raw }
  return { nodes: list.map((item, i) => toNodeView(item, i)), raw }
}

export function formatCacheSize(bytes: number): string {
  if (!bytes) return '0 KB'
  return bytes > 1024 * 1024
    ? `${(bytes / 1024 / 1024).toFixed(1)} MB`
    : `${(bytes / 1024).toFixed(1)} KB`
}

const bytesOf = (text: string): number => {
  try {
    return new Blob([text || '']).size
  } catch {
    return (text || '').length
  }
}

/**
 * 缓存页签：单一基础缓存（test_cases.cache_content）+ 按环境分片缓存（case_caches）。
 * 顺序：基础缓存 → 基础分片（cacheKey=base）→ 各环境（按环境名称排序）。
 */
export function buildCacheTabs(
  content: string,
  shards: CaseCacheShard[],
  shardLabels: Record<string, string> = {},
): CacheTab[] {
  const tabs: CacheTab[] = []
  const hasLegacy = !!content && content.trim().length > 0
  if (hasLegacy) {
    tabs.push({
      key: LEGACY_CACHE_TAB_KEY,
      kind: 'legacy',
      label: '基础缓存',
      sublabel: 'cache_content',
      content,
      bytes: bytesOf(content),
    })
  }

  const rows = (shards || []).filter(s => s && s.cacheKey)
  const baseRows = rows.filter(s => s.cacheKey === 'base')
  const envRows = rows
    .filter(s => s.cacheKey !== 'base')
    .map(s => {
      const raw = s.content || ''
      const label = shardLabels[s.cacheKey] || s.cacheKey
      return {
        key: s.cacheKey,
        kind: 'shard' as const,
        cacheKey: s.cacheKey,
        label,
        sublabel: s.cacheKey,
        content: raw,
        bytes: bytesOf(raw),
      }
    })
    .sort((a, b) => a.label.localeCompare(b.label, 'zh-Hans-CN'))

  for (const s of baseRows) {
    const raw = s.content || ''
    tabs.push({
      key: s.cacheKey,
      kind: 'shard',
      cacheKey: s.cacheKey,
      label: hasLegacy ? '基础缓存（分片）' : '基础缓存',
      sublabel: 'base',
      content: raw,
      bytes: bytesOf(raw),
    })
  }
  tabs.push(...envRows)
  return tabs
}
