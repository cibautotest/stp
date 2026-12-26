import { describe, it, expect } from 'vitest'
import { buildJsonViewLines, buildPickerTree, pickerJsonText, pickerLeaves, searchPickerLeaves, splitPickerSources } from './variablePicker'
import { namespacedTree } from './placeholder'
import type { JsonObject } from './variableTree'

const tree = (): JsonObject => ({
  baseUrl: 'http://uat',
  贷款: [
    { 贷款编号: '1212', 主贷人: { 姓名: '444' } },
    { 贷款编号: '3333', 主贷人: { 姓名: '555' } },
  ],
  备注: null,
})

describe('变量全景树', () => {
  it('嵌套对象 / 数组 → 树节点，叶子值统一文本', () => {
    const nodes = buildPickerTree(tree())
    expect(nodes.map((n) => n.key)).toEqual(['baseUrl', '贷款', '备注'])
    expect(nodes[0]).toEqual({ key: 'baseUrl', path: 'baseUrl', kind: 'leaf', value: 'http://uat' })

    const loan = nodes[1]
    expect(loan.kind).toBe('array')
    expect(loan.children?.map((c) => c.key)).toEqual(['[0]', '[1]'])
    expect(loan.children?.[0].path).toBe('贷款[0]')
    expect(loan.children?.[1].children?.[0].path).toBe('贷款[1].贷款编号')

    // null 叶子按文本 "null" 展示
    expect(nodes[2]).toEqual({ key: '备注', path: '备注', kind: 'leaf', value: 'null' })
  })

  it('顶层不是对象 → 空树', () => {
    expect(buildPickerTree(null)).toEqual([])
    expect(buildPickerTree([] as never)).toEqual([])
  })

  it('叶子扁平化：顺序与树一致，只含叶子', () => {
    const leaves = pickerLeaves(buildPickerTree(tree()))
    expect(leaves.map((l) => l.path)).toEqual([
      'baseUrl',
      '贷款[0].贷款编号',
      '贷款[0].主贷人.姓名',
      '贷款[1].贷款编号',
      '贷款[1].主贷人.姓名',
      '备注',
    ])
  })
})

describe('搜索', () => {
  const nodes = buildPickerTree(tree())

  it('空关键字返回空（浏览态用树）', () => {
    expect(searchPickerLeaves(nodes, '   ')).toEqual([])
  })

  it('按路径模糊匹配（大小写不敏感）', () => {
    expect(searchPickerLeaves(nodes, 'baseurl').map((l) => l.path)).toEqual(['baseUrl'])
    expect(searchPickerLeaves(nodes, '主贷人').map((l) => l.path)).toEqual([
      '贷款[0].主贷人.姓名',
      '贷款[1].主贷人.姓名',
    ])
  })

  it('路径与值同时匹配，路径命中的排在前面', () => {
    // 仅命中值
    expect(searchPickerLeaves(nodes, '1212').map((l) => l.path)).toEqual(['贷款[0].贷款编号'])
    // 同时命中路径与值：路径命中优先
    const mixed = searchPickerLeaves(nodes, '444')
    expect(mixed.map((l) => l.path)).toEqual(['贷款[0].主贷人.姓名'])
  })

  it('结果上限', () => {
    expect(searchPickerLeaves(nodes, '贷款', 2)).toHaveLength(2)
  })
})

describe('JSON 视图文本', () => {
  it('普通变量树：2 空格缩进，保留嵌套结构与 null', () => {
    const text = pickerJsonText(tree())
    expect(text).toContain('\n  "baseUrl": "http://uat"')
    expect(JSON.parse(text)).toEqual(tree())
  })

  it('带来源的虚拟树：按 case / env 分组输出（不泄露内部标记）', () => {
    const text = pickerJsonText(namespacedTree({ 订单: { 编号: '1001' } }, { baseUrl: 'http://uat' }))
    expect(JSON.parse(text)).toEqual({
      case: { 订单: { 编号: '1001' } },
      env: { baseUrl: 'http://uat' },
    })
    expect(Object.keys(JSON.parse(text))).toEqual(['case', 'env'])
  })

  it('空树 / 非对象输出 {}', () => {
    expect(pickerJsonText(null)).toBe('{}')
    expect(pickerJsonText(undefined)).toBe('{}')
    expect(pickerJsonText([] as never)).toBe('{}')
  })
})

describe('JSON 视图行（折叠 / 叶子可引用）', () => {
  const nodes = () => buildPickerTree(tree())

  it('输出根包裹 + 缩进层级 + JSON 语法结构', () => {
    const lines = buildJsonViewLines(nodes())
    expect(lines[0]).toMatchObject({ id: 'root-open', depth: 0, value: '{' })
    expect(lines[lines.length - 1]).toMatchObject({ id: 'root-close', depth: 0, value: '}' })

    const baseUrl = lines.find((l) => l.leafPath === 'baseUrl')!
    expect(baseUrl).toMatchObject({ key: '"baseUrl"', value: '"http://uat"', depth: 1, comma: true, isContainer: false })

    const loanOpen = lines.find((l) => l.id === 'open:贷款')!
    expect(loanOpen).toMatchObject({ key: '"贷款"', value: '[', isContainer: true, collapsed: false, depth: 1 })
    const loanClose = lines.find((l) => l.id === 'close:贷款')!
    expect(loanClose).toMatchObject({ value: ']', isClose: true, comma: true, depth: 1 })
    // 数组元素只显示值，不带键
    const item = lines.find((l) => l.id === 'open:贷款[0]')!
    expect(item).toMatchObject({ key: '', value: '{', depth: 2 })

    // 嵌套叶子可引用，null 按文本 JSON 化
    expect(lines.find((l) => l.leafPath === '贷款[0].主贷人.姓名')).toMatchObject({ depth: 4, value: '"444"' })
    expect(lines.find((l) => l.leafPath === '备注')!.value).toBe('"null"')
  })

  it('折叠容器：隐藏子节点与闭合行，保留折叠占位与逗号', () => {
    const lines = buildJsonViewLines(nodes(), new Set(['贷款']))
    const loan = lines.find((l) => l.path === '贷款')!
    expect(loan).toMatchObject({ value: '[ … ]', collapsed: true, comma: true })
    expect(lines.some((l) => l.path.startsWith('贷款['))).toBe(false)
    expect(lines.some((l) => l.id === 'close:贷款')).toBe(false)
    // 其余兄弟节点照常渲染
    expect(lines.some((l) => l.leafPath === '备注')).toBe(true)
  })

  it('带来源的树：叶子路径带 case. / env. 前缀，分组可整体折叠', () => {
    const namespaced = buildPickerTree(namespacedTree({ 订单: { 编号: '1001' } }, { baseUrl: 'http://uat' }))
    const all = buildJsonViewLines(namespaced)
    expect(all.filter((l) => l.leafPath).map((l) => l.leafPath)).toEqual(['case.订单.编号', 'env.baseUrl'])
    expect(all.find((l) => l.id === 'open:case')).toMatchObject({ key: '"case"', depth: 1 })

    const folded = buildJsonViewLines(namespaced, new Set(['case']))
    expect(folded.find((l) => l.path === 'case')).toMatchObject({ value: '{ … }', comma: true })
    expect(folded.filter((l) => l.leafPath).map((l) => l.leafPath)).toEqual(['env.baseUrl'])
  })

  it('空节点返回空行列表', () => {
    expect(buildJsonViewLines([])).toEqual([])
  })
})

describe('按来源拆分（分页签展示）', () => {
  it('带来源的虚拟树：拆成 case / env 两组，节点路径保留前缀，JSON 根不再包 case / env', () => {
    const split = splitPickerSources(namespacedTree(
      { 订单: { 编号: '1001' } },
      { baseUrl: 'http://uat', 贷款: [{ 编号: '1212' }] },
    ))
    expect(split.namespaced).toBe(true)
    expect(split.sources.case.nodes.map((n) => n.path)).toEqual(['case.订单'])
    expect(split.sources.env.nodes.map((n) => n.path)).toEqual(['env.baseUrl', 'env.贷款'])
    // 根节点直接是各来源的变量树：JSON 文本里没有 case / env 外层
    expect(JSON.parse(pickerJsonText(split.sources.case.tree))).toEqual({ 订单: { 编号: '1001' } })
    expect(JSON.parse(pickerJsonText(split.sources.env.tree))).toEqual({ baseUrl: 'http://uat', 贷款: [{ 编号: '1212' }] })
    // 拆分后叶子仍可定位到完整引用路径
    expect(pickerLeaves(split.sources.case.nodes).map((l) => l.path)).toEqual(['case.订单.编号'])
    expect(pickerLeaves(split.sources.env.nodes).map((l) => l.path)).toEqual([
      'env.baseUrl',
      'env.贷款[0].编号',
    ])
  })

  it('普通变量树：全部归入 env，路径不带前缀，JSON 根就是原对象', () => {
    const split = splitPickerSources(tree())
    expect(split.namespaced).toBe(false)
    expect(split.sources.case).toEqual({ nodes: [], tree: {} })
    expect(split.sources.env.nodes.map((n) => n.path)).toEqual(['baseUrl', '贷款', '备注'])
    expect(JSON.parse(pickerJsonText(split.sources.env.tree))).toEqual(tree())
  })

  it('空树 / 非对象：两组均为空', () => {
    const split = splitPickerSources(null)
    expect(split.namespaced).toBe(false)
    expect(split.sources.env).toEqual({ nodes: [], tree: {} })
    expect(split.sources.case).toEqual({ nodes: [], tree: {} })
  })
})
