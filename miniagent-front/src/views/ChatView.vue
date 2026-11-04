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
              v-if="shouldRenderMessage(message, streamingMessage)"
              :message="message"
              :is-streaming="isStreamingMessage(message, streamingMessage)"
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
import { chatApi } from '@/api'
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
import { useSmoothScroller } from '@/composables/useSmoothScroller'
import { useThinkingTransition } from '@/composables/useThinkingTransition'
import { useChatFeedback } from '@/composables/useChatFeedback'
import { NO_KB, useChatSession } from '@/composables/useChatSession'
import { useChatRunDetail } from '@/composables/useChatRunDetail'
import { useChatStream } from '@/composables/useChatStream'
import {
  formatDateTime,
  isStreamingMessage,
  shouldRenderMessage
} from '@/utils/chatMessage'
import { copyMessage, submitApproval } from '@/utils/chatActions'
import {
  CopyDocument,
  Operation,
  Plus,
  User
} from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()

const question = ref('')
const isLoading = ref(false)
const messagesContainer = ref(null)
const messagesEndRef = ref(null)
const isSendingFirstMessage = ref(false)
const streamingMessage = ref(null)
const showRetrievalSettings = ref(false)
const activeRunId = ref('')
const steeringDraft = ref('')
const steeringSending = ref(false)

const feedback = useChatFeedback()
const { feedbackRating, submitFeedback } = feedback
const {
  selectedKbId,
  selectedSkillNames,
  availableSkills,
  knowledgeBases,
  availableDocuments,
  messages,
  sessionId,
  retrievalOptions,
  selectedKbModel,
  currentKnowledgeBaseName,
  isKnowledgeBaseMode,
  toolbarDescription,
  selectedExecutableSkillCount,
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
  runDetailDialogVisible,
  runDetailLoading,
  runDetailResuming,
  runDetail,
  openRunDetail,
  openRunDetailById,
  resumeRunFromDetail
} = useChatRunDetail({ route, router, sessionId, reloadSession: loadSessionMessages })

const { sortAgentSteps } = useExecutionTasks()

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

// Streaming engine composables
const streamingEngine = useStreamingEngine({ normalSpeed: 2, fastSpeed: 7, fastThreshold: 100, latencyThreshold: 200 })
const smoothScroller = useSmoothScroller()
const thinkingTransition = useThinkingTransition()

const showScrollToBottom = smoothScroller.showScrollToBottom

let scrollStateFrame = 0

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
  sortAgentSteps
})

function toggleRetrievalSettings() {
  showRetrievalSettings.value = !showRetrievalSettings.value
}

function useExample(text) {
  question.value = text
}

async function resetConversation() {
  stopGenerating()
  question.value = ''
  clearSessionState()
  await router.replace({ path: '/' })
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
