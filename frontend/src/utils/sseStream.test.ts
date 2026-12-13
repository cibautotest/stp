import { describe, expect, it } from 'vitest'
import { parseSseBlock } from './sseStream'

describe('sseStream.parseSseBlock（带事件名的 SSE 分块解析）', () => {
  it('解析 event 名与 data', () => {
    expect(parseSseBlock('event: reasoning\ndata: {"delta":"先看步骤"}'))
      .toEqual({ name: 'reasoning', data: '{"delta":"先看步骤"}' })
  })

  it('没有 event 时默认 message', () => {
    expect(parseSseBlock('data: keepalive')).toEqual({ name: 'message', data: 'keepalive' })
  })

  it('多行 data 用换行拼接（YAML / 长文本增量）', () => {
    expect(parseSseBlock('event: chunk\ndata: line1\ndata: line2'))
      .toEqual({ name: 'chunk', data: 'line1\nline2' })
  })

  it('心跳注释行与空行不产生事件', () => {
    expect(parseSseBlock(': ping')).toBeNull()
    expect(parseSseBlock('')).toBeNull()
  })

  it('data 里的冒号不被截断（JSON 内的 URL）', () => {
    expect(parseSseBlock('event: complete\ndata: {"url":"http://a.com"}')?.data).toBe('{"url":"http://a.com"}')
  })
})
