import { ref } from 'vue'
import { chatApi } from '@/api'
import { useToast } from '@/composables/useToast'

/**
 * 回答反馈：本地乐观更新 + 失败回滚；刷新历史时按 runId 回填。
 */
export function useChatFeedback() {
  const toast = useToast()
  // runId -> 1 / -1
  const feedbackByRunId = ref({})
  const pendingRunIds = new Set()

  function feedbackRating(message) {
    return feedbackByRunId.value[message?.runId] || 0
  }

  async function submitFeedback(message, rating) {
    if (!message?.runId) return
    const runId = message.runId
    // 同一 run 只允许一个在飞请求，避免快速正反点击的响应乱序覆盖。
    if (pendingRunIds.has(runId)) return
    pendingRunIds.add(runId)
    const previous = feedbackByRunId.value[runId] || 0
    feedbackByRunId.value = { ...feedbackByRunId.value, [runId]: rating }
    try {
      await chatApi.submitFeedback(runId, {
        rating,
        reasonCodes: rating === 1 ? ['helpful'] : ['not_helpful']
      })
      toast.success(rating === 1 ? '感谢反馈' : '已记录，我们会改进')
    } catch (error) {
      feedbackByRunId.value = { ...feedbackByRunId.value, [runId]: previous }
      toast.error(error.message || '反馈提交失败')
    } finally {
      pendingRunIds.delete(runId)
    }
  }

  async function loadFeedbackForMessages(list) {
    const runIds = [...new Set((list || [])
      .filter((message) => message.role === 'assistant' && message.runId)
      .map((message) => message.runId))]
    if (!runIds.length) return
    const next = { ...feedbackByRunId.value }
    await Promise.all(runIds.map(async (runId) => {
      try {
        const response = await chatApi.getFeedback(runId)
        if (response.data?.rating) next[runId] = response.data.rating
      } catch {
        // 反馈查询失败不影响聊天主链路
      }
    }))
    feedbackByRunId.value = next
  }

  function resetFeedback() {
    feedbackByRunId.value = {}
    pendingRunIds.clear()
  }

  return {
    feedbackByRunId,
    feedbackRating,
    submitFeedback,
    loadFeedbackForMessages,
    resetFeedback
  }
}