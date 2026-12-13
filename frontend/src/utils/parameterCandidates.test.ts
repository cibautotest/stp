import { describe, it, expect } from 'vitest'
import { rebindParameter, rebindCandidate, optionsFor, unconfirmedNames, isValidVariablePath, type PickableStep } from './parameterCandidates'
import type { NlpOptimizeCandidate } from '@/api/nlp'

const candidate = (over: Partial<NlpOptimizeCandidate> = {}): NlpOptimizeCandidate => ({
  id: 'baseUrl|http://a.com',
  kind: 'ambiguous',
  text: 'http://a.com',
  variable: 'baseUrl',
  options: [
    { variable: 'baseUrl', value: 'http://a.com', source: 'rule' },
    { variable: 'BaseUrl', value: 'http://a.com', source: 'rule' },
  ],
  ...over,
})

type DemoStep = PickableStep & { id: string; method: string; source: string }
const step = (instruction: string, status = 'optimized', issues: string[] = []): DemoStep =>
  ({ id: instruction, method: 'aiAct', instruction, status, issues, source: 'ai' })

describe('rebindParameter', () => {
  it('把所有步骤里的 ${from} 换成 ${to}，只匹配完整变量名（a 不会动 a.b），返回新数组', () => {
    const steps = [step('打开 ${a}/home'), step('输入 ${a.b}'), step('输入 ${a}')]
    const out = rebindParameter(steps, 'a', 'b')
    expect(out.map(s => s.instruction)).toEqual(['打开 ${b}/home', '输入 ${a.b}', '输入 ${b}'])
    expect(steps[0].instruction).toBe('打开 ${a}/home')
  })

  it('转义的 \\${a} 不算参数，不替换', () => {
    expect(rebindParameter([step('输出 \\${a} 和 ${a}')], 'a', 'b')[0].instruction).toBe('输出 \\${a} 和 ${b}')
  })

  it('换绑后清掉"推测结果"提示；步骤没有其它问题时从待确认恢复为已优化', () => {
    const steps = [step('打开 ${baseUrl}', 'needs_confirmation', ['参数 ${baseUrl} 是推测结果，点击可更换'])]
    const out = rebindParameter(steps, 'baseUrl', 'BaseUrl')
    expect(out[0].issues).toEqual([])
    expect(out[0].status).toBe('optimized')
  })

  it('步骤还有别的问题（如低置信度）时保持待确认；需人工检查的状态不动', () => {
    const low = step('打开 ${baseUrl}', 'needs_confirmation', ['参数 ${baseUrl} 是推测结果，点击可更换', '操作类型未知'])
    expect(rebindParameter([low], 'baseUrl', 'BaseUrl')[0]).toMatchObject({ status: 'needs_confirmation', issues: ['操作类型未知'] })
    const review = step('打开 ${baseUrl}', 'manual_review', ['参数 ${baseUrl} 是推测结果，点击可更换'])
    expect(rebindParameter([review], 'baseUrl', 'BaseUrl')[0]).toMatchObject({ status: 'manual_review', issues: [] })
  })

  it('其它参数的推测提示不受影响', () => {
    const steps = [step('打开 ${baseUrl}，输入 ${订单号}', 'needs_confirmation', ['参数 ${baseUrl} 是推测结果，点击可更换', '参数 ${订单号} 是推测结果，点击可更换'])]
    expect(rebindParameter(steps, 'baseUrl', 'BaseUrl')[0].issues).toEqual(['参数 ${订单号} 是推测结果，点击可更换'])
  })
})

describe('rebindCandidate', () => {
  it('换成候选里的其它变量：候选的当前变量更新，被选的排到第一，并标记已确认', () => {
    const out = rebindCandidate([candidate()], 'baseUrl', 'BaseUrl')
    expect(out[0].variable).toBe('BaseUrl')
    expect(out[0].confirmed).toBe(true)
    expect(out[0].options.map(o => o.variable)).toEqual(['BaseUrl', 'baseUrl'])
  })

  it('换成自定义变量：不在候选里则加到第一位（来源 custom），原选择保留在后面可切回', () => {
    const out = rebindCandidate([candidate()], 'baseUrl', 'site.home')
    expect(out[0].variable).toBe('site.home')
    expect(out[0].options.map(o => o.variable)).toEqual(['site.home', 'baseUrl', 'BaseUrl'])
    expect(out[0].options[0]).toMatchObject({ source: 'custom', value: null })
  })

  it('重新选了当前变量 = 确认推测结果：只标记已确认，顺序不变', () => {
    const out = rebindCandidate([candidate()], 'baseUrl', 'baseUrl')
    expect(out[0].confirmed).toBe(true)
    expect(out[0].options.map(o => o.variable)).toEqual(['baseUrl', 'BaseUrl'])
  })

  it('重复切换：第二次从新的当前变量出发，已选过的仍排在前面且不重复', () => {
    const once = rebindCandidate([candidate()], 'baseUrl', 'BaseUrl')
    const twice = rebindCandidate(once, 'BaseUrl', 'baseUrl')
    expect(twice[0].options.map(o => o.variable)).toEqual(['baseUrl', 'BaseUrl'])
    expect(twice[0].variable).toBe('baseUrl')
  })

  it('没有匹配的候选时原样返回', () => {
    expect(rebindCandidate([candidate()], 'nope', 'x')).toEqual([candidate()])
    expect(rebindCandidate([], 'baseUrl', 'x')).toEqual([])
  })
})

describe('optionsFor / unconfirmedNames', () => {
  it('optionsFor 只给候选里当前的变量返回排好序的选项；已确认的仍可再改', () => {
    const list = [candidate({ confirmed: true })]
    expect(optionsFor(list, 'BaseUrl')).toBeNull()
    expect(optionsFor(list, 'baseUrl')?.map(o => o.variable)).toEqual(['baseUrl', 'BaseUrl'])
  })

  it('unconfirmedNames：尚未确认的推测变量（已确认的不算）', () => {
    expect(unconfirmedNames([candidate(), candidate({ id: 'x|1', variable: 'x', confirmed: true })])).toEqual(['baseUrl'])
    expect(unconfirmedNames([])).toEqual([])
  })
})

describe('isValidVariablePath', () => {
  it('接受 汉字 / 字母 / 数字 / 下划线，以及 . 与 [n] 组成的路径', () => {
    expect(isValidVariablePath('订单号')).toBe(true)
    expect(isValidVariablePath('customer.name')).toBe(true)
    expect(isValidVariablePath('贷款[0].主贷人.姓名_1')).toBe(true)
  })

  it('拒绝空值、空白、占位符符号、空段与非法下标', () => {
    expect(isValidVariablePath('')).toBe(false)
    expect(isValidVariablePath(' ')).toBe(false)
    expect(isValidVariablePath('a b')).toBe(false)
    expect(isValidVariablePath('${a}')).toBe(false)
    expect(isValidVariablePath('a..b')).toBe(false)
    expect(isValidVariablePath('.a')).toBe(false)
    expect(isValidVariablePath('a[')).toBe(false)
  })
})
