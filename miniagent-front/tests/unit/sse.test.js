import { describe, expect, it, vi } from 'vitest'
import { consumeStreamResponse, extractResponseError, parseSsePayload } from '@/api/sse'

function streamResponse(chunks) {
  const encoder = new TextEncoder()
  return {
    body: new ReadableStream({
      start(controller) {
        chunks.forEach((chunk) => controller.enqueue(encoder.encode(chunk)))
        controller.close()
      }
    })
  }
}

describe('parseSsePayload', () => {
  it('解析 JSON，失败时降级为原始字符串', () => {
    expect(parseSsePayload('{"a":1}')).toEqual({ a: 1 })
    expect(parseSsePayload('plain')).toBe('plain')
    expect(parseSsePayload('')).toBeNull()
  })
})

describe('consumeStreamResponse', () => {
  it('按 event 分发，并在空行后重置为 message', async () => {
    const handlers = {
      onThinking: vi.fn(),
      onMessage: vi.fn(),
      onDone: vi.fn()
    }
    const response = streamResponse([
      'event: thinking\r\ndata: {"delta":"想"}\r\n\r\n',
      'event: message\ndata: {"delta":"你"}\n\n',
      'data: {"delta":"好"}\n\n',
      'event: done\ndata: {"answer":"你好"}\n\n'
    ])

    await consumeStreamResponse(response, handlers)

    expect(handlers.onThinking).toHaveBeenCalledWith({ delta: '想' })
    expect(handlers.onMessage).toHaveBeenNthCalledWith(1, { delta: '你' })
    expect(handlers.onMessage).toHaveBeenNthCalledWith(2, { delta: '好' })
    expect(handlers.onDone).toHaveBeenCalledWith({ answer: '你好' })
  })

  it('跨 chunk 拼接、多行 data 与结尾无空行都能处理', async () => {
    const handlers = {
      onMessage: vi.fn(),
      onDone: vi.fn()
    }
    const response = streamResponse([
      'data: {"delta":"he',
      'llo"}\n\n',
      'event: done\ndata: line1\ndata: line2'
    ])

    await consumeStreamResponse(response, handlers)

    expect(handlers.onMessage).toHaveBeenCalledWith({ delta: 'hello' })
    expect(handlers.onDone).toHaveBeenCalledWith('line1\nline2')
  })

  it('未知 event 不触发任何回调；error 事件分发到 onError', async () => {
    const handlers = {
      onMessage: vi.fn(),
      onError: vi.fn()
    }
    const response = streamResponse([
      'event: unknown\ndata: {"x":1}\n\n',
      'event: error\ndata: {"message":"boom"}\n\n'
    ])

    await consumeStreamResponse(response, handlers)

    expect(handlers.onMessage).not.toHaveBeenCalled()
    expect(handlers.onError).toHaveBeenCalledWith({ message: 'boom' })
  })

  it('空 body 抛错', async () => {
    await expect(consumeStreamResponse({ body: null }, {})).rejects.toThrow('stream response body is empty')
  })
})

describe('extractResponseError', () => {
  it('优先取 JSON 错误体的 message', async () => {
    const response = new Response(JSON.stringify({ message: 'too long' }), { status: 400 })
    await expect(extractResponseError(response)).resolves.toBe('too long')
  })

  it('非 JSON 返回纯文本；空体回退 HTTP 状态', async () => {
    const textResponse = new Response('upstream failed', { status: 502 })
    await expect(extractResponseError(textResponse)).resolves.toBe('upstream failed')

    const emptyResponse = new Response('', { status: 503 })
    await expect(extractResponseError(emptyResponse)).resolves.toBe('请求失败（HTTP 503）')
  })
})