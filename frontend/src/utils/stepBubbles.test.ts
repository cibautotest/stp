import { describe, it, expect } from 'vitest'
import {
  tokenizeInstruction,
  parametersOf,
  isDynamicInstruction,
  stepsToNlp,
  nlpToSteps,
  resultToSteps,
  moveStep,
  dropStep,
  insertStep,
  normalizeInstruction,
  parseFormFill,
  formFillRows,
  confirmSteps,
  METHOD_LABELS,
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

  it('后端标记 formFill 的步骤：气泡方法为 formFill，指令原样保留', () => {
    const instruction = '批量填写：输入[姓名]=张三；选择[用户类型]=${客户.类型}；勾选[协议]'
    const steps = resultToSteps({ ...base, steps: [{ sequence: 1, operationMethod: 'formFill', operationType: 'form', instruction, status: 'optimized', issues: [] }] })
    expect(steps[0].method).toBe('formFill')
    expect(steps[0].instruction).toBe(instruction)
    expect(formFillRows(steps[0]).map(r => [r.type, r.field])).toEqual([['input', '姓名'], ['select', '用户类型'], ['check', '协议']])
  })

  it('后端漏标 formFill 但指令是「批量填写：」格式 → 同样按 formFill 展示', () => {
    const steps = resultToSteps({ ...base, steps: [{ sequence: 1, operationMethod: 'aiAct', instruction: '批量填写：单选[性别]=女', status: 'optimized', issues: [] }] })
    expect(steps[0].method).toBe('formFill')
  })
})

describe('parseFormFill / formFillRows', () => {
  it('解析批量填写步骤里的字段动作；兼容【动态】前缀', () => {
    expect(parseFormFill('批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]；取消勾选[通知]；单选[性别]=男')).toEqual([
      { type: 'input', field: '姓名', value: '张三' },
      { type: 'select', field: '用户类型', value: '企业用户' },
      { type: 'check', field: '协议', value: '' },
      { type: 'uncheck', field: '通知', value: '' },
      { type: 'radio', field: '性别', value: '男' },
    ])
    expect(parseFormFill('【动态】批量填写：输入[验证码]=${code}')).toEqual([{ type: 'input', field: '验证码', value: '${code}' }])
    expect(parseFormFill('批量填写 : 输入[备注]=时间: 12:00')).toEqual([{ type: 'input', field: '备注', value: '时间: 12:00' }])
  })

  it('不是批量填写格式或格式不对时返回 null', () => {
    expect(parseFormFill('点击登录按钮')).toBeNull()
    expect(parseFormFill('批量填写：点击[保存]')).toBeNull()
    // 取值里夹着另一个动作（逗号分隔的多个字段）→ 不当 formFill，与后端、引擎一致
    expect(parseFormFill('批量填写：输入[姓名]=张三,输入[手机号]=138')).toBeNull()
    expect(parseFormFill('批量填写：')).toBeNull()
    expect(parseFormFill('')).toBeNull()
  })

  it('手工输入的 NLP 里「批量填写：」行也识别为 formFill 气泡，并给出字段行', () => {
    const steps = nlpToSteps('批量填写：输入[姓名]=张三；勾选[协议]\n点击保存')
    expect(steps.map(s => s.method)).toEqual(['formFill', 'aiAct'])
    expect(formFillRows(steps[0])).toEqual([
      { type: 'input', field: '姓名', value: '张三' },
      { type: 'check', field: '协议', value: '' },
    ])
    // 写得不合规时不显示字段行
    const bad = nlpToSteps('批量填写：点击[保存]')
    expect(formFillRows(bad[0])).toEqual([])
  })

  it('方法名有中文说明，formFill 标为表单批量填写', () => {
    expect(METHOD_LABELS.formFill).toBe('表单批量填写')
    expect(METHOD_LABELS.aiInput).toBeTruthy()
    expect(METHOD_LABELS.unknownMethod).toBeUndefined()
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

describe('insertStep（上方/下方插入步骤）', () => {
  const ids = (steps: { id: string }[]) => steps.map(s => s.id)
  const list = ['a', 'b', 'c'].map(id => ({ id }))
  const added = { id: 'x' }

  it('在指定位置插入步骤，不改原数组', () => {
    expect(ids(insertStep(list, 0, added))).toEqual(['x', 'a', 'b', 'c'])
    expect(ids(insertStep(list, 1, added))).toEqual(['a', 'x', 'b', 'c'])
    expect(ids(insertStep(list, 3, added))).toEqual(['a', 'b', 'c', 'x'])
    expect(ids(list)).toEqual(['a', 'b', 'c'])
  })

  it('位置越界时收敛到首尾；空列表插入到首位', () => {
    expect(ids(insertStep(list, -1, added))).toEqual(['x', 'a', 'b', 'c'])
    expect(ids(insertStep(list, 99, added))).toEqual(['a', 'b', 'c', 'x'])
    expect(ids(insertStep([], 0, added))).toEqual(['x'])
  })
})

describe('dropStep（拖拽调整顺序）', () => {
  const ids = (steps: { id: string }[]) => steps.map(s => s.id)
  const list = ['a', 'b', 'c', 'd'].map(id => ({ id }))

  it('往下拖：放到目标前 / 后', () => {
    expect(ids(dropStep(list, 0, 2, 'before'))).toEqual(['b', 'a', 'c', 'd'])
    expect(ids(dropStep(list, 0, 2, 'after'))).toEqual(['b', 'c', 'a', 'd'])
  })

  it('往上拖：放到目标前 / 后', () => {
    expect(ids(dropStep(list, 3, 1, 'before'))).toEqual(['a', 'd', 'b', 'c'])
    expect(ids(dropStep(list, 3, 1, 'after'))).toEqual(['a', 'b', 'd', 'c'])
  })

  it('拖到原位或原位前/后不改变顺序，且不改原数组', () => {
    expect(ids(dropStep(list, 1, 1, 'before'))).toEqual(['a', 'b', 'c', 'd'])
    expect(ids(dropStep(list, 0, 1, 'before'))).toEqual(['a', 'b', 'c', 'd'])
    expect(ids(dropStep(list, 1, 0, 'after'))).toEqual(['a', 'b', 'c', 'd'])
    expect(ids(list)).toEqual(['a', 'b', 'c', 'd'])
  })

  it('越界时返回等价数组', () => {
    expect(ids(dropStep(list, -1, 1, 'before'))).toEqual(['a', 'b', 'c', 'd'])
    expect(ids(dropStep(list, 0, 4, 'after'))).toEqual(['a', 'b', 'c', 'd'])
  })
})

describe('confirmSteps（应用 / 采纳后不再标红）', () => {
  const raw: BubbleStep[] = [
    {
      id: 'ai-1', method: 'formFill', instruction: '批量填写：输入[姓名]=张三',
      status: 'manual_review', issues: ['AI 返回的批量填写步骤不符合「批量填写：输入[字段]=值」语法，已保留原步骤'], source: 'ai',
    },
    {
      id: 'ai-2', method: 'aiTap', instruction: '点击查询按钮',
      status: 'needs_confirmation', issues: ['操作类型不在支持范围'], source: 'ai',
    },
  ]

  it('状态归为 optimized 且清空 issue', () => {
    const accepted = confirmSteps(raw)
    expect(accepted.map(step => step.status)).toEqual(['optimized', 'optimized'])
    expect(accepted.every(step => step.issues.length === 0)).toBe(true)
  })

  it('不改原数组、保留指令与操作类型', () => {
    const accepted = confirmSteps(raw)
    expect(raw[0].status).toBe('manual_review')
    expect(accepted.map(step => step.instruction)).toEqual(raw.map(step => step.instruction))
    expect(accepted.map(step => step.method)).toEqual(raw.map(step => step.method))
  })

  it('空指令仍保留需人工处理标记', () => {
    const [step] = confirmSteps([{ ...raw[0], instruction: '   ' }])
    expect(step.status).toBe('manual_review')
    expect(step.issues).toEqual([])
  })
})
