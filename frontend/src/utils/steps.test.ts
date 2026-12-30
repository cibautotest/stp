import { describe, it, expect } from 'vitest'
import {
  descOf, stepsToNlp, nlpToSteps, parseSteps, serializeSteps,
  defaultCacheable, isExtractType, scanStepVars, newStep, STEP_TYPES,
} from './steps'

describe('steps 类型注册表与派生 NLP', () => {
  it('descOf 按类型渲染', () => {
    expect(descOf({ id: '1', type: 'gotoUrl', params: { url: '${env.bankUrl}' } })).toBe('打开 ${env.bankUrl}')
    expect(descOf({ id: '2', type: 'tap', params: { locate: '提交按钮' } })).toBe('点击提交按钮')
    expect(descOf({ id: '3', type: 'select', params: { locate: '账户下拉', option: '6222' } })).toBe('在账户下拉下拉中选择「6222」')
    expect(descOf({ id: '4', type: 'query', params: { demand: '提取流水号', output: 'runtime.txnId' } })).toBe('提取：提取流水号 → ${runtime.txnId}')
    expect(descOf({ id: '5', type: 'act', params: { text: '选择付款账户' } })).toBe('选择付款账户')
  })

  it('stepsToNlp 每步一行过滤空行', () => {
    const steps = [
      { id: '1', type: 'gotoUrl', params: { url: 'https://x.test' } },
      { id: '2', type: 'act', params: { text: '选择账户' } },
    ]
    expect(stepsToNlp(steps as any)).toBe('打开 https://x.test\n选择账户')
  })

  it('nlpToSteps 每非空行一个 act 步', () => {
    const steps = nlpToSteps('打开首页\n\n选择账户\n')
    expect(steps).toHaveLength(2)
    expect(steps.every((s) => s.type === 'act')).toBe(true)
    expect(steps[0].params.text).toBe('打开首页')
  })

  it('parseSteps/serializeSteps 往返；非法 JSON 返回空', () => {
    const steps = [newStep('tap')]
    expect(parseSteps(serializeSteps(steps))).toHaveLength(1)
    expect(parseSteps('not-json')).toEqual([])
    expect(parseSteps(null)).toEqual([])
  })
})

describe('缓存默认与提取类', () => {
  it('提取类与 datePicker 默认不缓存，其余缓存', () => {
    expect(defaultCacheable('query')).toBe(false)
    expect(defaultCacheable('ask')).toBe(false)
    expect(defaultCacheable('locate')).toBe(false)
    expect(defaultCacheable('datePicker')).toBe(false)
    expect(defaultCacheable('act')).toBe(true)
    expect(defaultCacheable('select')).toBe(true)
    expect(isExtractType('query')).toBe(true)
    expect(isExtractType('tap')).toBe(false)
  })

  it('newStep 按类型设默认参数与缓存', () => {
    expect(newStep('query').cacheable).toBe(false)
    expect(newStep('datePicker').cacheable).toBe(false)
    expect(newStep('input').params.mode).toBe('replace')
    expect(newStep('check').params.state).toBe('check')
    expect(newStep('act').cacheable).toBe(true)
  })
})

describe('变量扫描', () => {
  it('递归 params 收集 ${路径}，去重保持顺序', () => {
    const steps = [
      { id: '1', type: 'gotoUrl', params: { url: '${env.bankUrl}' } },
      { id: '2', type: 'input', params: { locate: '账号框', value: '${case.payee}', extra: { note: '${env.memo}' } } },
    ]
    expect(scanStepVars(steps as any)).toEqual(['env.bankUrl', 'case.payee', 'env.memo'])
  })
})

describe('类型注册表完整性', () => {
  it('结构化意图 select/datePicker/check 的 op 为 aiAct', () => {
    expect(STEP_TYPES.select.op).toBe('aiAct')
    expect(STEP_TYPES.datePicker.op).toBe('aiAct')
    expect(STEP_TYPES.check.op).toBe('aiAct')
    expect(STEP_TYPES.query.op).toBe('aiQuery')
    expect(STEP_TYPES.ask.op).toBe('aiAsk')
    expect(STEP_TYPES.locate.op).toBe('aiLocate')
  })
})

describe('group/ref 类型（Phase 2）', () => {
  it('group/ref 注册于 compose/asset 分组，op 为展开', () => {
    expect(STEP_TYPES.group.group).toBe('compose')
    expect(STEP_TYPES.ref.group).toBe('asset')
    expect(STEP_TYPES.group.op).toBe('(展开)')
    expect(STEP_TYPES.ref.op).toBe('(展开)')
  })

  it('group descOf 显示名称与子步数；ref descOf 显示资产名', () => {
    expect(descOf({ id: 'g', type: 'group', name: '提交并等待', params: {}, steps: [{ id: 'c', type: 'act', params: {} }] } as any))
      .toBe('步骤组「提交并等待」（1 步）')
    expect(descOf({ id: 'r', type: 'ref', params: { assetId: 'a1', assetName: '填写转账表单' } } as any))
      .toBe('引用步骤组「填写转账表单」')
  })

  it('newStep(group) 初始化空子步数组', () => {
    const g = newStep('group')
    expect(Array.isArray(g.steps)).toBe(true)
    expect(g.steps).toHaveLength(0)
  })
})