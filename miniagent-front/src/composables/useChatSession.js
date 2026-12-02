import { computed, ref, watch } from 'vue'
import { chatApi, docApi, kbApi, skillApi } from '@/api'
import { useToast } from '@/composables/useToast'
import {
  extractSessionPreview,
  extractSessionTitle,
  normalizeMessage
} from '@/utils/chatMessage'
import { listRecentSessions, removeRecentSession, upsertRecentSession } from '@/utils/chatSessions'

export const NO_KB = '__none__'
const SESSION_SYNC_DELAY_MS = 180

export const DEFAULT_RETRIEVAL_OPTIONS = () => ({
  topK: 4,
  scoreThreshold: 0.6,
  documentIds: [],
  fileTypes: [],
  documentNameKeyword: ''
})

function normalizeKbIds(value) {
  const list = Array.isArray(value) ? value : (value !== null && value !== undefined && value !== '' ? [value] : [])
  const seen = new Set()
  const result = []
  for (const item of list) {
    if (item === null || item === undefined || item === '' || item === NO_KB) continue
    if (!seen.has(item)) {
      seen.add(item)
      result.push(item)
    }
  }
  return result
}

/**
 * 聊天页的会话/知识库/技能/文档状态与加载逻辑（支持单/多知识库联合检索）。
 */
export function useChatSession({ route, router, scrollToBottom, feedback }) {
  const toast = useToast()
  const { resetFeedback, loadFeedbackForMessages } = feedback

  const selectedKbIds = ref([])
  const selectedKbId = computed({
    get: () => (selectedKbIds.value.length ? selectedKbIds.value[0] : null),
    set: (value) => {
      selectedKbIds.value = normalizeKbIds(value)
    }
  })

  const selectedSkillNames = ref([])
  const availableSkills = ref([])
  const knowledgeBases = ref([])
  const availableDocuments = ref([])
  const messages = ref([])
  const sessionId = ref('')
  const retrievalOptions = ref(DEFAULT_RETRIEVAL_OPTIONS())
  const isSessionLoading = ref(false)

  let sessionSyncTimer = 0
  let sessionLoadEpoch = 0
  let docsFetchEpoch = 0

  const currentKnowledgeBaseName = computed(() => {
    const ids = selectedKbIds.value
    if (!ids.length) return '通用助手'
    const first = knowledgeBases.value.find((item) => item.id === ids[0])?.name
    if (ids.length === 1) return first || '通用助手'
    return first ? `${first} 等 ${ids.length} 个库` : `已选 ${ids.length} 个知识库`
  })

  const isKnowledgeBaseMode = computed(() => selectedKbIds.value.length > 0)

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
        kbIds: [...selectedKbIds.value],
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
      kbIds: [...selectedKbIds.value],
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

  async function fetchDocuments(kbInput) {
    const ids = normalizeKbIds(kbInput)
    const epoch = ++docsFetchEpoch
    if (!ids.length) {
      availableDocuments.value = []
      retrievalOptions.value.documentIds = []
      return
    }

    const settled = await Promise.allSettled(ids.map((id) => docApi.list(id)))
    // 快速切换知识库时，慢请求不能覆盖新库的文档列表
    if (epoch !== docsFetchEpoch || ids.join(',') !== selectedKbIds.value.join(',')) {
      return
    }

    const kbNameMap = new Map(knowledgeBases.value.map((kb) => [kb.id, kb.name]))
    const mergedDocs = []
    let firstFailure = null
    settled.forEach((entry, index) => {
      const id = ids[index]
      if (entry.status === 'fulfilled') {
        const kbName = kbNameMap.get(id) || `知识库 #${id}`
        for (const doc of (entry.value?.data || [])) {
          mergedDocs.push({ ...doc, kbId: id, kbName })
        }
      } else if (!firstFailure) {
        firstFailure = entry.reason
      }
    })

    if (firstFailure && !mergedDocs.length) {
      throw firstFailure
    }

    availableDocuments.value = mergedDocs
    const validDocIds = new Set(mergedDocs.map((item) => item.id))
    retrievalOptions.value.documentIds = retrievalOptions.value.documentIds.filter((id) => validDocIds.has(id))
  }

  function invalidateSessionLoad() {
    sessionLoadEpoch += 1
    isSessionLoading.value = false
  }

  async function loadSessionMessages(targetSessionId) {
    if (!targetSessionId) {
      invalidateSessionLoad()
      messages.value = []
      sessionId.value = ''
      return
    }

    const epoch = ++sessionLoadEpoch
    isSessionLoading.value = true
    try {
      const response = await chatApi.getMessages(targetSessionId)
      // 切换会话/发送新消息会让 epoch 前进，慢返回的历史不能覆盖新状态。
      if (epoch !== sessionLoadEpoch) {
        return
      }
      const historyMessages = (response.data || []).map(normalizeMessage)
      messages.value = historyMessages
      sessionId.value = targetSessionId
      resetFeedback()
      loadFeedbackForMessages(historyMessages)

      const matchedKbId = response.data?.[0]?.kbId
      const cachedSession = listRecentSessions().find((item) => item.id === targetSessionId)
      if (Array.isArray(cachedSession?.kbIds) && cachedSession.kbIds.length
          && (matchedKbId === null || matchedKbId === undefined || cachedSession.kbIds.includes(matchedKbId))) {
        selectedKbIds.value = normalizeKbIds(cachedSession.kbIds)
      } else {
        selectedKbIds.value = normalizeKbIds(matchedKbId)
      }

      syncSessionSummary()
      await scrollToBottom(true)
    } catch (error) {
      if (epoch !== sessionLoadEpoch) {
        return
      }
      throw error
    } finally {
      if (epoch === sessionLoadEpoch) {
        isSessionLoading.value = false
      }
    }
  }

  async function initializeSessionFromRoute() {
    const routeSessionId = typeof route.query.session === 'string' ? route.query.session : ''

    if (routeSessionId) {
      try {
        await loadSessionMessages(routeSessionId)
        return
      } catch (error) {
        toast.error(error.message || '恢复历史会话失败')
        removeRecentSession(routeSessionId)
      }
    }

    invalidateSessionLoad()
    sessionId.value = ''
    messages.value = []
    selectedKbIds.value = []
  }

  function buildChatPayload(content) {
    const hasKnowledgeBase = isKnowledgeBaseMode.value
    const documentIds = hasKnowledgeBase && retrievalOptions.value.documentIds.length
      ? retrievalOptions.value.documentIds : null
    const fileTypes = hasKnowledgeBase && retrievalOptions.value.fileTypes.length
      ? retrievalOptions.value.fileTypes : null

    return {
      kbId: selectedKbId.value,
      kbIds: hasKnowledgeBase ? [...selectedKbIds.value] : [],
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
    invalidateSessionLoad()
    messages.value = []
    sessionId.value = ''
    selectedKbIds.value = []
  }

  watch(
    () => selectedKbIds.value.join(','),
    async (nextKey, oldKey) => {
      if (nextKey === oldKey) {
        return
      }

      const snapshot = [...selectedKbIds.value]
      try {
        await fetchDocuments(snapshot)
      } catch (error) {
        // 已切到新知识库时，旧请求的失败不应清空新库的文档列表。
        if (snapshot.join(',') !== selectedKbIds.value.join(',')) {
          return
        }
        availableDocuments.value = []
        retrievalOptions.value.documentIds = []
        toast.error(error.message || '加载文档列表失败')
      }

      if (messages.value.length) {
        syncSessionSummary()
      }
    },
    { immediate: true }
  )

  return {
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
    fetchDocuments,
    loadSessionMessages,
    initializeSessionFromRoute,
    invalidateSessionLoad,
    buildChatPayload,
    resetRetrievalOptions,
    clearSessionState
  }
}
