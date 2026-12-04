import { describe, it, expect } from 'vitest'
import { createSseParser, logLineForProgress, appendRunLog, clampRunLogLine, isEventStream, formatLogTime } from './executionLog'

describe('createSseParser', () => {
  it('一个 chunk 里的多个事件全部解析出来', () => {
    const p = createSseParser()
    const out = p.push('data: {"type":"connected","executionId":"e1"}\n\ndata: {"type":"started","executionId":"e1"}\n\n')
    expect(out).toEqual([
      { type: 'connected', executionId: 'e1' },
      { type: 'started', executionId: 'e1' },
    ])
  })

  it('事件被拆在两个 chunk 里时拼起来，前半个 chunk 不产出', () => {
    const p = createSseParser()
    expect(p.push('data: {"type":"step_prog')).toEqual([])
    expect(p.push('ress","subTask":"打开首页"}\n\n')).toEqual([{ type: 'step_progress', subTask: '打开首页' }])
  })

  it('心跳注释行忽略，结尾没有空行的最后一个事件由 flush 给出', () => {
    const p = createSseParser()
    expect(p.push(': heartbeat\n\n')).toEqual([])
    expect(p.push('data: {"type":"completed"}')).toEqual([])
    expect(p.flush()).toEqual([{ type: 'completed' }])
  })

  it('CRLF 换行与 data 冒号后的空格都能处理', () => {
    const p = createSseParser()
    expect(p.push('data:{"type":"queued","position":1}\r\n\r\n')).toEqual([{ type: 'queued', position: 1 }])
  })

  it('不是 JSON 的数据行丢弃，不影响后面的事件', () => {
    const p = createSseParser()
    expect(p.push('data: ping\n\ndata: {"type":"failed","error":"x"}\n\n')).toEqual([{ type: 'failed', error: 'x' }])
  })

  it('事件带 id / event 行时只取 data', () => {
    const p = createSseParser()
    expect(p.push('id: 3\nevent: progress\ndata: {"type":"heartbeat"}\n\n')).toEqual([{ type: 'heartbeat' }])
  })
})

describe('logLineForProgress', () => {
  const at = new Date(2026, 11, 4, 9, 5, 7)

  it('connected / started / queued 给出对应文案', () => {
    expect(logLineForProgress({ type: 'connected' }, at)).toMatchObject({ type: 'info' })
    expect(logLineForProgress({ type: 'started' }, at)).toMatchObject({ message: '执行机已开始执行', type: 'info' })
    expect(logLineForProgress({ type: 'queued', position: 2 }, at)).toMatchObject({ message: '排队中（队列位置 2）', type: 'info' })
  })

  it('step_progress 显示子任务；step_start / step_complete 显示序号与总步数', () => {
    expect(logLineForProgress({ type: 'step_progress', subTask: '正在打开 https://a.com' }, at))
      .toMatchObject({ message: '正在打开 https://a.com', type: 'info' })
    expect(logLineForProgress({ type: 'step_start', step: { index: 1, total: 4, type: 'aiTap', description: '点击查询' } }, at))
      .toMatchObject({ message: '步骤 2/4：点击查询', type: 'info' })
    expect(logLineForProgress({ type: 'step_complete', step: { index: 0, total: 4, description: '打开首页' } }, at))
      .toMatchObject({ message: '步骤 1/4 完成', type: 'success' })
  })

  it('completed 带用时与报告地址，failed 带错误，cancelled 带原因', () => {
    expect(logLineForProgress({ type: 'completed', duration: 12500, reportUrl: '/reports/r.html' }, at))
      .toMatchObject({ message: '执行完成，用时 12.5 秒；报告：/reports/r.html', type: 'success' })
    expect(logLineForProgress({ type: 'completed', duration: 0 }, at)).toMatchObject({ message: '执行完成，用时 0 秒' })
    expect(logLineForProgress({ type: 'failed', error: 'net::ERR_CONNECTION_REFUSED' }, at))
      .toMatchObject({ message: '执行失败：net::ERR_CONNECTION_REFUSED', type: 'error' })
    expect(logLineForProgress({ type: 'cancelled', message: 'user cancelled' }, at))
      .toMatchObject({ message: '执行已取消：user cancelled', type: 'warning' })
  })

  it('heartbeat 与未知事件不产生日志行', () => {
    expect(logLineForProgress({ type: 'heartbeat', timestamp: 1 }, at)).toBeNull()
    expect(logLineForProgress({ type: 'whatever' }, at)).toBeNull()
    expect(logLineForProgress(null, at)).toBeNull()
  })

  it('日志行带 HH:mm:ss 时间', () => {
    expect(logLineForProgress({ type: 'started' }, at)?.time).toBe('09:05:07')
  })
})

describe('appendRunLog', () => {
  const line = (message: string, type: 'info' | 'success' | 'error' | 'warning' = 'info') => ({ time: '09:05:07', message, type })

  it('追加到末尾且不改原数组', () => {
    const before = [line('a')]
    const after = appendRunLog(before, line('b'))
    expect(after.map(l => l.message)).toEqual(['a', 'b'])
    expect(before.map(l => l.message)).toEqual(['a'])
  })

  it('相邻且文案、级别都相同的行合并（同一子任务被重复推送）', () => {
    let lines = appendRunLog([], line('正在打开首页'))
    lines = appendRunLog(lines, line('正在打开首页'))
    lines = appendRunLog(lines, line('正在打开首页'))
    expect(lines.map(l => l.message)).toEqual(['正在打开首页'])
  })

  it('文案相同但级别不同不合并；中间隔了别的行也不合并', () => {
    expect(appendRunLog([line('x')], line('x', 'error'))).toHaveLength(2)
    expect(appendRunLog([line('x'), line('y')], line('x'))).toHaveLength(3)
  })
})

describe('clampRunLogLine', () => {
  const at = new Date(2026, 11, 4, 9, 5, 7)
  const clamp = (message: string) => clampRunLogLine({ message, type: 'error' }, at)

  it('短文案原样保留，不带 detail', () => {
    expect(clamp('执行失败: 超时')).toEqual({ time: '09:05:07', message: '执行失败: 超时', type: 'error' })
  })

  it('超过上限的文案（模型的原始报错可达上千字符）截断加省略号，全文放进 detail', () => {
    const long = '执行失败: ' + 'x'.repeat(1000)
    const line = clamp(long)
    expect(line.message).toBe(long.slice(0, 299) + '…')
    expect(line.detail).toBe(long)
  })

  it('已经带 detail 的行以 detail 为准截断，不会二次截断', () => {
    const first = clamp('y'.repeat(500))
    const again = clampRunLogLine(first, at)
    expect(again.message).toBe(first.message)
    expect(again.detail).toBe(first.detail)
  })
})

describe('isEventStream', () => {
  it('只认 text/event-stream（带不带 charset 都行）', () => {
    expect(isEventStream('text/event-stream')).toBe(true)
    expect(isEventStream('text/event-stream; charset=utf-8')).toBe(true)
    expect(isEventStream('text/html')).toBe(false)
    expect(isEventStream(null)).toBe(false)
    expect(isEventStream(undefined)).toBe(false)
  })
})

describe('formatLogTime', () => {
  it('两位补零', () => {
    expect(formatLogTime(new Date(2026, 0, 2, 3, 4, 5))).toBe('03:04:05')
    expect(formatLogTime()).toMatch(/^\d{2}:\d{2}:\d{2}$/)
  })
})
