import { ref, watch } from 'vue'
import { chatApi } from '@/api'
import { useToast } from '@/composables/useToast'

/**
 * 运行检查器抽屉与断点续跑。
 */
export function useChatRunDetail({ route, router, sessionId, reloadSession }) {
  const toast = useToast()
  const runInspectorOpen = ref(false)
  const runDetailLoading = ref(false)
  const runDetailResuming = ref(false)
  const runDetail = ref(null)
  let runDetailRequestId = 0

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

    const requestId = ++runDetailRequestId
    runInspectorOpen.value = true
    runDetailLoading.value = true
    runDetail.value = null

    try {
      const response = await chatApi.getRunDetail(runId)
      if (requestId !== runDetailRequestId) return
      runDetail.value = response.data || null
    } catch (error) {
      if (requestId !== runDetailRequestId) return
      toast.error(error.message || '加载运行详情失败')
      runInspectorOpen.value = false
    } finally {
      if (requestId === runDetailRequestId) {
        runDetailLoading.value = false
      }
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
        toast.success('运行已恢复')
      }
      if (sessionId.value) {
        await reloadSession(sessionId.value)
      }
      await openRunDetailById(runId)
    } catch (error) {
      toast.error(error.message || '恢复运行失败')
    } finally {
      runDetailResuming.value = false
    }
  }

  watch(
    () => route.query.run,
    async (value, oldValue) => {
      if (value === oldValue) return
      if (typeof value === 'string' && value) {
        await openRunDetailById(value)
        return
      }
      runInspectorOpen.value = false
      runDetail.value = null
    }
  )

  watch(
    () => runInspectorOpen.value,
    async (visible) => {
      if (visible) return
      if (route.query.run) {
        const nextQuery = { ...route.query }
        delete nextQuery.run
        await router.replace({ path: '/', query: nextQuery })
      }
    }
  )

  return {
    runInspectorOpen,
    runDetailLoading,
    runDetailResuming,
    runDetail,
    openRunDetail,
    openRunDetailById,
    resumeRunFromDetail
  }
}