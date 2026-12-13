import { describe, it, expect } from 'vitest'
import { stepsFromText, loadCaseSteps, saveCaseSteps, CASE_STEPS_STORAGE_PREFIX } from './caseStepsStorage'
import { nlpToSteps, type BubbleStep } from './stepBubbles'

const known: BubbleStep[] = [
  { id: 'a-1', method: 'aiTap', instruction: '点击登录按钮', status: 'optimized', issues: [], source: 'ai' },
  { id: 'a-2', method: 'formFill', instruction: '批量填写：输入[姓名]=张三', status: 'optimized', issues: [], source: 'ai' },
]

const fakeStorage = () => {
  const map = new Map<string, string>()
  return { getItem: (k: string) => map.get(k) ?? null, setItem: (k: string, v: string) => { map.set(k, v) }, removeItem: (k: string) => { map.delete(k) }, map }
}

describe('stepsFromText', () => {
  it('文本里每一行一个气泡；和已知步骤指令相同的行沿用它的操作类型，其余不标操作类型', () => {
    const steps = stepsFromText('点击登录按钮\n输入验证码\n批量填写：输入[姓名]=张三', known)
    expect(steps.map(s => [s.method, s.instruction, s.status])).toEqual([
      ['aiTap', '点击登录按钮', 'optimized'],
      ['', '输入验证码', 'optimized'],
      ['formFill', '批量填写：输入[姓名]=张三', 'optimized'],
    ])
  })

  it('没有已知步骤时全部不标操作类型（formFill 行按格式识别）', () => {
    expect(stepsFromText('打开首页\n点击登录').every(s => s.method === '')).toBe(true)
    expect(stepsFromText('批量填写：勾选[协议]')[0].method).toBe('formFill')
  })

  it('同一个指令出现两次时各自成气泡', () => {
    expect(stepsFromText('点击下一页\n点击下一页', known)).toHaveLength(2)
  })

  it('nlpToSteps 的 unlabeled 选项：普通行不标操作类型', () => {
    expect(nlpToSteps('打开首页\n批量填写：勾选[协议]', 'manual', { unlabeled: true }).map(s => s.method)).toEqual(['', 'formFill'])
  })
})

describe('caseStepsStorage', () => {
  it('保存后能按用例 id 取回，且与文本一致时才有效', () => {
    const storage = fakeStorage()
    saveCaseSteps('c1', known, storage)
    expect(storage.map.has(CASE_STEPS_STORAGE_PREFIX + 'c1')).toBe(true)
    const loaded = loadCaseSteps('c1', '点击登录按钮\n批量填写：输入[姓名]=张三', storage)
    expect(loaded?.map(s => s.method)).toEqual(['aiTap', 'formFill'])
    // 只取回方法和指令，状态统一为 optimized
    expect(loaded?.every(s => s.status === 'optimized' && s.source === 'ai')).toBe(true)
  })

  it('没标操作类型的行也一并保存：混有已知 / 未知操作类型的文本保存后仍能取回', () => {
    const storage = fakeStorage()
    const mixed = stepsFromText('打开首页\n点击登录按钮', known)
    saveCaseSteps('c2', mixed, storage)
    const loaded = loadCaseSteps('c2', '打开首页\n点击登录按钮', storage)
    expect(loaded?.map(s => s.method)).toEqual(['', 'aiTap'])
  })

  it('文本已被改过（行对不上）或没存过 → null', () => {
    const storage = fakeStorage()
    expect(loadCaseSteps('c1', '点击登录按钮', storage)).toBeNull()
    saveCaseSteps('c1', known, storage)
    expect(loadCaseSteps('c1', '点击登录按钮\n别的步骤', storage)).toBeNull()
    expect(loadCaseSteps('c1', '点击登录按钮\n批量填写：输入[姓名]=张三\n新增的一行', storage)).toBeNull()
  })

  it('存储不可用或内容损坏时不抛错', () => {
    expect(loadCaseSteps('c1', 'A', null)).toBeNull()
    const broken = fakeStorage()
    broken.setItem(CASE_STEPS_STORAGE_PREFIX + 'c1', '{bad json')
    expect(loadCaseSteps('c1', 'A', broken)).toBeNull()
    expect(() => saveCaseSteps('c1', known, null)).not.toThrow()
  })
})
