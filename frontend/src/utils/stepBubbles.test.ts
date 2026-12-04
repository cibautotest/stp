import { describe, it, expect } from 'vitest'
import {
  tokenizeInstruction,
  parametersOf,
  isDynamicInstruction,
  stepsToNlp,
  nlpToSteps,
  resultToSteps,
  moveStep,
  normalizeInstruction,
  type BubbleStep,
} from './stepBubbles'
import type { NlpOptimizeResult } from '@/api/nlp'

describe('tokenizeInstruction', () => {
  it('${名称} 识别为参数片段，其余为文本', () => {
    expect(tokenizeInstruction('在对话框中输入${日期}')).toEqual([
      { type: 'text', text: '在对话框中输入' },
      { type: 'parameter', text: '${日期}', name: '日期' },
    ])
  })

  it('转义的 \\${ 不算参数；多段交替保持顺序', () => {
    const segs = tokenizeInstruction('输入\\${字面量} 和 ${a}，再输入 ${b.c}')
    expect(segs.filter(s => s.type === 'parameter').map(s => s.name)).toEqual(['a', 'b.c'])
    expect(segs.map(s => s.text).join('')).toBe('输入\\${字面量} 和 ${a}，再输入 ${b.c}')
  })

  it('没有参数时只有一段文本', () => {
    expect(tokenizeInstruction('点击登录按钮')).toEqual([{ type: 'text', text: '点击登录按钮' }])
  })

  it('参数名支持点路径与中文', () => {
    expect(parametersOf('输入${客户.姓名}和${账号}')).toEqual(['客户.姓名', '账号'])
    expect(parametersOf('无参数')).toEqual([])
  })
})

describe('isDynamicInstruction', () => {
  it('【动态】与[动态]前缀都算动态步骤，前面的空白不影响', () => {
    expect(isDynamicInstruction('【动态】 输入验证码')).toBe(true)
    expect(isDynamicInstruction('[动态]输入短信验证码')).toBe(true)
    expect(isDynamicInstruction('点击登录')).toBe(false)
  })
})

describe('stepsToNlp / nlpToSteps', () => {
  it('一步一行：去掉首尾空白与空步骤', () => {
    const steps: BubbleStep[] = [
      { id: 'a', method: 'aiInput', instruction: '  在对话框中输入${日期}  ', status: 'optimized', issues: [], source: 'ai' },
      { id: 'b', method: 'aiTap', instruction: '   ', status: 'optimized', issues: [], source: 'ai' },
      { id: 'c', method: 'aiTap', instruction: '点击发送按钮', status: 'optimized', issues: [], source: 'ai' },
    ]
    expect(stepsToNlp(steps)).toBe('在对话框中输入${日期}\n点击发送按钮')
  })

  it('手工输入的 NLP 按行拆成步骤，标记为 manual', () => {
    const steps = nlpToSteps('清空搜索框\n\n输入${客户名称}\n点击查询')
    expect(steps.map(s => s.instruction)).toEqual(['清空搜索框', '输入${客户名称}', '点击查询'])
    expect(steps.every(s => s.source === 'manual' && s.status === 'optimized' && s.method === 'aiAct')).toBe(true)
    expect(new Set(steps.map(s => s.id)).size).toBe(3)
  })

  it('normalizeInstruction 把换行压成空格并去首尾空白（一步不能跨行）', () => {
    expect(normalizeInstruction('  第一行\n第二行  ')).toBe('第一行 第二行')
  })
})

describe('resultToSteps', () => {
  const base = { mode: 'rewrite' as const, status: 'optimized', nlp: '', steps: [], parameters: [], appliedParameters: [], suggestions: [], warnings: [], summary: '' }

  it('把优化结果的每个步骤映射为气泡，保留方法 / 状态 / 问题', () => {
    const result: NlpOptimizeResult = {
      ...base,
      steps: [
        { sequence: 1, operationMethod: 'aiInput', instruction: '在对话框中输入${日期}', status: 'optimized', issues: [] },
        { sequence: 2, operationMethod: 'aiTap', instruction: '点击发送按钮', status: 'needs_confirmation', issues: ['未说明点击哪个按钮'] },
        { sequence: 3, operationMethod: 'aiAct', instruction: '原文步骤', status: 'manual_review', issues: [] },
      ],
    }
    const steps = resultToSteps(result)
    expect(steps.map(s => s.method)).toEqual(['aiInput', 'aiTap', 'aiAct'])
    expect(steps.map(s => s.status)).toEqual(['optimized', 'needs_confirmation', 'manual_review'])
    expect(steps[1].issues).toEqual(['未说明点击哪个按钮'])
    expect(steps.every(s => s.source === 'ai')).toBe(true)
    expect(new Set(steps.map(s => s.id)).size).toBe(3)
  })

  it('后端没给出结构化步骤时，按返回的 nlp 文本拆行兜底', () => {
    const steps = resultToSteps({ ...base, nlp: '步骤一\n步骤二' })
    expect(steps.map(s => s.instruction)).toEqual(['步骤一', '步骤二'])
  })

  it('方法缺失时补 aiAct', () => {
    const steps = resultToSteps({ ...base, steps: [{ sequence: 1, instruction: '点一下', status: 'optimized', issues: [] }] })
    expect(steps[0].method).toBe('aiAct')
  })
})

describe('moveStep', () => {
  const ids = (steps: { id: string }[]) => steps.map(s => s.id)
  const list = ['a', 'b', 'c'].map(id => ({ id }))

  it('上移 / 下移返回新数组，不改原数组', () => {
    expect(ids(moveStep(list, 2, 1))).toEqual(['a', 'c', 'b'])
    expect(ids(moveStep(list, 0, 2))).toEqual(['b', 'c', 'a'])
    expect(ids(list)).toEqual(['a', 'b', 'c'])
  })

  it('越界或原位移动返回等价数组', () => {
    expect(ids(moveStep(list, 0, -1))).toEqual(['a', 'b', 'c'])
    expect(ids(moveStep(list, 2, 3))).toEqual(['a', 'b', 'c'])
    expect(ids(moveStep(list, 1, 1))).toEqual(['a', 'b', 'c'])
  })
})
