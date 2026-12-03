import { describe, it, expect } from 'vitest'
import { groupProposals, buildSelections, diffLine, buildProcessSteps, elapsedSeconds } from './parameterize'
import type { ParameterizeProposal, ParameterizeItem, ParameterizeVerdict } from '@/api/parameterization'

const item = (over: Partial<ParameterizeItem>): ParameterizeItem => ({
  id: 'x', variable: 'x', kind: 'exact', text: 'x', value: null, description: null,
  occurrences: [{ index: 0, line: 1, before: 'a', after: 'b' }], ...over,
})

describe('parameterize utils', () => {
  it('groupProposals：semantic 排最后；默认勾选 = kind ≠ semantic；候选与描述透传', () => {
    const proposal: ParameterizeProposal = {
      environmentName: 'UAT',
      items: [
        item({ id: 'b', variable: 'baseUrl', kind: 'semantic', text: '测试环境地址', value: 'http://a', description: '环境地址' }),
        item({ id: 'a', variable: 'custName', kind: 'exact', text: '张三', value: '张三', occurrences: [
          { index: 0, line: 1, before: '输入 张三', after: '输入 ${custName}' },
          { index: 1, line: 2, before: '再输入 张三', after: '再输入 ${custName}' },
        ] }),
        item({ id: 'c', variable: 'aUser', kind: 'disambiguate', text: 'zs', candidates: ['aUser', 'bUser'] }),
      ],
    }
    const g = groupProposals(proposal)
    expect(g.groups.map(x => x.item.id)).toEqual(['a', 'c', 'b'])
    expect(g.groups[0].checked).toEqual([true, true])
    expect(g.groups[1].checked).toEqual([true])
    expect(g.groups[2].checked).toEqual([false])
    expect(g.groups[2].item.description).toBe('环境地址')
    expect(g.groups[1].item.candidates).toEqual(['aUser', 'bUser'])
    expect(g.selectedCount).toBe(3)
  })

  it('groupProposals：空 / undefined 容错', () => {
    expect(groupProposals(null)).toEqual({ groups: [], selectedCount: 0 })
    expect(groupProposals({ items: [] }).groups).toEqual([])
  })

  it('buildSelections：只输出勾选处，保留 index', () => {
    const g = groupProposals({ items: [item({ variable: 'custName', text: '张三', occurrences: [
      { index: 0, line: 1, before: '', after: '' }, { index: 1, line: 1, before: '', after: '' },
    ] })] })
    g.groups[0].checked = [false, true]
    expect(buildSelections(g.groups)).toEqual([{ variable: 'custName', text: '张三', kind: 'exact', occurrences: [1] }])
    g.groups[0].checked = [false, false]
    expect(buildSelections(g.groups)).toEqual([])
  })

  it('diffLine：按公共前后缀切出变更段', () => {
    expect(diffLine('输入 张三 并保存', '输入 ${custName} 并保存')).toEqual({ prefix: '输入 ', removed: '张三', added: '${custName}', suffix: ' 并保存' })
    expect(diffLine('a', 'a')).toEqual({ prefix: 'a', removed: '', added: '', suffix: '' })
    expect(diffLine('', '${x}')).toEqual({ prefix: '', removed: '', added: '${x}', suffix: '' })
  })

  it('buildProcessSteps：刚连上 → 精确匹配运行中', () => {
    const steps = buildProcessSteps({ started: true, exactReceived: false, exactCount: 0, variablesReceived: false, aiStartedAt: null, aiDone: false, aiError: null, verdicts: [], stopped: false, complete: false }, 0)
    expect(steps.map(s => `${s.key}:${s.status}`)).toEqual(['exact:running', 'variables:pending', 'ai:pending', 'verify:pending'])
  })

  it('buildProcessSteps：精确匹配已到、AI 思考中 → 显示已等待秒数', () => {
    const s = buildProcessSteps({ started: true, exactReceived: true, exactCount: 2, variablesReceived: true, aiStartedAt: 1000, aiDone: false, aiError: null, verdicts: [], stopped: false, complete: false }, 13500)
    expect(s.map(x => `${x.key}:${x.status}`)).toEqual(['exact:done', 'variables:done', 'ai:running', 'verify:pending'])
    expect(s[0].detail).toBe('2 条候选')
    expect(s[2].detail).toBe('已等待 12 秒')
  })

  it('buildProcessSteps：AI 返回并校验 → 采纳/丢弃计数；失败 → error；用户停止 → skipped；无变量 → skipped', () => {
    const verdicts: ParameterizeVerdict[] = [{ type: 'mapping', variable: 'a', text: 'x', accepted: true, reason: null }, { type: 'mapping', variable: 'b', text: 'y', accepted: false, reason: '片段不在原文中' }]
    const done = buildProcessSteps({ started: true, exactReceived: true, exactCount: 1, variablesReceived: true, aiStartedAt: 0, aiDone: true, aiError: null, verdicts, stopped: false, complete: true }, 5000)
    expect(done.map(x => `${x.key}:${x.status}`)).toEqual(['exact:done', 'variables:done', 'ai:done', 'verify:done'])
    expect(done[3].detail).toBe('采纳 1 条 / 丢弃 1 条')
    const failed = buildProcessSteps({ started: true, exactReceived: true, exactCount: 1, variablesReceived: true, aiStartedAt: 0, aiDone: true, aiError: 'HTTP 400', verdicts: [], stopped: false, complete: true }, 5000)
    expect(failed.map(x => `${x.key}:${x.status}`)).toEqual(['exact:done', 'variables:done', 'ai:error', 'verify:skipped'])
    const stopped = buildProcessSteps({ started: true, exactReceived: true, exactCount: 1, variablesReceived: true, aiStartedAt: 0, aiDone: false, aiError: null, verdicts: [], stopped: true, complete: false }, 5000)
    expect(stopped.map(x => `${x.key}:${x.status}`)).toEqual(['exact:done', 'variables:done', 'ai:skipped', 'verify:skipped'])
    const noVars = buildProcessSteps({ started: true, exactReceived: true, exactCount: 0, variablesReceived: false, aiStartedAt: null, aiDone: false, aiError: null, verdicts: [], stopped: false, complete: true }, 5000)
    expect(noVars.map(x => `${x.key}:${x.status}`)).toEqual(['exact:done', 'variables:skipped', 'ai:skipped', 'verify:skipped'])
  })

  it('elapsedSeconds：整数秒、未开始为 0', () => {
    expect(elapsedSeconds(1000, 12500)).toBe(11)
    expect(elapsedSeconds(null, 12500)).toBe(0)
  })
})
