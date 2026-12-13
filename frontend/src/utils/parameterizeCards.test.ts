import { describe, expect, it } from 'vitest'
import { exactSelections, mergeSelections, selectedHitCount, toParamCards, type ParamItemLike } from './parameterizeCards'

const item = (text: string, variable: string, kind: string, lines: number[] = [1]): ParamItemLike => ({
  text,
  variable,
  kind,
  occurrences: lines.map((line, index) => ({ index, line, before: `第 ${line} 行原文`, after: '' })),
})

describe('parameterizeCards（智能参数化中栏的候选卡）', () => {
  it('精确匹配排在前面，AI 解析排后面', () => {
    const cards = toParamCards([item('张三', '客户.姓名', 'semantic'), item('admin01', '客户.账号', 'exact')])
    expect(cards.map(card => card.kind)).toEqual(['exact', 'ai'])
    expect(cards[0].literal).toBe('admin01')
  })

  it('同值多变量（disambiguate）归一化为 AI 解析，候选里保留全部变量', () => {
    const cards = toParamCards([{
      text: 'http://a.com',
      variable: 'baseUrl',
      kind: 'disambiguate',
      candidates: ['baseUrl', '环境.地址'],
      alternatives: ['baseUrl'],
      occurrences: [{ index: 0, line: 1, before: '打开 http://a.com', after: '' }],
    }])
    expect(cards).toHaveLength(1)
    expect(cards[0].kind).toBe('ai')
    expect(cards[0].options.map(option => option.variable)).toEqual(['baseUrl', '环境.地址'])
  })

  it('丢弃没有取值 / 变量 / 出现处的项', () => {
    const cards = toParamCards([
      { text: '', variable: 'a', kind: 'exact', occurrences: [{ line: 1 }] },
      { text: 'x', variable: '', kind: 'exact', occurrences: [{ line: 1 }] },
      { text: 'y', variable: 'b', kind: 'exact', occurrences: [] },
      item('z', 'c', 'exact'),
    ])
    expect(cards.map(card => card.literal)).toEqual(['z'])
  })

  it('同一取值只保留一条卡片（按值聚合）', () => {
    const cards = toParamCards([item('admin01', '客户.账号', 'exact', [1, 2]), item('admin01', '客户.账号', 'exact')])
    expect(cards).toHaveLength(1)
    expect(cards[0].occurrences).toBe(2)
    expect(cards[0].lines).toEqual([1, 2])
  })

  it('默认只勾精确匹配，AI 解析不勾', () => {
    const cards = toParamCards([item('admin01', '客户.账号', 'exact'), item('张三', '客户.姓名', 'semantic')])
    expect(exactSelections(cards)).toEqual([{ literal: 'admin01', variable: '客户.账号', source: 'exact' }])
  })

  it('AI 解析结果合并时保留仍存在的勾选，丢掉消失的，不自动勾选新项', () => {
    const previous = exactSelections(toParamCards([item('admin01', '客户.账号', 'exact'), item('旧值', '旧.变量', 'exact')]))
    const merged = toParamCards([item('admin01', '客户.账号', 'exact'), item('张三', '客户.姓名', 'semantic')])
    expect(mergeSelections(merged, previous)).toEqual([{ literal: 'admin01', variable: '客户.账号', source: 'exact' }])
  })

  it('换绑后的变量保持用户的选择（不因合并被覆盖）', () => {
    const cards = toParamCards([item('admin01', '客户.账号', 'exact')])
    const rebound = [{ literal: 'admin01', variable: '客户.备用账号', source: 'exact' as const }]
    expect(mergeSelections(cards, rebound)).toEqual(rebound)
  })

  it('统计已勾选替换命中的处数', () => {
    const cards = toParamCards([
      item('admin01', '客户.账号', 'exact', [1, 2]),
      item('张三', '客户.姓名', 'semantic', [3]),
    ])
    expect(selectedHitCount(cards, exactSelections(cards))).toBe(2)
    expect(cards.reduce((sum, card) => sum + card.occurrences, 0)).toBe(3)
  })

  it('空输入返回空数组', () => {
    expect(toParamCards(null)).toEqual([])
    expect(toParamCards([])).toEqual([])
  })
})
