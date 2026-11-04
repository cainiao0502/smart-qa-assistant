import { ElMessage } from 'element-plus'
import { chatApi } from '@/api'
import { consumeStreamResponse, extractResponseError } from '@/api/sse'
import { applyAgentPlan, createAssistantMessage, upsertAgentStep } from '@/utils/chatMessage'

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
    if (streamingMessage.value) {
      streamingMessage.value.content = streamingEngine.displayedContent.value
    }
  }

  function appendStreamDelta(delta) {
    if (!delta) return
    streamingEngine.appendChunk(delta)
  }

  async function sendMessage() {
    if (!question.value.trim() || isLoading.value) {
      return
    }

    const isNewConversation = !sessionId.value
    if (isNewConversation) {
      isSendingFirstMessage.value = true
      sessionId.value = generateSessionId()
      await router.replace({ path: '/', query: { session: sessionId.value } })
    }

    const content = question.value.trim()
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
    await scrollToBottom(true)

    messages.value.push(createAssistantMessage(selectedKbId.value))
    const assistantMessage = messages.value[messages.value.length - 1]
    streamingMessage.value = assistantMessage
    resetStreamCache()
    isLoading.value = true
    const abortController = new AbortController()
    currentAbortController = abortController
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
      resetStreamTimer(STREAM_CONNECT_TIMEOUT_MS)
      const streamResponse = await chatApi.stream(payload, {
        signal: abortController.signal
      })

      if (!streamResponse.ok) {
        throw new Error(await extractResponseError(streamResponse))
      }

      hasReceivedStreamEvent = true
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
            ElMessage.success('插话已送达，Agent 将在下一轮决策中采纳')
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

      flushStreamDelta()

      if (!assistantMessage.content.trim()) {
        throw new Error('模型暂时没有返回有效回答，请稍后重试')
      }

      syncSessionSummary()
    } catch (error) {
      const isAbortError = error?.name === 'AbortError' || error?.message === 'stream-timeout'
      const isUserStopped = error?.message === 'user-stop'
      const fallbackMessage = hasReceivedStreamEvent
        ? '回答生成中断了，已保留当前已返回的内容。你可以继续追问，或重新发送一次。'
        : '回答等待超时了，当前没有收到模型返回内容。请稍后重试，或检查后端日志。'
      assistantMessage.content = assistantMessage.content
        || (isUserStopped ? '已停止生成。你可以继续补充问题，或重新发送一次。' : fallbackMessage)
      if (isUserStopped) {
        ElMessage.success('已停止生成')
      } else {
        ElMessage.error(isAbortError ? '流式回答超时，已停止等待' : (error.message || '获取回答失败'))
      }
    } finally {
      flushStreamDelta()
      if (streamingMessage.value) {
        streamingMessage.value.content = streamingEngine.displayedContent.value
      }
      streamingEngine.reset()
      thinkingTransition.reset()
      if (streamTimer) {
        window.clearTimeout(streamTimer)
      }
      currentAbortController = null
      isLoading.value = false
      isSendingFirstMessage.value = false
      streamingMessage.value = null
      activeRunId.value = ''
      steeringDraft.value = ''
      await scrollToBottom()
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