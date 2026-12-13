// 步骤失败判定单测：node --test 测试用例可视化插件-v1.92/tests
// 覆盖：Task failed 关键字判定、按对话区失败文本纠正步骤状态、重复文本只纠正一条
const test = require('node:test')
const assert = require('node:assert')
const stepStatus = require('../scripts/step-status.js')

test('含 Task failed 关键字的文本判定为失败', () => {
  assert.equal(stepStatus.hasFailedMarker('Task failed: 页面中没有找到"救金"'), true)
  assert.equal(stepStatus.hasFailedMarker('plan\n task  FAILED \n done'), true)
  assert.equal(stepStatus.hasFailedMarker('断言页面里有救金'), false)
  assert.equal(stepStatus.hasFailedMarker(''), false)
  assert.equal(stepStatus.hasFailedMarker(null), false)
})

test('步骤文本自身含 Task failed 时，无论原状态如何都判为失败', () => {
  const log = [{ text: 'aiAct: Task failed 演示', status: 'success' }]
  assert.deepEqual(stepStatus.correctFailedSteps(log, []), [{ text: 'aiAct: Task failed 演示', status: 'failure' }])
})

test('响应区含失败文本的步骤由 success 纠正为 failure', () => {
  const log = [
    { text: 'aiAct: 断言页面里有救金', status: 'success' },
    { text: 'aiAct: 点击确定', status: 'success' },
  ]
  const failedBubbleTexts = ['aiAct: 断言页面里有救金']
  assert.deepEqual(stepStatus.correctFailedSteps(log, failedBubbleTexts), [
    { text: 'aiAct: 断言页面里有救金', status: 'failure' },
    { text: 'aiAct: 点击确定', status: 'success' },
  ])
})

test('running 状态且没有失败文本时保持 running', () => {
  const log = [{ text: 'aiAct: 点击确定', status: 'running' }]
  assert.deepEqual(stepStatus.correctFailedSteps(log, []), [{ text: 'aiAct: 点击确定', status: 'running' }])
})

test('没有失败文本时不改动任何状态', () => {
  const log = [
    { text: 'aiAct: 打开首页', status: 'success' },
    { text: 'aiAct: 点击确定', status: 'failure' },
  ]
  assert.deepEqual(stepStatus.correctFailedSteps(log, []), log)
})

test('同文本步骤出现多次时，一条失败文本只纠正一条，优先纠正尚未标为失败的那条', () => {
  const log = [
    { text: 'aiAct: 点击刷新', status: 'failure' },
    { text: 'aiAct: 点击刷新', status: 'success' },
    { text: 'aiAct: 点击刷新', status: 'success' },
  ]
  assert.deepEqual(stepStatus.correctFailedSteps(log, ['aiAct: 点击刷新']).map(s => s.status), ['failure', 'failure', 'success'])
  assert.deepEqual(stepStatus.correctFailedSteps(log, ['aiAct: 点击刷新', 'aiAct: 点击刷新']).map(s => s.status), ['failure', 'failure', 'failure'])
})

test('失败文本与步骤文本按空白规范化后比较', () => {
  const log = [{ text: 'aiAct:   断言 页面里有救金', status: 'success' }]
  assert.equal(stepStatus.correctFailedSteps(log, ['aiAct: 断言 页面里有救金'])[0].status, 'failure')
})

test('不修改传入的日志数组', () => {
  const log = [{ text: 'aiAct: 点击确定', status: 'success' }]
  const failed = ['aiAct: 点击确定']
  stepStatus.correctFailedSteps(log, failed)
  assert.equal(log[0].status, 'success')
  assert.deepEqual(failed, ['aiAct: 点击确定'])
})
