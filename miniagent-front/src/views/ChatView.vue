<template>
  <section class="chat-page">
    <ChatHeader
      :title="headerTitle"
      @new-chat="startNewChat"
    />

    <MessageList
      ref="messageListRef"
      :messages="messages"
      :streaming-message="streamingMessage"
      :streaming-has-content="streamingMessageHasContent"
      :is-loading="isLoading"
      :thinking-content="thinkingContent"
      :thinking-transition="thinkingTransition"
      :format-date-time="formatDateTime"
      :render-markdown="renderMarkdown"
      :render-stream-markdown="renderStreamMarkdown"
      :feedback-rating="feedbackRating"
      :prompts="exampleQuestions"
      @open-run="openRunDetail"
      @open-sources="openRunDetail($event, 'sources')"
      @open-reference="openReferenceSource"
      @copy="copyMessage"
      @feedback="submitFeedback"
      @approval="submitApproval"
      @select-prompt="useExample"
    />

    <div class="chat-footer">
      <Composer
        ref="composerRef"
        v-model:question="question"
        :is-loading="isLoading"
        :is-session-loading="isSessionLoading"
        :is-knowledge-base-mode="isKnowledgeBaseMode"
        :kb-name="currentKnowledgeBaseName"
        :context-summary="contextSummary"
        :steering="steeringDraft"
        :steering-sending="steeringSending"
        :steering-visible="isLoading && Boolean(activeRunId)"
        @update:steering="steeringDraft = $event"
        @send="handleSend"
        @send-steering="sendSteering"
        @stop="stopGenerating"
        @open-context="contextOpen = true"
      />
    </div>

    <ContextDrawer
      v-model="contextOpen"
      :knowledge-bases="knowledgeBases"
      :selected-kb-id="selectedKbId"
      :selected-kb-ids="selectedKbIds"
      :retrieval-options="retrievalOptions"
      :selected-skill-names="selectedSkillNames"
      :available-skills="availableSkills"
      :available-documents="availableDocuments"
      :is-knowledge-base-mode="isKnowledgeBaseMode"
      @update:selected-kb-id="selectedKbId = $event"
      @update:selected-kb-ids="selectedKbIds = $event"
      @update:retrieval-options="retrievalOptions = $event"
      @update:selected-skill-names="selectedSkillNames = $event"
      @reset="resetRetrievalOptions"
    />

    <RunInspectorDrawer
      v-model="runInspectorOpen"
      :loading="runDetailLoading"
      :resuming="runDetailResuming"
      :detail="runDetail"
      :references="inspectorMessage?.references || []"
      :retrieval-config="inspectorMessage?.retrievalConfig || null"
      :initial-tab="inspectorInitialTab"
      @resume="resumeRunFromDetail"
      @open-source="openReferenceSource"
    />

    <DocumentDetailDrawer
      v-model="refDocOpen"
      :doc-id="refDocId"
      :kb-name="refDocKbName"
      :initial-tab="refDocTab"
      :initial-page="refDocPage"
      :highlight-chunk-index="refDocChunkIndex"
    />
  </section>
</template>

<script setup>
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { chatApi } from '@/api'
import { useToast } from '@/composables/useToast'
import ChatHeader from '@/components/chat/ChatHeader.vue'
import MessageList from '@/components/chat/MessageList.vue'
import Composer from '@/components/chat/Composer.vue'
import ContextDrawer from '@/components/chat/ContextDrawer.vue'
import RunInspectorDrawer from '@/components/chat/RunInspectorDrawer.vue'

const DocumentDetailDrawer = defineAsyncComponent(() => import('@/components/knowledge/DocumentDetailDrawer.vue'))
import { useMarkdownRenderer } from '@/composables/useMarkdownRenderer'
import { useStreamingEngine } from '@/composables/useStreamingEngine'
import { useThinkingTransition } from '@/composables/useThinkingTransition'
import { useChatFeedback } from '@/composables/useChatFeedback'
import { useChatSession } from '@/composables/useChatSession'
import { useChatRunDetail } from '@/composables/useChatRunDetail'
import { useChatStream } from '@/composables/useChatStream'
import { formatDateTime } from '@/utils/chatMessage'
import { copyMessage, submitApproval } from '@/utils/chatActions'

const route = useRoute()
const router = useRouter()
const toast = useToast()

const question = ref('')
const isLoading = ref(false)
const isSendingFirstMessage = ref(false)
const streamingMessage = ref(null)
const activeRunId = ref('')
const steeringDraft = ref('')
const steeringSending = ref(false)
const messageListRef = ref(null)
const composerRef = ref(null)
const inspectorMessage = ref(null)
const inspectorInitialTab = ref('overview')

const feedback = useChatFeedback()
const { feedbackRating, submitFeedback } = feedback

const {
  selectedKbId,
  selectedKbIds,
  selectedSkillNames,
  availableSkills,
  knowledgeBases,
  availableDocuments,
  messages,
  sessionId,
  retrievalOptions,
  isSessionLoading,
  currentKnowledgeBaseName,
  isKnowledgeBaseMode,
  syncSessionSummary,
  flushSessionSummary,
  fetchKnowledgeBases,
  fetchSkills,
  loadSessionMessages,
  initializeSessionFromRoute,
  buildChatPayload,
  resetRetrievalOptions,
  clearSessionState
} = useChatSession({ route, router, scrollToBottom, feedback })

const {
  runInspectorOpen,
  runDetailLoading,
  runDetailResuming,
  runDetail,
  openRunDetail: requestOpenRunDetail,
  openRunDetailById,
  resumeRunFromDetail
} = useChatRunDetail({ route, router, sessionId, reloadSession: loadSessionMessages })

function openRunDetail(message, initialTab = 'overview') {
  inspectorMessage.value = message || null
  inspectorInitialTab.value = initialTab
  requestOpenRunDetail(message)
}

const refDocOpen = ref(false)
const refDocId = ref(null)
const refDocTab = ref('content')
const refDocPage = ref(1)
const refDocChunkIndex = ref(null)
const refDocKbName = ref('引用文档')

function openReferenceSource(reference) {
  if (!reference?.docId) {
    toast.info('该引用未关联可预览的原文档')
    return
  }
  const isPdf = String(reference.fileType || '').toLowerCase() === 'pdf'
  refDocId.value = reference.docId
  refDocTab.value = isPdf && reference.page ? 'preview' : 'chunks'
  refDocPage.value = Number(reference.page) > 0 ? Number(reference.page) : 1
  refDocChunkIndex.value = reference.chunkIndex ?? null
  refDocKbName.value = reference.documentName || currentKnowledgeBaseName.value || '引用文档'
  refDocOpen.value = true
}

const exampleQuestions = [
  { title: '快速开始', text: '这个知识库能帮我解决哪些典型问题？' },
  { title: '文档梳理', text: '帮我总结和部署相关的关键文档内容。' },
  { title: '使用帮助', text: '如果我要上传新文档，完整流程应该怎么走？' }
]

const streamingMessageHasContent = computed(() => Boolean(streamingMessage.value?.content))

const {
  initializeMarkdownRenderer,
  renderMarkdown,
  renderStreamMarkdown,
  resetStreamCache
} = useMarkdownRenderer()

const streamingEngine = useStreamingEngine({ normalSpeed: 2, fastSpeed: 7, fastThreshold: 100 })
const thinkingTransition = useThinkingTransition()
const thinkingContent = thinkingTransition.thinkingContent

const { sendMessage, stopGenerating } = useChatStream({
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
  sortAgentSteps: (steps) => [...steps].sort((a, b) => (a?.stepIndex ?? 0) - (b?.stepIndex ?? 0))
})

const headerTitle = computed(() => {
  const firstUser = messages.value.find((message) => message.role === 'user')
  const text = firstUser?.content?.replace(/\s+/g, ' ').trim()
  if (!text) return '新对话'
  return text.length > 30 ? `${text.slice(0, 30)}…` : text
})

const contextSummary = computed(() => {
  const parts = []
  if (isKnowledgeBaseMode.value) {
    parts.push(`TopK ${retrievalOptions.value.topK}`)
  }
  if (selectedSkillNames.value.length) {
    parts.push(`${selectedSkillNames.value.length} Skill`)
  }
  if (retrievalOptions.value.documentIds.length) {
    parts.push(`${retrievalOptions.value.documentIds.length} 文档`)
  }
  return parts.join(' · ')
})

const contextOpen = computed({
  get: () => route.query.panel === 'context',
  set: (value) => {
    if (value) {
      router.replace({ path: '/', query: { ...route.query, panel: 'context' } })
    } else {
      const nextQuery = { ...route.query }
      delete nextQuery.panel
      router.replace({ path: '/', query: nextQuery })
    }
  }
})

async function scrollToBottom(force = false) {
  await nextTick()
  messageListRef.value?.scrollToBottom(Boolean(force))
}

function handleSend() {
  if (isSessionLoading.value) {
    return
  }
  sendMessage()
  nextTick(() => composerRef.value?.focus())
}

function useExample(text) {
  question.value = text
  nextTick(() => composerRef.value?.focus())
}

function startNewChat() {
  stopGenerating()
  question.value = ''
  clearSessionState()
  inspectorMessage.value = null
  inspectorInitialTab.value = 'overview'
  if (route.query.panel || route.query.run || route.query.session) {
    router.replace({ path: '/' })
  }
}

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
    toast.error(error.message || '插话失败')
  } finally {
    steeringSending.value = false
  }
}

function onNewChatEvent() {
  startNewChat()
}

watch(
  () => route.query.session,
  async (value, oldValue) => {
    if (value === oldValue) return
    if (isSendingFirstMessage.value && value === sessionId.value) return
    if (value === sessionId.value && (messages.value.length || isLoading.value)) return
    // 切换会话时先终止在飞流：否则旧流会继续写一条已不在列表里的消息，
    // 新会话还会继承 isLoading / activeRunId 的中间态。
    if (isLoading.value) {
      stopGenerating()
      activeRunId.value = ''
    }
    await initializeSessionFromRoute()
  }
)

watch(
  () => streamingEngine.displayedContent.value,
  (content) => {
    if (!streamingMessage.value || !content) return
    streamingMessage.value.content = content
  },
  { flush: 'post' }
)

watch(runInspectorOpen, (open) => {
  if (!open) {
    inspectorMessage.value = null
    inspectorInitialTab.value = 'overview'
  }
})

onMounted(async () => {
  window.addEventListener('ragent:new-chat', onNewChatEvent)
  try {
    initializeMarkdownRenderer().catch(() => {
      toast.warning('Markdown 渲染组件加载稍慢，已先使用轻量预览')
    })
    await fetchKnowledgeBases()
    await fetchSkills()
    await initializeSessionFromRoute()
    if (typeof route.query.run === 'string' && route.query.run) {
      await openRunDetailById(route.query.run)
    }
  } catch (error) {
    toast.error(error.message || '初始化聊天页面失败')
  }
})

onBeforeUnmount(() => {
  flushSessionSummary()
  stopGenerating()
  window.removeEventListener('ragent:new-chat', onNewChatEvent)
})
</script>

<style scoped>
.chat-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--surface-1);
  overflow: hidden;
}

.chat-footer {
  flex: none;
  background: var(--surface-1);
}

.chat-page :deep(.message-row) {
  content-visibility: auto;
  contain-intrinsic-size: auto 120px;
}
</style>