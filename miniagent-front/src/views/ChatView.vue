<template>
  <section class="chat-page">
    <ChatHeader
      :title="headerTitle"
      @open-context="contextOpen = true"
      @new-chat="startNewChat"
    />

    <div v-if="isSessionLoading || initializingHistory" class="chat-history-loading" role="status">
      <Spinner />正在加载对话…
    </div>
    <MessageList
      v-else-if="!isWelcome"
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
      @open-run="openRunDetail"
      @open-sources="openRunDetail($event, 'sources')"
      @open-reference="openReferenceSource"
      @copy="copyMessage"
      @edit="editQuestion"
      @feedback="submitFeedback"
      @approval="submitApproval"
    />

    <ChatEmptyState
      :visible="isWelcome"
      :prompts="exampleQuestions"
      :selected-prompt="activeExample"
      :has-knowledge="isKnowledgeBaseMode"
      @select="useExample"
    >
      <Composer
        ref="composerRef"
        v-model:question="question"
        v-model:agent-enabled="agentEnabled"
        :agent-available="agentAvailable"
        v-model:selected-kb-ids="selectedKbIds"
        :knowledge-bases="knowledgeBases"
        :welcome="isWelcome"
        :editing="draftBeforeEdit !== null"
        :is-loading="isLoading"
        :is-session-loading="isSessionLoading || initializingHistory || loadingKbLink"
        :is-knowledge-base-mode="isKnowledgeBaseMode"
        :kb-name="currentKnowledgeBaseName"
        :context-summary="contextSummary"
        :steering="steeringDraft"
        :steering-sending="steeringSending"
        :steering-visible="isLoading && Boolean(activeRunId)"
        @update:steering="steeringDraft = $event"
        @send="handleSend"
        @cancel-edit="cancelEdit"
        @send-steering="sendSteering"
        @stop="stopGenerating"
        @open-context="contextOpen = true"
      />
    </ChatEmptyState>

    <ContextDrawer
      v-model="contextOpen"
      :knowledge-bases="knowledgeBases"
      :selected-kb-id="selectedKbId"
      :selected-kb-ids="selectedKbIds"
      :retrieval-options="retrievalOptions"
      :selected-skill-names="selectedSkillNames"
      :available-skills="availableSkills"
      :show-skills="skillsAvailable"
      :available-documents="availableDocuments"
      :is-knowledge-base-mode="isKnowledgeBaseMode"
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

    <Drawer v-model="referencesOpen" title="参考来源">
      <ReferencePanel v-if="inspectorMessage" standalone :message="inspectorMessage" @open-source="openReferenceSource" />
    </Drawer>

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
import ChatEmptyState from '@/components/chat/ChatEmptyState.vue'
import Spinner from '@/ui/Spinner.vue'
import Drawer from '@/ui/Drawer.vue'
import ReferencePanel from '@/components/ReferencePanel.vue'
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
const draftBeforeEdit = ref(null)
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
const referencesOpen = ref(false)
const initializingHistory = ref(Boolean(route.query.session))
const loadingKbLink = ref(Boolean(route.query.kb))

const feedback = useChatFeedback()
const { feedbackRating, submitFeedback } = feedback

const {
  selectedKbId,
  selectedKbIds,
  agentEnabled,
  agentAvailable,
  skillsAvailable,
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
  fetchFeatureFlags,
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
  if (initialTab === 'sources' && !message?.runId) {
    referencesOpen.value = true
    return
  }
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

const isWelcome = computed(() => !messages.value.length && !isLoading.value
  && !isSessionLoading.value && !initializingHistory.value)

const exampleQuestions = computed(() => isKnowledgeBaseMode.value ? [
  { title: '提炼文档', icon: 'document', hint: '归纳重点并标明出处', text: '请提炼所选知识库中的核心观点，逐条标明来源和相关段落。' },
  { title: '交叉对比', icon: 'layers', hint: '找出资料之间的差异', text: '请对比所选资料，把共同点、差异和需要核实的内容整理成一张表，并附上引用。' },
  { title: '整理问答', icon: 'idea', hint: '从资料中生成常见问题', text: '请根据所选资料整理 5 个常见问题，给出简短回答和对应的原文出处。' }
] : [
  { title: '总结长文', icon: 'document', hint: '提炼要点和行动建议', text: '请用一句话概括下面的内容，再提炼三个要点和可执行的建议。\n\n' },
  { title: '对比分析', icon: 'layers', hint: '用表格梳理方案差异', text: '请从成本、实施难度和预期效果三个维度对比以下方案，用表格展示差异并给出建议。\n\n' },
  { title: '启发思路', icon: 'idea', hint: '从不同角度探索问题', text: '请从三个不同角度分析这个问题，并为每种思路列出一个可以立即验证的行动。\n\n' }
])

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
  if (!text) return '智能对话'
  return text.length > 30 ? `${text.slice(0, 30)}…` : text
})

const contextSummary = computed(() => {
  const parts = []
  if (isKnowledgeBaseMode.value) {
    const { documentIds, fileTypes, documentNameKeyword } = retrievalOptions.value
    if (documentIds.length) parts.push(`${documentIds.length} 份文档`)
    if (fileTypes.length || documentNameKeyword.trim()) parts.push('已筛选')
  }
  if (selectedSkillNames.value.length) {
    parts.push(`${selectedSkillNames.value.length} 个技能`)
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
  if (isLoading.value || isSessionLoading.value || initializingHistory.value || loadingKbLink.value) {
    return
  }
  sendMessage()
  if (!question.value) restoreDraft()
  nextTick(() => composerRef.value?.focus())
}

function editQuestion(content) {
  draftBeforeEdit.value ??= question.value
  question.value = content
  nextTick(() => composerRef.value?.focus())
}

function restoreDraft() {
  if (draftBeforeEdit.value === null) return
  question.value = draftBeforeEdit.value
  draftBeforeEdit.value = null
}

function cancelEdit() {
  restoreDraft()
  nextTick(() => composerRef.value?.focus())
}

const previousExample = ref('')
const activeExample = computed(() => {
  const prefix = previousExample.value.trimEnd()
  return prefix && (question.value === prefix || question.value.startsWith(prefix + '\n'))
    ? previousExample.value : ''
})

function useExample(text) {
  const current = activeExample.value
  const draft = current
    ? question.value.slice(current.trimEnd().length).replace(/^\n{1,2}/, '')
    : question.value
  previousExample.value = current === text ? '' : text
  if (!previousExample.value) question.value = draft
  else question.value = draft ? `${text.trimEnd()}\n\n${draft}` : text
  nextTick(() => composerRef.value?.focus())
}

function startNewChat() {
  stopGenerating()
  flushSessionSummary()
  previousExample.value = ''
  draftBeforeEdit.value = null
  question.value = ''
  steeringDraft.value = ''
  agentEnabled.value = false
  resetRetrievalOptions()
  clearSessionState()
  inspectorMessage.value = null
  referencesOpen.value = false
  inspectorInitialTab.value = 'overview'
  if (route.query.panel || route.query.run || route.query.session || route.query.kb) {
    router.replace({ path: '/' })
  }
  nextTick(() => composerRef.value?.focus())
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
  [() => route.query.session, () => route.query.kb],
  async ([value]) => {
    if (route.name !== 'chat') return
    if (!isSessionLoading.value && value === sessionId.value
      && (isSendingFirstMessage.value || messages.value.length || isLoading.value)) return
    // 切换会话时先终止在飞流：否则旧流会继续写一条已不在列表里的消息，
    // 新会话还会继承 isLoading / activeRunId 的中间态。
    if (isLoading.value) {
      stopGenerating()
      activeRunId.value = ''
    }
    restoreDraft()
    resetRetrievalOptions()
    agentEnabled.value = false
    steeringDraft.value = ''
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
    const skillsReady = fetchFeatureFlags().then(() => fetchSkills())
    if (route.query.session) {
      initializingHistory.value = false
      await Promise.all([fetchKnowledgeBases(), initializeSessionFromRoute()])
    } else {
      await fetchKnowledgeBases()
      if (route.query.kb && !route.query.session) await initializeSessionFromRoute()
    }
    loadingKbLink.value = false
    await skillsReady
    if (typeof route.query.run === 'string' && route.query.run) {
      await openRunDetailById(route.query.run)
    }
  } catch (error) {
    toast.error(error.message || '初始化聊天页面失败')
  } finally {
    initializingHistory.value = false
    loadingKbLink.value = false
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

.chat-history-loading {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--content-muted);
}

.chat-page :deep(.message-row) {
  content-visibility: auto;
  contain-intrinsic-size: auto 120px;
}
</style>
