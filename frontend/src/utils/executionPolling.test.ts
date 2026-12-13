import { describe, it, expect, vi } from 'vitest'
import { effectScope } from 'vue'
import {
  POLL_INTERVAL_MS,
  MAX_POLLS,
  MAX_CONSECUTIVE_FAILURES,
  describePollTimeout,
  outcomeForStatus,
  pollExecution,
  type ExecutionStatus,
} from './executionPolling'
import { useExecutionPoller } from '@/composables/useExecutionPoller'

/** 不真正等待的 sleep：直接继续，并记录等待的时长 */
const instantSleep = () => {
  const waits: number[] = []
  const sleep = (ms: number) => {
    waits.push(ms)
    return Promise.resolve()
  }
  return { sleep, waits }
}

const httpError = (status: number, error: string) => {
  const err: any = new Error('Request failed with status code ' + status)
  err.response = { status, data: { error } }
  return err
}

const flush = () => new Promise(resolve => setTimeout(resolve, 0))

describe('outcomeForStatus', () => {
  it('completed / failed / cancelled 是终态，其余返回 null 表示继续轮询', () => {
    expect(outcomeForStatus({ status: 'completed', reportUrl: 'r' }, 2)).toMatchObject({ kind: 'completed', reportUrl: 'r', polls: 2 })
    expect(outcomeForStatus({ status: 'failed', error: 'boom' }, 3)).toMatchObject({ kind: 'failed', error: 'boom', polls: 3 })
    expect(outcomeForStatus({ status: 'cancelled' }, 1)).toMatchObject({ kind: 'cancelled', polls: 1 })
    expect(outcomeForStatus({ status: 'queued', queuePosition: 2 }, 1)).toBeNull()
    expect(outcomeForStatus({ status: 'running' }, 1)).toBeNull()
  })
})

describe('describePollTimeout', () => {
  it('给出等待秒数与轮询次数', () => {
    expect(describePollTimeout(100, 3000)).toBe('执行超时：已等待 300 秒（100 次轮询），任务未在预期时间内完成')
  })
})

describe('pollExecution', () => {
  it('每次轮询前等待一个间隔；每次成功响应都回调 onUpdate 并带 queuePosition；终态返回结果', async () => {
    const { sleep, waits } = instantSleep()
    const seen: ExecutionStatus[] = []
    const fetchStatus = vi.fn()
      .mockResolvedValueOnce({ status: 'queued', queuePosition: 2 })
      .mockResolvedValueOnce({ status: 'running' })
      .mockResolvedValueOnce({ status: 'completed', reportUrl: 'http://r' })

    const outcome = await pollExecution(fetchStatus, { onUpdate: s => seen.push(s), sleep })

    expect(outcome).toMatchObject({ kind: 'completed', reportUrl: 'http://r', polls: 3 })
    expect(fetchStatus).toHaveBeenCalledTimes(3)
    expect(seen.map(s => s.status)).toEqual(['queued', 'running', 'completed'])
    expect(seen[0].queuePosition).toBe(2)
    expect(waits).toEqual([POLL_INTERVAL_MS, POLL_INTERVAL_MS, POLL_INTERVAL_MS])
  })

  it('cancelled 是终态，不再继续轮询', async () => {
    const fetchStatus = vi.fn().mockResolvedValue({ status: 'cancelled' })
    const outcome = await pollExecution(fetchStatus, { sleep: instantSleep().sleep })
    expect(outcome).toMatchObject({ kind: 'cancelled', polls: 1 })
    expect(fetchStatus).toHaveBeenCalledTimes(1)
  })

  it('单次请求失败不打断，恢复后继续', async () => {
    const fetchStatus = vi.fn()
      .mockRejectedValueOnce(httpError(502, 'Unable to get execution status'))
      .mockResolvedValueOnce({ status: 'running' })
      .mockResolvedValueOnce({ status: 'completed' })
    const outcome = await pollExecution(fetchStatus, { sleep: instantSleep().sleep })
    expect(outcome).toMatchObject({ kind: 'completed', polls: 3 })
  })

  it('连续失败达到上限 → network_error，并带上原始错误信息', async () => {
    const fetchStatus = vi.fn().mockRejectedValue(httpError(502, 'Unable to get execution status'))
    const outcome = await pollExecution(fetchStatus, { sleep: instantSleep().sleep })
    expect(outcome).toMatchObject({ kind: 'network_error', polls: MAX_CONSECUTIVE_FAILURES })
    expect((outcome as any).error).toContain('Unable to get execution status')
    expect((outcome as any).error).toContain('请检查执行服务是否运行')
  })

  it('平台返回 404（任务不存在或已过期）是确定结论，立即结束并透出后端文案', async () => {
    const fetchStatus = vi.fn().mockRejectedValue(httpError(404, '执行任务不存在或已过期（执行机可能已重启）'))
    const outcome = await pollExecution(fetchStatus, { sleep: instantSleep().sleep })
    expect(outcome).toMatchObject({ kind: 'expired', error: '执行任务不存在或已过期（执行机可能已重启）', polls: 1 })
    expect(fetchStatus).toHaveBeenCalledTimes(1)
  })

  it('达到最大轮询次数 → timeout，文案含等待时长', async () => {
    const fetchStatus = vi.fn().mockResolvedValue({ status: 'running' })
    const outcome = await pollExecution(fetchStatus, { sleep: instantSleep().sleep })
    expect(outcome).toMatchObject({ kind: 'timeout', polls: MAX_POLLS })
    expect((outcome as any).error).toBe(describePollTimeout(MAX_POLLS, POLL_INTERVAL_MS))
    expect(fetchStatus).toHaveBeenCalledTimes(MAX_POLLS)
  })

  it('等待期间被中止 → aborted，不再发起请求', async () => {
    const controller = new AbortController()
    const fetchStatus = vi.fn().mockResolvedValue({ status: 'running' })
    const pending = pollExecution(fetchStatus, {
      signal: controller.signal,
      sleep: () => {
        controller.abort()
        return Promise.resolve()
      },
    })
    const outcome = await pending
    expect(outcome).toMatchObject({ kind: 'aborted' })
    expect(fetchStatus).not.toHaveBeenCalled()
  })

  it('请求串行：上一次未返回前不会发起下一次', async () => {
    let finishFirst: (v: ExecutionStatus) => void = () => {}
    const fetchStatus = vi.fn()
      .mockImplementationOnce(() => new Promise<ExecutionStatus>(resolve => { finishFirst = resolve }))
      .mockResolvedValue({ status: 'completed' })
    const pending = pollExecution(fetchStatus, { sleep: instantSleep().sleep, maxPolls: 5 })
    await flush()
    await flush()
    // 第一次请求挂着时，循环必须停在等待处
    expect(fetchStatus).toHaveBeenCalledTimes(1)
    finishFirst({ status: 'running' })
    const outcome = await pending
    expect(outcome).toMatchObject({ kind: 'completed' })
    expect(fetchStatus).toHaveBeenCalledTimes(2)
  })
})

describe('useExecutionPoller', () => {
  const gatedPoller = () => {
    const scope = effectScope()
    const fetchStatus = vi.fn().mockResolvedValue({ status: 'running' })
    const poller = scope.run(() => useExecutionPoller(fetchStatus))!
    let release: () => void = () => {}
    const gate = new Promise<void>(resolve => { release = resolve })
    const pending = poller.run('e1', { sleep: () => gate, maxPolls: 5 })
    return { scope, poller, pending, release }
  }

  it('轮询进行中 polling 为 true；作用域销毁（组件卸载）时中止轮询并复位', async () => {
    const { scope, poller, pending, release } = gatedPoller()
    await flush()
    expect(poller.polling.value).toBe(true)
    scope.stop()
    release()
    expect(await pending).toMatchObject({ kind: 'aborted' })
    expect(poller.polling.value).toBe(false)
  })

  it('stop() 中止当前轮询', async () => {
    const { scope, poller, pending, release } = gatedPoller()
    await flush()
    poller.stop()
    release()
    expect(await pending).toMatchObject({ kind: 'aborted' })
    expect(poller.polling.value).toBe(false)
    scope.stop()
  })
})
