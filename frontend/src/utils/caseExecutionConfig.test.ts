import { describe, it, expect } from 'vitest'
import {
  defaultCaseExecutionConfig,
  defaultDispatchMode,
  normalizeCaseExecutionConfig,
  parseCaseExecutionConfig,
  serializeCaseExecutionConfig,
} from './caseExecutionConfig'

/**
 * 用例级执行配置（存量用例无配置时的默认值 / 解析 / 序列化）：
 * 默认不登录、自然语言执行、有头、开启深度定位；
 * 执行方式按用户是否配置个人执行机地址：有 → 本地执行机，无 → 平台节点。
 */
describe('caseExecutionConfig 默认配置', () => {
  it('用户配置了执行机地址 → 默认本地执行；否则默认平台节点', () => {
    expect(defaultDispatchMode(true)).toBe('LOCAL')
    expect(defaultDispatchMode(false)).toBe('PLATFORM')

    expect(defaultCaseExecutionConfig(true)).toEqual({
      dispatchMode: 'LOCAL',
      loginMethodId: '',
      executionMode: 'NLP',
      headless: false,
      deepLocate: true,
      replanningCycleLimit: null,
      params: {},
    })
    expect(defaultCaseExecutionConfig(false).dispatchMode).toBe('PLATFORM')
  })

  it('存量用例无配置（null / 空串 / 非法 JSON）→ 默认值', () => {
    expect(parseCaseExecutionConfig(null, false).executionMode).toBe('NLP')
    expect(parseCaseExecutionConfig('', true).dispatchMode).toBe('LOCAL')
    const broken = parseCaseExecutionConfig('{bad', false)
    expect(broken).toEqual(defaultCaseExecutionConfig(false))
  })

  it('解析已保存配置：完整字段保留，非法字段回退默认', () => {
    const saved = JSON.stringify({
      dispatchMode: 'LOCAL',
      loginMethodId: 'lm-1',
      executionMode: 'YAML',
      headless: true,
      deepLocate: false,
      replanningCycleLimit: 7,
      params: { a: 'v', bad: 1 },
    })
    expect(parseCaseExecutionConfig(saved, false)).toEqual({
      dispatchMode: 'LOCAL',
      loginMethodId: 'lm-1',
      executionMode: 'YAML',
      headless: true,
      deepLocate: false,
      replanningCycleLimit: 7,
      params: { a: 'v' },
    })

    const invalid = normalizeCaseExecutionConfig({
      dispatchMode: 'UNKNOWN',
      executionMode: 'BAD',
      headless: 'yes',
      deepLocate: 1,
      replanningCycleLimit: 99,
      params: ['x'],
    }, true)
    expect(invalid).toEqual(defaultCaseExecutionConfig(true))
  })

  it('序列化后再解析保持不变（round-trip）', () => {
    const config = {
      dispatchMode: 'PLATFORM' as const,
      loginMethodId: '',
      executionMode: 'NLP' as const,
      headless: false,
      deepLocate: true,
      replanningCycleLimit: 3,
      params: { name: '张三' },
    }
    const json = serializeCaseExecutionConfig(config)
    expect(parseCaseExecutionConfig(json, true)).toEqual(config)
  })

  it('保留计划执行环境 ID，空值不输出', () => {
    const parsed = parseCaseExecutionConfig(
      JSON.stringify({ ...defaultCaseExecutionConfig(false), environmentId: ' env-1 ' }),
      false,
    )
    expect(parsed.environmentId).toBe('env-1')
    expect(serializeCaseExecutionConfig(parsed)).toContain('"environmentId":"env-1"')
    const cleared = parseCaseExecutionConfig(
      JSON.stringify({ ...defaultCaseExecutionConfig(false), environmentId: '' }),
      false,
    )
    expect(cleared.environmentId).toBeUndefined()
  })

  it('解析计划串行/并行配置，缺省不输出该字段', () => {
    const parallel = parseCaseExecutionConfig(
      JSON.stringify({ ...defaultCaseExecutionConfig(false), executionConcurrency: 'PARALLEL' }),
      false,
    )
    expect(parallel.executionConcurrency).toBe('PARALLEL')
    expect(serializeCaseExecutionConfig(parallel)).toContain('"executionConcurrency":"PARALLEL"')
    const defaults = defaultCaseExecutionConfig(false)
    expect(defaults.executionConcurrency).toBeUndefined()
  })
})
