import { describe, expect, it } from 'vitest'
import {
  applyReplacements, countLiteralOccurrences, popReplacement, removeReplacement, upsertReplacement,
  type ReplaceCfg,
} from './optimizeReplacement'

const cfg = (literal: string, variable: string, source: ReplaceCfg['source'] = 'exact'): ReplaceCfg => ({ literal, variable, source })

describe('optimizeReplacement（三栏工作台右栏的替换重算）', () => {
  it('没有生效项时原样返回基线文本', () => {
    expect(applyReplacements('在账号框输入 admin01', [])).toBe('在账号框输入 admin01')
  })

  it('单项生效：把取值换成 ${变量}，其它文本不动', () => {
    expect(applyReplacements('在账号框输入 admin01，再点击查询', [cfg('admin01', '客户.账号')]))
      .toBe('在账号框输入 ${客户.账号}，再点击查询')
  })

  it('多行基线里所有出现处一起替换（按值聚合的语义）', () => {
    const base = '在账号框输入 admin01\n再次确认 admin01'
    expect(applyReplacements(base, [cfg('admin01', '客户.账号')]))
      .toBe('在账号框输入 ${客户.账号}\n再次确认 ${客户.账号}')
  })

  it('值长度降序应用：短值是长值子串时不会先把长值拆坏', () => {
    const base = '手机号 6222021234'
    const out = applyReplacements(base, [cfg('6222', '短编号'), cfg('6222021234', '客户.手机号')])
    expect(out).toBe('手机号 ${客户.手机号}')
  })

  it('已经是占位符的位置不重复替换', () => {
    expect(applyReplacements('打开 ${baseUrl} 页面', [cfg('baseUrl', 'baseUrl')]))
      .toBe('打开 ${baseUrl} 页面')
  })

  it('字母数字边界：短片段不会命中更长的编号', () => {
    expect(applyReplacements('编号 admin012', [cfg('admin01', '客户.账号')])).toBe('编号 admin012')
  })

  it('撤销 = 从生效列表里移除该项后重算', () => {
    const enabled = [cfg('admin01', '客户.账号'), cfg('13800138000', '客户.手机号')]
    const base = '输入 admin01 和 13800138000'
    expect(applyReplacements(base, removeReplacement(enabled, 'admin01'))).toBe('输入 admin01 和 ${客户.手机号}')
  })

  it('撤销上一步移除最后生效的一项，全部撤销后回到基线', () => {
    const enabled = [cfg('admin01', '客户.账号'), cfg('13800138000', '客户.手机号')]
    const once = popReplacement(enabled)
    expect(once).toHaveLength(1)
    expect(applyReplacements('输入 admin01 和 13800138000', once)).toBe('输入 ${客户.账号} 和 13800138000')
    expect(popReplacement(once)).toEqual([])
  })

  it('同一取值换绑变量时只有一条生效项（不会同时替换两次）', () => {
    const first = upsertReplacement([], cfg('admin01', '客户.账号'))
    const second = upsertReplacement(first, cfg('admin01', '客户.备用账号'))
    expect(second).toHaveLength(1)
    expect(applyReplacements('输入 admin01', second)).toBe('输入 ${客户.备用账号}')
  })

  it('统计取值出现处：排除占位符区域与字母数字边界', () => {
    const text = '输入 admin01，再确认 admin01；打开 ${admin01} 页面'
    expect(countLiteralOccurrences(text, 'admin01')).toBe(2)
  })
})
