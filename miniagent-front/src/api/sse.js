/**
 * 浏览器端 SSE 解析（fetch + ReadableStream）。
 *
 * <p>单独抽成纯模块：ChatView 只关心事件回调，解析细节（分块、CRLF、多行 data、
 * 畸形 JSON 降级）可以独立单测，不必挂载整个聊天页面。</p>
 */

export function parseSsePayload(raw) {
  if (!raw) {
    return null
  }

  try {
    return JSON.parse(raw)
  } catch {
    return raw
  }
}

export async function extractResponseError(response) {
  try {
    const buffer = await response.arrayBuffer()
    const text = new TextDecoder('utf-8').decode(buffer).trim()
    if (!text) {
      return `请求失败（HTTP ${response.status}）`
    }

    try {
      const payload = JSON.parse(text)
      if (typeof payload?.message === 'string' && payload.message.trim()) {
        return payload.message.trim()
      }
    } catch {
      // 非 JSON 错误体按纯文本返回
    }

    return text
  } catch {
    return `请求失败（HTTP ${response.status}）`
  }
}

/**
 * 消费 text/event-stream 响应并按事件名分发。
 *
 * @param {Response} response fetch 响应（必须是 text/event-stream）
 * @param {Record<string, Function>} handlers 形如 onMessage/onDone/onError 的回调
 */
export async function consumeStreamResponse(response, handlers) {
  if (!response.body) {
    throw new Error('stream response body is empty')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let eventName = 'message'
  let dataLines = []

  const dispatchEvent = async () => {
    if (!dataLines.length) {
      eventName = 'message'
      return
    }

    const payload = parseSsePayload(dataLines.join('\n'))
    dataLines = []

    switch (eventName) {
      case 'start':
      case 'meta':
      case 'ping':
        handlers.onMeta?.(payload)
        break
      case 'message':
        handlers.onMessage?.(payload)
        break
      case 'clarify':
        handlers.onClarify?.(payload)
        break
      case 'thinking':
      case 'think':
        handlers.onThinking?.(payload)
        break
      case 'references':
        handlers.onReferences?.(payload)
        break
      case 'tool_result':
        handlers.onToolResult?.(payload)
        break
      case 'agent_step':
        handlers.onAgentStep?.(payload)
        break
      case 'agent_plan':
        handlers.onAgentPlan?.(payload)
        break
      case 'approval_required':
        handlers.onApprovalRequired?.(payload)
        break
      case 'run_status':
        handlers.onRunStatus?.(payload)
        break
      case 'steering':
        handlers.onSteering?.(payload)
        break
      case 'tool_calls':
        handlers.onToolCalls?.(payload)
        break
      case 'finish':
        handlers.onFinish?.(payload)
        break
      case 'done':
        handlers.onDone?.(payload)
        break
      case 'error':
        handlers.onError?.(payload)
        break
      default:
        break
    }

    eventName = 'message'
  }

  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) {
        // 有些服务端最后一行不带换行：先把残留 buffer 当作完整行消费，再派发
        if (buffer) {
          if (buffer.startsWith('event:')) {
            eventName = buffer.slice(6).trim()
          } else if (buffer.startsWith('data:')) {
            dataLines.push(buffer.slice(5).trim())
          }
          buffer = ''
        }
        await dispatchEvent()
        break
      }

      buffer += decoder.decode(value, { stream: true })
      const lines = buffer.split(/\r?\n/)
      buffer = lines.pop() || ''

      for (const line of lines) {
        if (!line) {
          await dispatchEvent()
          continue
        }

        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
          continue
        }

        if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).trim())
        }
      }
    }
  } finally {
    // 回调抛错（如 onError）或调用方中途放弃时，必须取消并释放 reader，
    // 否则连接一直挂着、浏览器也不复用该连接
    try {
      await reader.cancel()
    } catch {
      // 已经关闭时 cancel 会抛错，忽略
    }
    reader.releaseLock?.()
  }
}