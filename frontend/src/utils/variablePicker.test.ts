import { describe, it, expect } from 'vitest'
import { buildPickerTree, pickerLeaves, searchPickerLeaves } from './variablePicker'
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
