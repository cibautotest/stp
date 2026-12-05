import { describe, expect, it } from 'vitest'
import { useExecutionRunLog } from './useExecutionRunLog'

describe('useExecutionRunLog.clear', () => {
  it('清空日志并回到 idle（关闭日志条后不再显示"等待执行"）', () => {
    const run = useExecutionRunLog()
    run.start()
    run.add('已提交执行')
    run.finish('failed')
    expect(run.status.value).toBe('failed')
    expect(run.logs.value.length).toBe(1)

    run.clear()

    expect(run.status.value).toBe('idle')
    expect(run.logs.value).toEqual([])
  })

  it('clear 之后可以重新开始一轮', () => {
    const run = useExecutionRunLog()
    run.start()
    run.add('第一轮')
    run.clear()
    run.start()
    run.add('第二轮')

    expect(run.status.value).toBe('running')
    expect(run.logs.value.map(l => l.message)).toEqual(['第二轮'])
  })
})
