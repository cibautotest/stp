import { leafText, type JsonObject, type JsonValue } from './variableTree'
import { isNamespacedRoot } from './placeholder'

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

export type PickerSource = 'case' | 'env'

export interface PickerSourceView {
  /** 该来源的树节点（带来源的虚拟树路径保留 case. / env. 前缀，供插入完整引用） */
  nodes: PickerNode[]
  /** 该来源的原始变量树（JSON 视图 / 复制时不再包 case / env 外壳） */
  tree: JsonObject
}

export interface PickerSources {
  /** 输入是否为带来源的虚拟树（{ case, env }） */
  namespaced: boolean
  sources: Record<PickerSource, PickerSourceView>
}

/**
 * 按变量来源拆分全景选择器数据：
 * - 带来源的虚拟树：用例变量 / 环境变量各自成组，节点直接取 case / env 分组下的子节点
 *   （路径仍带前缀，JSON 根对象直接是该来源的变量树，不再出现 case / env 外层）；
 * - 普通变量树（只有环境变量）：全部归入 env，路径不带前缀。
 */
export function splitPickerSources(root: JsonValue | null | undefined): PickerSources {
  if (isNamespacedRoot(root)) {
    const nodes = buildPickerTree(root)
    const nodesOf = (source: PickerSource): PickerNode[] =>
      nodes.find((node) => node.path === source)?.children ?? []
    const treeOf = (source: PickerSource): JsonObject => {
      const value = root[source]
      return isObject(value) ? value : {}
    }
    return {
      namespaced: true,
      sources: {
        case: { nodes: nodesOf('case'), tree: treeOf('case') },
        env: { nodes: nodesOf('env'), tree: treeOf('env') },
      },
    }
  }
  return {
    namespaced: false,
    sources: {
      case: { nodes: [], tree: {} },
      env: { nodes: buildPickerTree(root), tree: isObject(root) ? root : {} },
    },
  }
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
 * 变量全景弹窗 JSON 视图文本：当前变量树 2 空格缩进（只读展示）。
 * 带来源的虚拟树输出 { case: …, env: … } 分组；空树 / 非法树输出 {}。
 */
export function pickerJsonText(root: JsonValue | null | undefined): string {
  return JSON.stringify(isObject(root) ? root : {}, null, 2)
}

export interface PickerJsonLine {
  /** 行唯一标识（供 v-for :key） */
  id: string
  /** 节点路径；根包裹行为空串 */
  path: string
  /** 缩进层级：根包裹 0，顶层键 1 */
  depth: number
  /** 对象键（已带 JSON 引号）；数组元素与闭括号行为空串 */
  key: string
  /** 冒号后的内容：括号、折叠占位（{ … } / [ … ]）或叶子 JSON 值 */
  value: string
  /** 行尾逗号 */
  comma: boolean
  /** 容器行（对象 / 数组）：点击切换折叠 */
  isContainer: boolean
  /** 容器闭合括号行 */
  isClose: boolean
  /** 容器当前是否折叠（仅 isContainer 行为 true） */
  collapsed: boolean
  /** 叶子节点：可点击插入的完整变量路径；非叶子行为 null */
  leafPath: string | null
}

/**
 * 变量树 → JSON 视图行（带缩进与折叠状态），供弹窗逐行渲染并支持点击。
 * - 仅叶子行带 leafPath（点击即引用）；容器行 isContainer 可点击折叠 / 展开；
 * - 折叠的容器隐藏子节点与闭合括号行，行尾显示 `{ … }` / `[ … ]` 并保留应有的逗号；
 * - 空树返回空数组。
 */
export function buildJsonViewLines(
  nodes: PickerNode[],
  collapsedPaths: ReadonlySet<string> = new Set(),
): PickerJsonLine[] {
  if (!nodes.length) return []
  const lines: PickerJsonLine[] = [
    { id: 'root-open', path: '', depth: 0, key: '', value: '{', comma: false, isContainer: false, isClose: false, collapsed: false, leafPath: null },
  ]
  const walk = (list: PickerNode[], depth: number, inArray: boolean) => {
    list.forEach((node, index) => {
      const comma = index < list.length - 1
      const key = inArray ? '' : JSON.stringify(node.key)
      if (node.kind === 'leaf') {
        lines.push({
          id: `leaf:${node.path}`,
          path: node.path,
          depth,
          key,
          value: JSON.stringify(node.value ?? ''),
          comma,
          isContainer: false,
          isClose: false,
          collapsed: false,
          leafPath: node.path,
        })
        return
      }
      const isArray = node.kind === 'array'
      const open = isArray ? '[' : '{'
      const close = isArray ? ']' : '}'
      const isCollapsed = collapsedPaths.has(node.path)
      lines.push({
        id: `open:${node.path}`,
        path: node.path,
        depth,
        key,
        value: isCollapsed ? `${open} … ${close}` : open,
        comma: isCollapsed ? comma : false,
        isContainer: true,
        isClose: false,
        collapsed: isCollapsed,
        leafPath: null,
      })
      if (isCollapsed) return
      walk(node.children ?? [], depth + 1, isArray)
      lines.push({
        id: `close:${node.path}`,
        path: node.path,
        depth,
        key: '',
        value: close,
        comma,
        isContainer: false,
        isClose: true,
        collapsed: false,
        leafPath: null,
      })
    })
  }
  walk(nodes, 1, false)
  lines.push({ id: 'root-close', path: '', depth: 0, key: '', value: '}', comma: false, isContainer: false, isClose: true, collapsed: false, leafPath: null })
  return lines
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
