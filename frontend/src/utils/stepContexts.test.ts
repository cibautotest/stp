import { describe, it, expect } from 'vitest'
import type { BubbleStep } from './stepBubbles'
import { stepsFromText } from './caseStepsStorage'
import { resultToSteps } from './stepBubbles'
import {
  parseStepContexts,
  serializeStepContexts,
  contextsFromSteps,
  applyContextsToSteps,
  reconcileContextsByLines,
  attachContextsBySourceIndex,
  validateStepsContexts,
  validateStepContextText,
  nonEmptyLines,
  MAX_STEP_CONTEXT_LENGTH,
  MAX_STEP_CONTEXTS_JSON_LENGTH,
} from './stepContexts'
import type { NlpOptimizeResult } from '@/api/nlp'

const step = (instruction: string, extra: Partial<BubbleStep> = {}): BubbleStep => ({
  id: `id-${instruction}`, method: 'aiAct', instruction, status: 'optimized', issues: [], source: 'manual', ...extra,
})

describe('parseStepContexts / serializeStepContexts', () => {
  it('解析 JSON 稀疏对象，忽略非法项、trim 值、丢弃空值', () => {
    expect(parseStepContexts('{"2":"  上下文二  ","0":"上下文零","x":"忽略","1":"   "}')).toEqual({ 0: '上下文零', 2: '上下文二' })
    expect(parseStepContexts(null)).toEqual({})
    expect(parseStepContexts('bad json')).toEqual({})
    expect(parseStepContexts('[1,2]')).toEqual({})
  })

  it('序列化为规范 JSON（键按数字升序、trim、去空）；空映射输出 {}', () => {
    expect(serializeStepContexts({ 10: ' 后 ', 2: '前' })).toBe('{"2":"前","10":"后"}')
    expect(serializeStepContexts({})).toBe('{}')
    expect(serializeStepContexts({ 1: '   ' })).toBe('{}')
  })

  it('往返一致', () => {
    const json = '{"0":"说明零","3":"说明三"}'
    expect(serializeStepContexts(parseStepContexts(json))).toBe(json)
  })
})

describe('contextsFromSteps / applyContextsToSteps', () => {
  it('按非空指令步骤的 0-based 序号收集上下文；空指令步骤被忽略', () => {
    const steps = [
      step('点击查询', { context: ' 长下拉框 ' }),
      step('   '),
      step('点击导出', { context: '   ' }),
      step('保存', { context: '保存前确认' }),
    ]
    expect(contextsFromSteps(steps)).toEqual({ 0: '长下拉框', 2: '保存前确认' })
  })

  it('把存储的上下文按步骤顺序挂回气泡', () => {
    const out = applyContextsToSteps([step('A'), step('B'), step('C')], { 0: 'a', 2: 'c' })
    expect(out.map(s => s.context)).toEqual(['a', undefined, 'c'])
  })
})

describe('nonEmptyLines', () => {
  it('忽略空白行并兼容 CRLF', () => {
    expect(nonEmptyLines(' 步骤1 \r\n\r\n步骤2\n  \n步骤3')).toEqual(['步骤1', '步骤2', '步骤3'])
  })
})

describe('reconcileContextsByLines', () => {
  const oldLines = ['点击打开下拉框', '选择目标选项', '点击查询']
  const oldContexts = { 0: '很长的下拉框，向下滚动再匹配' }

  it('文本相同的行保留 context（插入新行后索引整体后移）', () => {
    expect(reconcileContextsByLines(oldLines, oldContexts, ['打开页面', ...oldLines])).toEqual({ 1: '很长的下拉框，向下滚动再匹配' })
  })

  it('行数相同的替换区间沿用原行 context', () => {
    expect(reconcileContextsByLines(oldLines, oldContexts, ['点击打开下拉框', '选择第二个选项', '点击查询']))
      .toEqual({ 0: '很长的下拉框，向下滚动再匹配' })
  })

  it('删除 / 拆分导致区间行数不等时丢弃该区间 context，不猜归属', () => {
    expect(reconcileContextsByLines(oldLines, oldContexts, ['选择目标选项', '点击查询'])).toEqual({})
    expect(reconcileContextsByLines(oldLines, oldContexts, ['点击打开', '下拉框', '选择目标选项', '点击查询'])).toEqual({})
  })

  it('多处变更按各自等长区间处理', () => {
    expect(reconcileContextsByLines(['A', 'B', 'C', 'D'], { 0: 'ctxA', 2: 'ctxC', 3: 'ctxD' }, ['A', 'B2', 'C']))
      .toEqual({ 0: 'ctxA', 2: 'ctxC' })
  })
})

describe('attachContextsBySourceIndex', () => {
  const originalLines = ['打开页面', '选择下拉框选项', '点击查询']
  const originalContexts = { 1: '很长的下拉框，向下滚动再匹配' }

  it('按 sourceIndex（1-based）继承；一行拆成多条时每条都带同一 context；无来源的步骤不带', () => {
    const steps = [
      step('打开页面', { sourceIndex: 1 }),
      step('点击长下拉框', { sourceIndex: 2 }),
      step('选择目标选项', { sourceIndex: 2 }),
      step('补充步骤'),
    ]
    const out = attachContextsBySourceIndex(steps, originalLines, originalContexts)
    expect(out.map(s => s.context)).toEqual([undefined, '很长的下拉框，向下滚动再匹配', '很长的下拉框，向下滚动再匹配', undefined])
  })

  it('没有任何 sourceIndex 时兜底按行文本匹配迁移', () => {
    const steps = [step('打开页面'), step('选择下拉框选项'), step('点击查询')]
    const out = attachContextsBySourceIndex(steps, originalLines, originalContexts)
    expect(out.map(s => s.context)).toEqual([undefined, '很长的下拉框，向下滚动再匹配', undefined])
  })

  it('resultToSteps 保留后端 sourceIndex 供上下文映射', () => {
    const result: NlpOptimizeResult = {
      mode: 'rewrite', status: 'optimized', nlp: '', steps: [{ sourceIndex: 2, instruction: '选择下拉框选项', status: 'optimized', issues: [] }],
      parameters: [], appliedParameters: [], suggestions: [], warnings: [], summary: '',
    }
    const steps = resultToSteps(result)
    expect(steps[0].sourceIndex).toBe(2)
    expect(attachContextsBySourceIndex(steps, originalLines, originalContexts)[0].context).toBe('很长的下拉框，向下滚动再匹配')
  })
})

describe('stepsFromText 上下文迁移', () => {
  const known: BubbleStep[] = [
    step('打开页面', { method: 'aiTap' }),
    step('点击打开下拉框', { method: 'aiTap', context: '很长的下拉框，向下滚动再匹配' }),
    step('点击查询', { method: 'aiTap' }),
  ]

  it('等长替换文本时保留该位置气泡的 context 与操作类型', () => {
    const steps = stepsFromText('打开页面\n点击打开下拉框\n点击查询按钮', known)
    expect(steps.map(s => s.instruction)).toEqual(['打开页面', '点击打开下拉框', '点击查询按钮'])
    expect(steps[1].context).toBe('很长的下拉框，向下滚动再匹配')
    // 等长替换行指令变了，操作类型按文本匹配不到 → 置空（既有行为）；上下文沿用
    expect(steps[2].context).toBeUndefined()
  })

  it('插入新行后原步骤 context 跟随到新位置', () => {
    const steps = stepsFromText('打开页面\n新增一行\n点击打开下拉框\n点击查询', known)
    expect(steps[2].context).toBe('很长的下拉框，向下滚动再匹配')
    expect(steps[1].context).toBeUndefined()
  })
})

describe('上下文长度校验', () => {
  it('单步超过 2000 字符返回错误', () => {
    expect(validateStepContextText('a'.repeat(MAX_STEP_CONTEXT_LENGTH))).toBeNull()
    expect(validateStepContextText('a'.repeat(MAX_STEP_CONTEXT_LENGTH + 1))).toContain('2000')
  })

  it('整体序列化后超过 20000 字符返回错误', () => {
    const steps = Array.from({ length: 11 }, (_, i) => step(`步骤${i}`, { context: 'b'.repeat(MAX_STEP_CONTEXT_LENGTH) }))
    const err = validateStepsContexts(steps)
    expect(err).toContain(String(MAX_STEP_CONTEXTS_JSON_LENGTH))
  })

  it('合法配置返回 null', () => {
    expect(validateStepsContexts([step('步骤', { context: '说明' })])).toBeNull()
  })
})
