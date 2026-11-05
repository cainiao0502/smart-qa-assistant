import { chatApi } from '@/api'
import { consumeStreamResponse, extractResponseError } from '@/api/sse'
import { applyAgentPlan, createAssistantMessage, upsertAgentStep } from '@/utils/chatMessage'
import { useToast } from '@/composables/useToast'

const STREAM_CONNECT_TIMEOUT_MS = 30000
const STREAM_IDLE_TIMEOUT_MS = 600000

/**
 * 发送一条消息并消费 SSE 流：会话创建、超时/中断、事件归并、收尾状态。
 *
 * <p>状态由调用方持有并传入；本 composable 只负责流程与协议，便于单测和复用。</p>
 */
export function useChatStream({
  route,
  router,
  question,
  isLoading,
  selectedKbId,
  messages,
  sessionId,
  isSendingFirstMessage,
  streamingMessage,
  activeRunId,
  steeringDraft,
  streamingEngine,
  thinkingTransition,
  resetStreamCache,
  scrollToBottom,
  syncSessionSummary,
  buildChatPayload,
  sortAgentSteps
}) {
  const toast = useToast()
  let currentAbortController = null

  function generateSessionId() {
    return `sess_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`
  }

  function applyRunStatus(message, payload) {
    if (!message || !payload || typeof payload !== 'object') {
      return
    }
    if (payload.runId) {
      message.runId = payload.runId
    }
    if (payload.status) {
      message.runStatus = payload.status
      const normalized = String(payload.status).toUpperCase()
      if (['SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED', 'INTERRUPTED'].includes(normalized)) {
        activeRunId.value = ''
      } else if (payload.runId) {
        activeRunId.value = payload.runId
      }
    }
  }

  function flushStreamDelta() {
    streamingEngine.flush()
    const displayed = streamingEngine.displayedContent.value
    // 停止/超时可能发生在首字之前：此时 displayed 为空，不能覆盖 catch 写入的兜底文案
    if (streamingMessage.value && displayed) {
      streamingMessage.value.content = displayed
    }
  }

  function appendStreamDelta(delta) {
    if (!delta) return
    streamingEngine.appendChunk(delta)
  }

  async function sendMessage() {
    const content = question.value.trim()
    if (!content || isLoading.value || currentAbortController) {
      return
    }

    // 先同步进入发送态：后面有多个 await，若不先置位，连续两次 Enter 会并发启动两条流，
    // 第二条会覆盖 currentAbortController，而第一条的 finally 又会清掉第二条的状态。
    isLoading.value = true
    const abortController = new AbortController()
    currentAbortController = abortController
    const steeringAtStart = steeringDraft.value
    const isNewConversation = !sessionId.value
    let assistantMessage = null
    let streamTimer = 0
    let hasReceivedStreamEvent = false

    const resetStreamTimer = (timeoutMs = STREAM_IDLE_TIMEOUT_MS) => {
      if (streamTimer) {
        window.clearTimeout(streamTimer)
      }
      streamTimer = window.setTimeout(() => {
        abortController.abort(new DOMException('stream-timeout', 'AbortError'))
      }, timeoutMs)
    }

    try {
      if (isNewConversation) {
        isSendingFirstMessage.value = true
        sessionId.value = generateSessionId()
      }

      const payload = buildChatPayload(content)
      question.value = ''
      messages.value.push({
        kbId: selectedKbId.value,
        role: 'user',
        content,
        createdAt: new Date().toISOString(),
        _isNew: true
      })
      syncSessionSummary()

      if (isNewConversation) {
        await router.replace({ path: '/', query: { session: sessionId.value } })
      }
      if (abortController.signal.aborted || currentAbortController !== abortController) {
        return
      }
      await scrollToBottom(true)
      // 停止/切会话可能发生在首字之前：此时不能再往（可能已被清空的）消息数组里塞空气泡。
      if (abortController.signal.aborted || currentAbortController !== abortController) {
        return
      }

      messages.value.push(createAssistantMessage(selectedKbId.value))
      assistantMessage = messages.value[messages.value.length - 1]
      streamingMessage.value = assistantMessage
      resetStreamCache()

      resetStreamTimer(STREAM_CONNECT_TIMEOUT_MS)
      const streamResponse = await chatApi.stream(payload, {
        signal: abortController.signal
      })

      if (!streamResponse.ok) {
        throw new Error(await extractResponseError(streamResponse))
      }

      resetStreamTimer()

      await consumeStreamResponse(streamResponse, {
        onMeta(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          if (streamPayload?.sessionId && !sessionId.value) {
            sessionId.value = streamPayload.sessionId
          }
        },
        onThinking(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          const delta = typeof streamPayload === 'string'
            ? streamPayload
            : (streamPayload?.delta || '')
          if (thinkingTransition.phase.value === 'idle') {
            thinkingTransition.startThinking()
          }
          thinkingTransition.appendThinkingChunk(delta)
        },
        onMessage(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          const delta = typeof streamPayload === 'string'
            ? streamPayload
            : (streamPayload?.delta || '')
          if (thinkingTransition.phase.value === 'thinking') {
            thinkingTransition.transitionToAnswer()
          }
          if (!streamingEngine.isStreaming.value) {
            streamingEngine.start()
          }
          appendStreamDelta(delta)
        },
        onClarify(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          const clarification = typeof streamPayload === 'string'
            ? streamPayload
            : (streamPayload?.clarification || '')
          if (!clarification) return
          assistantMessage.answerMode = 'clarify'
          assistantMessage.clarification = clarification
          if (thinkingTransition.phase.value === 'thinking') {
            thinkingTransition.transitionToAnswer()
          }
          if (!streamingEngine.isStreaming.value) {
            streamingEngine.start()
          }
          appendStreamDelta(clarification)
        },
        onReferences(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          assistantMessage.references = Array.isArray(streamPayload) ? streamPayload : []
        },
        onToolResult(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          if (streamPayload && typeof streamPayload === 'object') {
            assistantMessage.toolCalls = [...assistantMessage.toolCalls, streamPayload]
          }
        },
        onAgentStep(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          upsertAgentStep(assistantMessage, streamPayload, sortAgentSteps)
        },
        onAgentPlan(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          applyAgentPlan(assistantMessage, streamPayload)
        },
        onApprovalRequired(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          // 待确认项挂在消息上由模板渲染成卡片。此刻服务端正阻塞等待结论，
          // 用户点了按钮才会继续——所以这张卡片必须显眼且不可折叠掉。
          assistantMessage.approval = {
            approvalId: streamPayload?.approvalId || '',
            toolName: streamPayload?.toolName || '',
            displayName: streamPayload?.displayName || streamPayload?.toolName || '未知工具',
            source: streamPayload?.source || '',
            riskSummary: streamPayload?.riskSummary || '',
            arguments: streamPayload?.arguments || {},
            timeoutSeconds: Number(streamPayload?.timeoutSeconds) || 0,
            status: 'PENDING'
          }
        },
        onRunStatus(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          applyRunStatus(assistantMessage, streamPayload)
        },
        onSteering(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          if (streamPayload?.message) {
            toast.success('插话已送达，Agent 将在下一轮决策中采纳')
          }
        },
        onToolCalls(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          assistantMessage.toolCalls = Array.isArray(streamPayload) ? streamPayload : []
        },
        onFinish() {
          hasReceivedStreamEvent = true
          resetStreamTimer()
        },
        onDone(streamPayload) {
          hasReceivedStreamEvent = true
          resetStreamTimer()
          if (typeof streamPayload === 'string') {
            return
          }
          if (!assistantMessage.content && streamPayload?.answer) {
            assistantMessage.content = streamPayload.answer
          }
          if (typeof streamPayload?.answerMode === 'string') {
            assistantMessage.answerMode = streamPayload.answerMode
          }
          if (typeof streamPayload?.clarification === 'string') {
            assistantMessage.clarification = streamPayload.clarification
          }
          if (streamPayload?.retrievalConfig) {
            assistantMessage.retrievalConfig = streamPayload.retrievalConfig
          }
          if (streamPayload?.runId) {
            assistantMessage.runId = streamPayload.runId
          }
          if (streamPayload?.runStatus) {
            assistantMessage.runStatus = streamPayload.runStatus
          }
          // 成本与耗时：落库同一份数据，前端直接展示（耗时 / token / 缓存命中）
          if (streamPayload?.usage && typeof streamPayload.usage === 'object') {
            assistantMessage.usage = streamPayload.usage
          }
          if (Array.isArray(streamPayload?.agentPlan)) {
            assistantMessage.agentPlan = streamPayload.agentPlan
          }
          if (typeof streamPayload?.currentActionKey === 'string') {
            assistantMessage.currentActionKey = streamPayload.currentActionKey
          }
          if (Array.isArray(streamPayload?.completedTaskKeys)) {
            assistantMessage.completedTaskKeys = streamPayload.completedTaskKeys
              .filter((item) => typeof item === 'string' && item)
          }
          if (Array.isArray(streamPayload?.references)) {
            assistantMessage.references = streamPayload.references
          }
          if (Array.isArray(streamPayload?.toolCalls)) {
            assistantMessage.toolCalls = streamPayload.toolCalls
          }
          if (Array.isArray(streamPayload?.agentSteps)) {
            assistantMessage.agentSteps = sortAgentSteps(streamPayload.agentSteps)
          }
        },
        onError(streamPayload) {
          throw new Error(streamPayload?.message || 'stream generation failed')
        }
      })

      if (currentAbortController === abortController) {
        flushStreamDelta()
      }

      if (!assistantMessage.content.trim()) {
        throw new Error('模型暂时没有返回有效回答，请稍后重试')
      }

      syncSessionSummary()
    } catch (error) {
      // 已被新一次发送/切会话取代的旧流不再写消息、不再弹错误。
      if (currentAbortController !== abortController) {
        return
      }
      const isAbortError = error?.name === 'AbortError' || error?.message === 'stream-timeout'
      const isUserStopped = error?.message === 'user-stop'
      const fallbackMessage = isAbortError
        ? (hasReceivedStreamEvent
            ? '回答生成中断了，已保留当前已返回的内容。你可以继续追问，或重新发送一次。'
            : '回答等待超时了，当前没有收到模型返回内容。请稍后重试，或检查后端日志。')
        : (error?.message || '获取回答失败')
      if (assistantMessage) {
        assistantMessage.content = assistantMessage.content
          || (isUserStopped ? '已停止生成。你可以继续补充问题，或重新发送一次。' : fallbackMessage)
        // 流在终态之前中断：runStatus 仍停留在初始化时的 RUNNING，
        // 消息下方会一直显示「正在执行」。这里必须落成终态。
        if (!assistantMessage.runStatus || assistantMessage.runStatus === 'RUNNING') {
          assistantMessage.runStatus = isUserStopped ? 'CANCELLED' : 'FAILED'
        }
      }
      if (isUserStopped) {
        toast.success('已停止生成')
      } else {
        toast.error(isAbortError ? '流式回答超时，已停止等待' : (error.message || '获取回答失败'))
      }
    } finally {
      const ownsStream = currentAbortController === abortController
      if (streamTimer) {
        window.clearTimeout(streamTimer)
      }
      if (ownsStream) {
        flushStreamDelta()
        const displayed = streamingEngine.displayedContent.value
        if (streamingMessage.value && displayed) {
          streamingMessage.value.content = displayed
        }
        streamingEngine.reset()
        thinkingTransition.reset()
        currentAbortController = null
        isLoading.value = false
        isSendingFirstMessage.value = false
        streamingMessage.value = null
        activeRunId.value = ''
        if (steeringDraft.value === steeringAtStart) {
          steeringDraft.value = ''
        }
      }
      if (ownsStream) {
        await scrollToBottom()
      }
    }
  }

  function stopGenerating() {
    currentAbortController?.abort(new DOMException('user-stop', 'AbortError'))
  }

  return {
    sendMessage,
    stopGenerating
  }
}