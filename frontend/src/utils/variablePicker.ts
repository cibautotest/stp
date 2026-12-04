import { leafText, type JsonObject, type JsonValue } from './variableTree'

/**
 * "展示全部变量"弹窗的数据加工（纯函数）：把嵌套变量树转成树节点，并提供按路径 / 值搜索的叶子列表。
 * 规则与变量路径一致：只有叶子可选，对象与数组仅用于展开导航。
 */

export type PickerKind = 'object' | 'array' | 'leaf'

export interface PickerNode {
  /** 完整路径（同时作为 el-tree 的 node-key） */
  path: string
  /** 显示的字段名（数组元素显示为 [n]） */
  key: string
  kind: PickerKind
  /** 叶子值文本（对象/数组为空） */
  value?: string
  children?: PickerNode[]
}

const isObject = (v: unknown): v is JsonObject => !!v && typeof v === 'object' && !Array.isArray(v)
const isArray = (v: unknown): v is JsonValue[] => Array.isArray(v)

const kindOf = (v: JsonValue): PickerKind => (isObject(v) ? 'object' : isArray(v) ? 'array' : 'leaf')

/** 嵌套对象 → 树节点（顺序与 JSON 书写顺序一致） */
export function buildPickerTree(root: JsonValue | null | undefined): PickerNode[] {
  if (!isObject(root)) return []
  return Object.entries(root).map(([key, value]) => buildNode(key, key, value))
}

function buildNode(key: string, path: string, value: JsonValue): PickerNode {
  const kind = kindOf(value)
  if (kind === 'leaf') return { key, path, kind, value: leafText(value) }
  const children = kind === 'array'
    ? (value as JsonValue[]).map((child, idx) => buildNode(`[${idx}]`, `${path}[${idx}]`, child))
    : Object.entries(value as JsonObject).map(([childKey, child]) => buildNode(childKey, `${path}.${childKey}`, child))
  return { key, path, kind, children }
}

/** 所有叶子节点（深度优先，顺序与树一致） */
export function pickerLeaves(nodes: PickerNode[]): PickerNode[] {
  const out: PickerNode[] = []
  const walk = (list: PickerNode[]) => {
    for (const node of list) {
      if (node.kind === 'leaf') out.push(node)
      else if (node.children) walk(node.children)
    }
  }
  walk(nodes)
  return out
}

/**
 * 搜索叶子：路径与值**同时**匹配（大小写不敏感），无需用户选择模式。
 * 命中路径的结果排在前面，其次才是仅命中值的（"只记得值里有 1212"也能找到）。
 */
export function searchPickerLeaves(nodes: PickerNode[], keyword: string, limit = 200): PickerNode[] {
  const q = (keyword || '').trim().toLowerCase()
  if (!q) return []
  const byPath: PickerNode[] = []
  const byValue: PickerNode[] = []
  for (const leaf of pickerLeaves(nodes)) {
    if (leaf.path.toLowerCase().includes(q)) byPath.push(leaf)
    else if ((leaf.value ?? '').toLowerCase().includes(q)) byValue.push(leaf)
    if (byPath.length + byValue.length >= limit) break
  }
  return [...byPath, ...byValue].slice(0, limit)
}
