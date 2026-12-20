import { describe, expect, it } from 'vitest'
import {
  buildExecutionConfigItems,
  dispatchModeLabel,
  loginAccountLabel,
  parseReportExecutionConfig,
  reportTypeLabel,
} from './reportOverview'

describe('reportOverview', () => {
  it('解析执行配置快照：空白/非法返回 null，显式 null 执行方式保留为默认', () => {
    expect(parseReportExecutionConfig(null)).toBeNull()
    expect(parseReportExecutionConfig('  ')).toBeNull()
    expect(parseReportExecutionConfig('not-json')).toBeNull()
    expect(parseReportExecutionConfig('[]')).toBeNull()
    expect(dispatchModeLabel(parseReportExecutionConfig('{"dispatchMode":null,"executionMode":"NLP"}')?.dispatchMode))
      .toBe('默认（按用户/项目设置）')
    expect(reportTypeLabel('SINGLE')).toBe('用例报告')
    expect(reportTypeLabel('BATCH')).toBe('批量合并报告')
  })

  it('登录账户/执行配置条目：值与标签按配置翻译', () => {
    const loginMethods = [{ id: 'lm-1', name: '后台账号', type: 'local', username: 'admin' }]
    expect(loginAccountLabel('', loginMethods)).toBe('不登录')
    expect(loginAccountLabel('lm-1', loginMethods)).toBe('本地 · admin')
    expect(loginAccountLabel('lm-missing', loginMethods)).toBe('账户 lm-missing')

    const raw = JSON.stringify({
      dispatchMode: 'LOCAL',
      loginMethodId: 'lm-1',
      executionMode: 'YAML',
      headless: true,
      deepLocate: false,
      replanningCycleLimit: 5,
      params: { a: '1' },
      executionConcurrency: 'PARALLEL',
    })
    const items = buildExecutionConfigItems(raw, loginMethods, { includeConcurrency: true })
    const byLabel = Object.fromEntries(items.map(item => [item.label, item]))
    expect(byLabel['执行方式'].value).toBe('本地执行机')
    expect(byLabel['执行模式'].value).toBe('YAML 脚本')
    expect(byLabel['登录账户'].value).toBe('本地 · admin')
    expect(byLabel['浏览器'].value).toBe('无头')
    expect(byLabel['深度定位'].value).toBe('关闭')
    expect(byLabel['重规划次数'].value).toBe('5 次')
    expect(byLabel['执行顺序'].value).toBe('并行')
    expect(byLabel['参数覆盖'].entries).toEqual(['a=1'])
  })

  it('无配置快照返回空列表；默认参数显示默认/无', () => {
    expect(buildExecutionConfigItems(null, [])).toEqual([])
    const items = buildExecutionConfigItems('{"executionMode":"NLP","headless":false}', [])
    const byLabel = Object.fromEntries(items.map(item => [item.label, item]))
    expect(byLabel['执行模式'].value).toBe('自然语言（NLP）')
    expect(byLabel['浏览器'].value).toBe('有头')
    expect(byLabel['重规划次数'].value).toBe('默认')
    expect(byLabel['参数覆盖'].value).toBe('无')
    expect(byLabel['执行顺序']).toBeUndefined()
  })
})
