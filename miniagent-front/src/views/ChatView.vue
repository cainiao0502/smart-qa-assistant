<template>
  <section class="chat-page">
    <div class="chat-shell glass-panel">
      <header class="chat-toolbar">
        <div class="toolbar-left">
          <span class="toolbar-title">
            <span class="chip-dot"></span>
            智能问答
          </span>
          <span class="toolbar-desc">{{ toolbarDescription }}</span>
        </div>

        <div class="chat-header-actions">

          <el-select
            v-model="selectedKbModel"
            class="kb-select"
            placeholder="通用助手（不使用知识库）"
            clearable
          >
            <el-option
              label="通用助手（不使用知识库）"
              :value="NO_KB"
            />
            <el-option
              v-for="kb in knowledgeBases"
              :key="kb.id"
              :label="kb.name"
              :value="kb.id"
            />
          </el-select>

          <el-button plain class="ghost-btn" @click="toggleRetrievalSettings">
            <el-icon><Operation /></el-icon>
            {{ isKnowledgeBaseMode ? '检索设置' : '对话设置' }}
          </el-button>

          <el-button plain class="ghost-btn" @click="resetConversation">
            <el-icon><Plus /></el-icon>
            新对话
          </el-button>
        </div>
      </header>

      <Transition name="retrieval-expand">
      <RetrievalSettings
        v-if="showRetrievalSettings"
        :visible="showRetrievalSettings"
        :retrieval-options="retrievalOptions"
        @update:retrieval-options="retrievalOptions = $event"
        v-model:selected-skill-names="selectedSkillNames"
        :available-skills="availableSkills"
        :available-documents="availableDocuments"
        :is-knowledge-base-mode="isKnowledgeBaseMode"
        :selected-kb-id="selectedKbId"
        @reset="resetRetrievalOptions"
      />
      </Transition>

      <main ref="messagesContainer" class="chat-main">
        <ChatEmptyState
          v-if="!messages.length && !isLoading"
          :prompts="exampleQuestions"
          @select="useExample"
        />

        <section v-else class="message-list">
          <template v-for="(message, index) in messages" :key="`${message?.role || 'unknown'}-${index}-${message?.createdAt || ''}`">
            <ChatMessageItem
              v-if="shouldRenderMessage(message)"
              :message="message"
              :is-streaming="isStreamingMessage(message)"
              :thinking-content="thinkingContent"
              :thinking-transition="thinkingTransition"
              :format-date-time="formatDateTime"
              :render-markdown="renderMarkdown"
              :render-stream-markdown="renderStreamMarkdown"
              :feedback-rating="feedbackRating"
              @open-run="openRunDetail"
              @copy="copyMessage"
              @feedback="submitFeedback"
              @approval="submitApproval"
            />
          </template>

          <ChatLoadingMessage v-if="isLoading && !streamingMessageHasContent" />

          <div ref="messagesEndRef" class="messages-end-anchor" aria-hidden="true"></div>
        </section>

        <button
          v-if="showScrollToBottom"
          type="button"
          class="scroll-to-latest-btn"
          @click="scrollToBottom(true)"
        >
          回到底部
        </button>
      </main>

      <SteeringBar
        :visible="isLoading && Boolean(activeRunId)"
        v-model="steeringDraft"
        :sending="steeringSending"
        @send="sendSteering"
      />

      <ChatInput
        :question="question"
        @update:question="question = $event"
        :is-loading="isLoading"
        :is-knowledge-base-mode="isKnowledgeBaseMode"
        :current-knowledge-base-name="currentKnowledgeBaseName"
        :selected-skill-names="selectedSkillNames"
        :selected-executable-skill-count="selectedExecutableSkillCount"
        :retrieval-options="retrievalOptions"
        :session-id="sessionId"
        @send="sendMessage"
        @stop="stopGenerating"
      />
    </div>

    <RunDetailDialog
      v-model:visible="runDetailDialogVisible"
      :loading="runDetailLoading"
      :resuming="runDetailResuming"
      :detail="runDetail"
      @resume="resumeRunFromDetail"
    />
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { chatApi, docApi, kbApi, skillApi } from '@/api'
import { consumeStreamResponse, extractResponseError } from '@/api/sse'
import RunDetailDialog from '@/components/RunDetailDialog.vue'
import RetrievalSettings from '@/components/RetrievalSettings.vue'
import ChatInput from '@/components/ChatInput.vue'
import ChatEmptyState from '@/components/chat/ChatEmptyState.vue'
import ChatLoadingMessage from '@/components/chat/ChatLoadingMessage.vue'
import ChatMessageItem from '@/components/chat/ChatMessageItem.vue'
import SteeringBar from '@/components/chat/SteeringBar.vue'
import { useExecutionTasks } from '@/composables/useExecutionTasks'
import { useMarkdownRenderer } from '@/composables/useMarkdownRenderer'
import { useStreamingEngine } from '@/composables/useStreamingEngine'
import { useIncrementalMarkdown } from '@/composables/useIncrementalMarkdown'
import { useSmoothScroller } from '@/composables/useSmoothScroller'
import { useThinkingTransition } from '@/composables/useThinkingTransition'
import { removeRecentSession, upsertRecentSession } from '@/utils/chatSessions'
import {
  applyAgentPlan,
  approvalStatusText,
  createAssistantMessage,
  extractSessionPreview,
  extractSessionTitle,
  formatApprovalArgs,
  hasAgentSteps,
  hasApprovalArgs,
  hasReferenceSource,
  hasToolCalls,
  normalizeMessage
} from '@/utils/chatMessage'
import {
  CopyDocument,
  Operation,
  Plus,
  User
} from '@element-plus/icons-vue'

// el-option 的 value 不允许 null（Element Plus 会告警）；用哨兵值映射回 null
const NO_KB = '__none__'

const DEFAULT_RETRIEVAL_OPTIONS = () => ({
  topK: 4,
  scoreThreshold: 0.6,
  documentIds: [],
  fileTypes: [],
  documentNameKeyword: ''
})

const route = useRoute()
const router = useRouter()

const question = ref('')
const isLoading = ref(false)
const selectedKbId = ref(null)
const selectedSkillNames = ref([])
const availableSkills = ref([])
const knowledgeBases = ref([])
const availableDocuments = ref([])
const messages = ref([])
// runId -> 1 / -1：回答反馈的本地状态，刷新后从后端回填
const feedbackByRunId = ref({})
const sessionId = ref('')
const messagesContainer = ref(null)
const messagesEndRef = ref(null)
const isSendingFirstMessage = ref(false)
const streamingMessage = ref(null)
const currentAbortController = ref(null)
const showRetrievalSettings = ref(false)
const retrievalOptions = ref(DEFAULT_RETRIEVAL_OPTIONS())
const runDetailDialogVisible = ref(false)
const runDetailLoading = ref(false)
const runDetailResuming = ref(false)
const runDetail = ref(null)
const activeRunId = ref('')
const steeringDraft = ref('')
const steeringSending = ref(false)

const {
  buildExecutionTasks,
  getExecutionProgressMeta,
  formatRunUsage,
  getCurrentExecutionTask,
  isCurrentExecutionTask,
  getExecutionOrphanTools,
  isExecutionPanelExpanded,
  toggleExecutionPanel,
  isTaskRawStepsExpanded,
  toggleTaskRawSteps,
  getToolStatusClass,
  formatToolStatus,
  formatToolArguments,
  formatToolHeadline,
  formatToolSubtitle,
  formatAgentStepLabel,
  shortRunId,
  sortAgentSteps
} = useExecutionTasks()

const STREAM_CONNECT_TIMEOUT_MS = 30000
const STREAM_IDLE_TIMEOUT_MS = 600000
const SESSION_SYNC_DELAY_MS = 180

const fileTypeOptions = ['pdf', 'txt', 'md', 'doc', 'docx']

const exampleQuestions = [
  { title: '快速开始', text: '这个知识库能帮我解决哪些典型问题？' },
  { title: '文档梳理', text: '帮我总结和部署相关的关键文档内容。' },
  { title: '使用帮助', text: '如果我要上传新文档，完整流程应该怎么走？' }
]

const selectedKbModel = computed({
  get: () => selectedKbId.value ?? NO_KB,
  set: (value) => {
    selectedKbId.value = (!value || value === NO_KB) ? null : value
  }
})

const currentKnowledgeBaseName = computed(() => {
  return knowledgeBases.value.find((item) => item.id === selectedKbId.value)?.name || '通用助手'
})
const isKnowledgeBaseMode = computed(() => selectedKbId.value !== null && selectedKbId.value !== undefined)
const toolbarDescription = computed(() => {
  if (isKnowledgeBaseMode.value) {
    return '基于知识库检索结果生成回答'
  }
  return '通用助手 · 快速对话模式'
})

const executableSkillCount = computed(() => {
  return availableSkills.value.filter((item) => item.executable).length
})

const selectedExecutableSkillCount = computed(() => {
  const selected = new Set(selectedSkillNames.value)
  return availableSkills.value.filter((item) => item.executable && selected.has(item.name)).length
})

const streamingMessageHasContent = computed(() => Boolean(streamingMessage.value?.content))

const {
  initializeMarkdownRenderer,
  renderMarkdown,
  renderStreamMarkdown,
  resetStreamCache
} = useMarkdownRenderer()

// Streaming engine composables
const streamingEngine = useStreamingEngine({ normalSpeed: 2, fastSpeed: 7, fastThreshold: 100, latencyThreshold: 200 })
const incrementalMd = useIncrementalMarkdown()
const smoothScroller = useSmoothScroller()
const thinkingTransition = useThinkingTransition()

// Expose smooth scroller state for template
const autoScrollEnabled = smoothScroller.autoScrollEnabled
const showScrollToBottom = smoothScroller.showScrollToBottom

let sessionSyncTimer = 0
let scrollStateFrame = 0

function generateSessionId() {
  return `sess_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`
}

function upsertAgentStep(message, stepPayload) {
  if (!message || !stepPayload || typeof stepPayload !== 'object') {
    return
  }

  const normalizedStep = {
    ...stepPayload,
    stepIndex: stepPayload.stepIndex ?? ((message.agentSteps?.length || 0) + 1)
  }
  const nextSteps = Array.isArray(message.agentSteps) ? [...message.agentSteps] : []
  const existingIndex = nextSteps.findIndex((item) => (item?.stepIndex ?? -1) === normalizedStep.stepIndex)

  if (existingIndex >= 0) {
    nextSteps[existingIndex] = {
      ...nextSteps[existingIndex],
      ...normalizedStep
    }
  } else {
    nextSteps.push(normalizedStep)
  }

  message.agentSteps = sortAgentSteps(nextSteps)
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

/**
 * 提交一次工具审批决定。
 *
 * 失败时不把状态留在 SUBMITTING，否则按钮会永久失效；回到 PENDING 让用户可以重试。
 */
async function submitApproval(message, approved) {
  const approval = message?.approval
  if (!approval || !approval.approvalId || approval.status === 'SUBMITTING') {
    return
  }
  if (approval.status !== 'PENDING' && approval.status !== 'FAILED') {
    return
  }
  approval.status = 'SUBMITTING'
  try {
    await chatApi.decideApproval(approval.approvalId, approved)
    approval.status = approved ? 'APPROVED' : 'REJECTED'
  } catch (error) {
    approval.status = 'FAILED'
    approval.errorMessage = error?.message || '提交失败，请重试'
  }
}

function shouldRenderMessage(message) {
  if (!message || !message.role) {
    return false
  }
  if (message.role !== 'assistant') {
    return true
  }
  return Boolean(
    message.content
    || hasReferenceSource(message)
    || hasToolCalls(message)
    || (Array.isArray(message.agentPlan) && message.agentPlan.length > 0)
    || hasAgentSteps(message)
    || message !== streamingMessage.value
  )
}

function isStreamingMessage(message) {
  return Boolean(streamingMessage.value && message === streamingMessage.value)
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

function syncSessionSummary() {
  if (!sessionId.value || !messages.value.length) {
    return
  }
  if (sessionSyncTimer) {
    window.clearTimeout(sessionSyncTimer)
  }
  sessionSyncTimer = window.setTimeout(() => {
    upsertRecentSession({
      id: sessionId.value,
      title: extractSessionTitle(messages.value),
      preview: extractSessionPreview(messages.value),
      kbId: selectedKbId.value,
      kbName: currentKnowledgeBaseName.value,
      updatedAt: new Date().toISOString()
    })
    sessionSyncTimer = 0
  }, SESSION_SYNC_DELAY_MS)
}

function flushSessionSummary() {
  if (sessionSyncTimer) {
    window.clearTimeout(sessionSyncTimer)
    sessionSyncTimer = 0
  }
  if (!sessionId.value || !messages.value.length) {
    return
  }
  upsertRecentSession({
    id: sessionId.value,
    title: extractSessionTitle(messages.value),
    preview: extractSessionPreview(messages.value),
    kbId: selectedKbId.value,
    kbName: currentKnowledgeBaseName.value,
    updatedAt: new Date().toISOString()
  })
}

async function fetchKnowledgeBases() {
  try {
    const response = await kbApi.list()
    knowledgeBases.value = response.data || []
  } catch {
    knowledgeBases.value = []
  }
}

async function fetchSkills() {
  try {
    // 走用户端目录接口：/api/skills 是管理端接口，普通用户拿 403（曾因此静默拿到空列表）
    const response = await skillApi.listAvailable()
    availableSkills.value = response.data || []
    const validSkills = new Set(availableSkills.value.map((item) => item.name))
    selectedSkillNames.value = selectedSkillNames.value.filter((name) => validSkills.has(name))
  } catch (error) {
    availableSkills.value = []
    console.warn('[ChatView] 加载技能目录失败，本次将不展示可选 skill', error)
  }
}

async function fetchDocuments(kbId) {
  if (!kbId) {
    availableDocuments.value = []
    retrievalOptions.value.documentIds = []
    return
  }

  const response = await docApi.list(kbId)
  const documents = response.data || []
  availableDocuments.value = documents

  const validDocIds = new Set(documents.map((item) => item.id))
  retrievalOptions.value.documentIds = retrievalOptions.value.documentIds.filter((id) => validDocIds.has(id))
}

async function loadSessionMessages(targetSessionId) {
  if (!targetSessionId) {
    messages.value = []
    sessionId.value = ''
    return
  }

  const response = await chatApi.getMessages(targetSessionId)
  const historyMessages = (response.data || []).map(normalizeMessage)
  messages.value = historyMessages
  sessionId.value = targetSessionId
  feedbackByRunId.value = {}
  loadFeedbackForMessages(historyMessages)

  const matchedKbId = response.data?.[0]?.kbId
  selectedKbId.value = matchedKbId ?? null

  syncSessionSummary()
  await scrollToBottom(true)
}

async function initializeSessionFromRoute() {
  const routeSessionId = typeof route.query.session === 'string' ? route.query.session : ''

  if (routeSessionId) {
    try {
      await loadSessionMessages(routeSessionId)
      return
    } catch (error) {
      ElMessage.error(error.message || '恢复历史会话失败')
      removeRecentSession(routeSessionId)
    }
  }

  sessionId.value = ''
  messages.value = []
  selectedKbId.value = null
}

const thinkingContent = thinkingTransition.thinkingContent

async function openRunDetail(message) {
  if (!message?.runId) {
    return
  }

  await router.replace({
    path: '/',
    query: {
      ...route.query,
      session: sessionId.value || route.query.session,
      run: message.runId
    }
  })
}

async function openRunDetailById(runId) {
  if (!runId) {
    return
  }

  runDetailDialogVisible.value = true
  runDetailLoading.value = true
  runDetail.value = null

  try {
    const response = await chatApi.getRunDetail(runId)
    runDetail.value = response.data || null
  } catch (error) {
    ElMessage.error(error.message || '加载运行详情失败')
    runDetailDialogVisible.value = false
  } finally {
    runDetailLoading.value = false
  }
}

// 从 checkpoint 继续被中断的运行：恢复是同步接口，返回时最终回答已生成并落库。
async function resumeRunFromDetail(runId) {
  if (!runId || runDetailResuming.value) {
    return
  }

  runDetailResuming.value = true
  try {
    const response = await chatApi.resumeRun(runId)
    if (response?.data?.answer) {
      ElMessage.success('运行已恢复')
    }
    if (sessionId.value) {
      await loadSessionMessages(sessionId.value)
    }
    await openRunDetailById(runId)
  } catch (error) {
    ElMessage.error(error.message || '恢复运行失败')
  } finally {
    runDetailResuming.value = false
  }
}

function buildChatPayload(content) {
  const hasKnowledgeBase = isKnowledgeBaseMode.value
  const documentIds = hasKnowledgeBase && retrievalOptions.value.documentIds.length ? retrievalOptions.value.documentIds : null
  const fileTypes = hasKnowledgeBase && retrievalOptions.value.fileTypes.length ? retrievalOptions.value.fileTypes : null

  return {
    kbId: selectedKbId.value,
    sessionId: sessionId.value,
    question: content,
    topK: hasKnowledgeBase ? retrievalOptions.value.topK : null,
    scoreThreshold: hasKnowledgeBase ? Number(retrievalOptions.value.scoreThreshold.toFixed(2)) : null,
    documentIds,
    fileTypes,
    documentNameKeyword: hasKnowledgeBase ? (retrievalOptions.value.documentNameKeyword.trim() || null) : null,
    skillNames: selectedSkillNames.value.length ? selectedSkillNames.value : null,
    agentEnabled: false
  }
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
  currentAbortController.value = abortController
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
        // Transition from thinking to answering on first message chunk
        if (thinkingTransition.phase.value === 'thinking') {
          thinkingTransition.transitionToAnswer()
        }
        // Start streaming engine if not already started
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
        upsertAgentStep(assistantMessage, streamPayload)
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
          assistantMessage.completedTaskKeys = streamPayload.completedTaskKeys.filter((item) => typeof item === 'string' && item)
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
    assistantMessage.content = assistantMessage.content || (isUserStopped ? '已停止生成。你可以继续补充问题，或重新发送一次。' : fallbackMessage)
    if (isUserStopped) {
      ElMessage.success('已停止生成')
    } else {
      ElMessage.error(isAbortError ? '流式回答超时，已停止等待' : (error.message || '获取回答失败'))
    }
  } finally {
    // Flush streaming engine and finalize
    flushStreamDelta()
    if (streamingMessage.value) {
      streamingMessage.value.content = streamingEngine.displayedContent.value
    }
    streamingEngine.reset()
    thinkingTransition.reset()
    if (streamTimer) {
      window.clearTimeout(streamTimer)
    }
    currentAbortController.value = null
    isLoading.value = false
    isSendingFirstMessage.value = false
    streamingMessage.value = null
    activeRunId.value = ''
    steeringDraft.value = ''
    await scrollToBottom()
  }
}

function toggleRetrievalSettings() {
  showRetrievalSettings.value = !showRetrievalSettings.value
}

function resetRetrievalOptions() {
  retrievalOptions.value = DEFAULT_RETRIEVAL_OPTIONS()
  selectedSkillNames.value = []
}

function useExample(text) {
  question.value = text
}

async function resetConversation() {
  stopGenerating()
  messages.value = []
  question.value = ''
  sessionId.value = ''
  selectedKbId.value = null
  await router.replace({ path: '/' })
}

function stopGenerating() {
  currentAbortController.value?.abort(new DOMException('user-stop', 'AbortError'))
}

// 运行中插话：只投递到服务端队列，由下一轮 Planner 决策前统一采纳
async function sendSteering() {
  const message = steeringDraft.value.trim()
  if (!message || !activeRunId.value || steeringSending.value) {
    return
  }
  steeringSending.value = true
  try {
    await chatApi.steerRun(activeRunId.value, message)
    steeringDraft.value = ''
  } catch (error) {
    ElMessage.error(error.message || '插话失败')
  } finally {
    steeringSending.value = false
  }
}

async function scrollToBottom(force = false) {
  await nextTick()
  if (force) {
    smoothScroller.scrollToBottom()
  } else {
    smoothScroller.onContentUpdated()
  }
}

async function copyMessage(content) {
  await navigator.clipboard.writeText(content)
  ElMessage.success('已复制到剪贴板')
}

function feedbackRating(message) {
  return feedbackByRunId.value[message?.runId] || 0
}

async function submitFeedback(message, rating) {
  if (!message?.runId) return
  const runId = message.runId
  const previous = feedbackByRunId.value[runId] || 0
  feedbackByRunId.value = { ...feedbackByRunId.value, [runId]: rating }
  try {
    await chatApi.submitFeedback(runId, {
      rating,
      reasonCodes: rating === 1 ? ['helpful'] : ['not_helpful']
    })
    ElMessage.success(rating === 1 ? '感谢反馈' : '已记录，我们会改进')
  } catch (error) {
    feedbackByRunId.value = { ...feedbackByRunId.value, [runId]: previous }
    ElMessage.error(error.message || '反馈提交失败')
  }
}

async function loadFeedbackForMessages(list) {
  const runIds = [...new Set((list || [])
    .filter(message => message.role === 'assistant' && message.runId)
    .map(message => message.runId))]
  if (!runIds.length) return
  const next = { ...feedbackByRunId.value }
  await Promise.all(runIds.map(async runId => {
    try {
      const response = await chatApi.getFeedback(runId)
      if (response.data?.rating) next[runId] = response.data.rating
    } catch {
      // 反馈查询失败不影响聊天主链路
    }
  }))
  feedbackByRunId.value = next
}

function formatDateTime(value) {
  return new Date(value).toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

watch(
  () => route.query.session,
  async (value, oldValue) => {
    if (value === oldValue) return
    if (isSendingFirstMessage.value && value === sessionId.value) return
    if (value === sessionId.value && (messages.value.length || isLoading.value)) return
    await initializeSessionFromRoute()
  }
)

watch(
  () => route.query.run,
  async (value, oldValue) => {
    if (value === oldValue) return
    if (typeof value === 'string' && value) {
      await openRunDetailById(value)
      return
    }
    runDetailDialogVisible.value = false
    runDetail.value = null
  }
)

watch(
  () => runDetailDialogVisible.value,
  async (visible) => {
    if (visible) return
    if (route.query.run) {
      const nextQuery = { ...route.query }
      delete nextQuery.run
      await router.replace({ path: '/', query: nextQuery })
    }
  }
)

watch(
  () => selectedKbId.value,
  async (kbId, oldKbId) => {
    if (kbId === oldKbId) {
      return
    }

    try {
      await fetchDocuments(kbId)
    } catch (error) {
      availableDocuments.value = []
      retrievalOptions.value.documentIds = []
      ElMessage.error(error.message || '加载文档列表失败')
    }

    if (messages.value.length) {
      syncSessionSummary()
    }
  },
  { immediate: true }
)

watch(
  () => [messages.value.length, isLoading.value],
  async () => {
    await scrollToBottom()
  },
  { flush: 'post' }
)

// Single watcher: sync stream content + trigger scroll together.
// Merging avoids a second reactive trigger — previously the content write
// fired a separate watcher just to call onContentUpdated, which already
// throttles internally (100ms).
watch(
  () => streamingEngine.displayedContent.value,
  (newContent) => {
    if (!streamingMessage.value || !newContent) {
      return
    }
    streamingMessage.value.content = newContent
    smoothScroller.onContentUpdated()
  },
  { flush: 'post' }
)

onMounted(async () => {
  // Bind smooth scroller to messages container
  if (messagesContainer.value) {
    smoothScroller.bindContainer(messagesContainer.value)
  }
  try {
    initializeMarkdownRenderer().catch(() => {
      ElMessage.warning('Markdown 渲染组件加载稍慢，已先使用轻量预览')
    })
    await fetchKnowledgeBases()
    await fetchSkills()
    await initializeSessionFromRoute()
    if (typeof route.query.run === 'string' && route.query.run) {
      await openRunDetailById(route.query.run)
    }
  } catch (error) {
    ElMessage.error(error.message || '初始化聊天页面失败')
  }
})

onBeforeUnmount(() => {
  smoothScroller.unbind()
  if (scrollStateFrame) {
    window.cancelAnimationFrame(scrollStateFrame)
  }
  flushSessionSummary()
  stopGenerating()
})
</script>

<style src="../assets/chat-view.css"></style>
