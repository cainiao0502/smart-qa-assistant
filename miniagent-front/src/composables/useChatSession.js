import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { chatApi, docApi, kbApi, skillApi } from '@/api'
import {
  extractSessionPreview,
  extractSessionTitle,
  normalizeMessage
} from '@/utils/chatMessage'
import { removeRecentSession, upsertRecentSession } from '@/utils/chatSessions'

export const NO_KB = '__none__'
const SESSION_SYNC_DELAY_MS = 180

export const DEFAULT_RETRIEVAL_OPTIONS = () => ({
  topK: 4,
  scoreThreshold: 0.6,
  documentIds: [],
  fileTypes: [],
  documentNameKeyword: ''
})

/**
 * 聊天页的会话/知识库/技能/文档状态与加载逻辑。
 */
export function useChatSession({ route, router, scrollToBottom, feedback }) {
  const { resetFeedback, loadFeedbackForMessages } = feedback

  const selectedKbId = ref(null)
  const selectedSkillNames = ref([])
  const availableSkills = ref([])
  const knowledgeBases = ref([])
  const availableDocuments = ref([])
  const messages = ref([])
  const sessionId = ref('')
  const retrievalOptions = ref(DEFAULT_RETRIEVAL_OPTIONS())

  let sessionSyncTimer = 0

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
  return isKnowledgeBaseMode.value ? '基于知识库检索结果生成回答' : '通用助手 · 快速对话模式'
})

  const selectedExecutableSkillCount = computed(() => {
    const selected = new Set(selectedSkillNames.value)
    return availableSkills.value.filter((item) => item.executable && selected.has(item.name)).length
  })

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
      // 走用户端目录接口：/api/skills 是管理端接口，普通用户拿 403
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
    resetFeedback()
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

  function buildChatPayload(content) {
    const hasKnowledgeBase = isKnowledgeBaseMode.value
    const documentIds = hasKnowledgeBase && retrievalOptions.value.documentIds.length
      ? retrievalOptions.value.documentIds : null
    const fileTypes = hasKnowledgeBase && retrievalOptions.value.fileTypes.length
      ? retrievalOptions.value.fileTypes : null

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

  function resetRetrievalOptions() {
    retrievalOptions.value = DEFAULT_RETRIEVAL_OPTIONS()
    selectedSkillNames.value = []
  }

  function clearSessionState() {
    messages.value = []
    sessionId.value = ''
    selectedKbId.value = null
  }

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

  return {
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
    fetchDocuments,
    loadSessionMessages,
    initializeSessionFromRoute,
    buildChatPayload,
    resetRetrievalOptions,
    clearSessionState
  }
}