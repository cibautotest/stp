/**
 * 带事件名的 SSE 消费（POST + fetch 流式响应）。
 * 与 `api/cases.ts` 里既有的手写解析相比多做了三件事：支持多行 data、忽略 `:` 注释/心跳行、
 * 直接把 JSON 负载解析成对象，供「AI 优化三栏工作台」这类事件名多、负载是对象的流使用。
 */

export interface SseConsumeOptions {
  /** 中止信号：关闭工作台 / 重新优化时用它断流 */
  signal?: AbortSignal
}

export type SseEventHandler = (name: string, payload: unknown) => void

/** 事件负载：看起来像 JSON 就解析，否则原样返回字符串（如 started / ping 的文本） */
const parsePayload = (raw: string): unknown => {
  const text = raw.trim()
  if (!text) return ''
  if (text.startsWith('{') || text.startsWith('[')) {
    try {
      return JSON.parse(text)
    } catch {
      return text
    }
  }
  return text
}

/**
 * 解析一个完整事件块（块之间以空行分隔）：取 `event:` 名（默认 message）与全部 `data:` 行。
 * 返回 null 表示该块只有心跳 / 注释。
 */
export const parseSseBlock = (block: string): { name: string; data: string } | null => {
  let name = 'message'
  const dataLines: string[] = []
  for (const line of block.split(/\r?\n/)) {
    if (!line || line.startsWith(':')) continue
    const colon = line.indexOf(':')
    const field = colon < 0 ? line : line.slice(0, colon)
    const value = colon < 0 ? '' : line.slice(colon + 1).replace(/^ /, '')
    if (field === 'event') name = value.trim()
    else if (field === 'data') dataLines.push(value)
  }
  if (!dataLines.length) return null
  return { name, data: dataLines.join('\n') }
}

/**
 * POST 一个 SSE 接口并逐事件回调。返回 Promise 在所有事件消费完毕（或收到 error 事件）后 resolve / reject。
 * - HTTP 非 2xx：读 body 文本作为错误信息抛出；
 * - `event: error`：记录文案，流结束后抛错（后端发完 error 就 complete，前端仍要能看到错误）；
 * - AbortError 原样抛给调用方（关闭工作台时的正常中断，不当作失败）。
 */
export async function postSse(
  url: string,
  body: unknown,
  onEvent: SseEventHandler,
  options: SseConsumeOptions = {},
): Promise<void> {
  const response = await fetch(url, {
    method: 'POST',
    credentials: 'include',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify(body),
    signal: options.signal,
  })
  if (!response.ok || !response.body) {
    throw new Error((await response.text()) || `请求失败（HTTP ${response.status}）`)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  const state: { failure: string | null } = { failure: null }

  const flush = (block: string) => {
    const event = parseSseBlock(block)
    if (!event) return
    const payload = parsePayload(event.data)
    if (event.name === 'error') state.failure = typeof payload === 'string' ? payload : 'AI 优化失败'
    onEvent(event.name, payload)
  }

  while (true) {
    const { value, done } = await reader.read()
    buffer += decoder.decode(value || new Uint8Array(), { stream: !done })
    const blocks = buffer.split(/\r?\n\r?\n/)
    buffer = blocks.pop() || ''
    for (const block of blocks) flush(block)
    if (done) break
  }
  if (buffer.trim()) flush(buffer)
  if (state.failure) throw new Error(state.failure)
}
