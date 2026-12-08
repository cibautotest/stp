import { describe, it, expect } from 'vitest'
import { agentTuningPayload, modeOptionState, resolveRunOptions } from './executionOptions'

/**
 * 执行确认框里「有头 / 无头」「执行方式」的默认值与可用性规则（execution-entry-unify）：
 * 默认值取用例自身执行模式（空 → NLP）与全局浏览器模式；不可用的方式禁用并回退到可用方式。
 */
describe('executionOptions 执行方式默认值', () => {
  it('用例模式为空或非法时回退 NLP', () => {
    expect(resolveRunOptions(null, 'headless', { yaml: true, code: true }).executionMode).toBe('NLP')
    expect(resolveRunOptions('UNKNOWN', 'headless', { yaml: true, code: true }).executionMode).toBe('NLP')
  })

  it('用例模式可用时原样作为默认值', () => {
    expect(resolveRunOptions('YAML', 'headless', { yaml: true, code: false })).toEqual({ executionMode: 'YAML', headless: true })
    expect(resolveRunOptions('CODE', 'headful', { yaml: true, code: true })).toEqual({ executionMode: 'CODE', headless: false })
  })

  it('代码脚本不可用时 CODE 回退 NLP；YAML 未生成时 YAML 回退 NLP', () => {
    expect(resolveRunOptions('CODE', 'headless', { yaml: true, code: false }).executionMode).toBe('NLP')
    expect(resolveRunOptions('YAML', 'headless', { yaml: false, code: true }).executionMode).toBe('NLP')
  })

  it('默认 headless 取全局浏览器模式：非 headful 一律无头', () => {
    expect(resolveRunOptions('NLP', 'headful', { yaml: true, code: false }).headless).toBe(false)
    expect(resolveRunOptions('NLP', 'headless', { yaml: true, code: false }).headless).toBe(true)
    expect(resolveRunOptions('NLP', undefined, { yaml: true, code: false }).headless).toBe(true)
  })

  it('modeOptionState：三种方式按可用性标记，禁用项带原因', () => {
    const options = modeOptionState({ yaml: false, code: false })
    expect(options.map(o => o.mode)).toEqual(['NLP', 'YAML', 'CODE'])
    expect(options.find(o => o.mode === 'NLP')).toMatchObject({ available: true, reason: '' })
    expect(options.find(o => o.mode === 'YAML')).toMatchObject({ available: false })
    expect(options.find(o => o.mode === 'YAML')!.reason).toContain('YAML')
    expect(options.find(o => o.mode === 'CODE')!.reason).toContain('录制')
    expect(modeOptionState({ yaml: true, code: true }).every(o => o.available)).toBe(true)
  })
})

/**
 * 确认框里的 Midscene 调优项：关闭 / 留空时不传给后端（后端与执行机按默认处理）。
 */
describe('executionOptions Midscene 调优项', () => {
  it('深度定位关闭、次数留空 → 两项都不传', () => {
    expect(agentTuningPayload({ deepLocate: false, replanningCycleLimit: null })).toEqual({})
  })

  it('开启深度定位、填了次数 → 原样下发', () => {
    expect(agentTuningPayload({ deepLocate: true, replanningCycleLimit: 3 })).toEqual({ deepLocate: true, replanningCycleLimit: 3 })
  })

  it('次数不是 1–50 的整数 → 不下发次数', () => {
    expect(agentTuningPayload({ deepLocate: true, replanningCycleLimit: 0 })).toEqual({ deepLocate: true })
    expect(agentTuningPayload({ deepLocate: true, replanningCycleLimit: 2.5 })).toEqual({ deepLocate: true })
    expect(agentTuningPayload({ deepLocate: true, replanningCycleLimit: 99 })).toEqual({ deepLocate: true })
    expect(agentTuningPayload({ deepLocate: true, replanningCycleLimit: undefined })).toEqual({ deepLocate: true })
  })
})
