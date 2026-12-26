import { describe, it, expect } from 'vitest'
import { pickAutoStepIndex, resolveDisplayStep, formatStepDuration, isCompletedStep } from './executionSteps'
import type { ReportStepView } from '@/api/reports'

function step(index: number, status: ReportStepView['status'], phase: ReportStepView['phase'] = 'business'): ReportStepView {
  return { index, label: `步骤${index}`, phase, status, screenshotUrl: status === 'success' || status === 'error' ? `/shot/${index}` : null }
}

describe('executionSteps 自动选中规则', () => {
  it('运行中：跟随最新已完成步骤；无已完成步骤时无选中', () => {
    const steps = [step(1, 'success'), step(2, 'running'), step(3, 'pending')]
    expect(pickAutoStepIndex(steps, false)).toBe(1)
    expect(pickAutoStepIndex([step(1, 'running'), step(2, 'pending')], false)).toBeNull()
  })

  it('结束后：优先第一个 error 步骤，否则最后一步', () => {
    const failed = [step(1, 'success'), step(2, 'error'), step(3, 'pending')]
    expect(pickAutoStepIndex(failed, true)).toBe(2)
    const passed = [step(1, 'success'), step(2, 'success')]
    expect(pickAutoStepIndex(passed, true)).toBe(2)
  })

  it('用户锁定已完成步骤时优先展示该步骤，未完成步骤不可锁定', () => {
    const steps = [step(1, 'success'), step(2, 'error'), step(3, 'pending')]
    expect(resolveDisplayStep(steps, 1, true)?.index).toBe(1)
    expect(resolveDisplayStep(steps, 3, true)?.index).toBe(2)
    expect(resolveDisplayStep(steps, null, true)?.index).toBe(2)
  })

  it('步骤 0（打开页面）可被自动选中与锁定查看', () => {
    const steps = [step(0, 'success'), step(1, 'running'), step(2, 'pending')]
    expect(pickAutoStepIndex(steps, false)).toBe(0)
    expect(resolveDisplayStep(steps, null, false)?.index).toBe(0)
    expect(resolveDisplayStep(steps, 0, false)?.index).toBe(0)
    expect(resolveDisplayStep([step(0, 'success'), step(1, 'success')], null, true)?.index).toBe(1)
  })

  it('isCompletedStep 与耗时格式化', () => {
    expect(isCompletedStep(step(1, 'success'))).toBe(true)
    expect(isCompletedStep(step(1, 'error'))).toBe(true)
    expect(isCompletedStep(step(1, 'running'))).toBe(false)
    expect(isCompletedStep(step(1, 'pending'))).toBe(false)
    expect(formatStepDuration(120)).toBe('120ms')
    expect(formatStepDuration(1500)).toBe('1.5s')
    expect(formatStepDuration(null)).toBe('')
  })
})
