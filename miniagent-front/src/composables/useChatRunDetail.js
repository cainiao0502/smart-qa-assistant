import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { chatApi } from '@/api'

/**
 * 运行详情对话框与断点续跑。
 */
export function useChatRunDetail({ route, router, sessionId, reloadSession }) {
  const runDetailDialogVisible = ref(false)
  const runDetailLoading = ref(false)
  const runDetailResuming = ref(false)
  const runDetail = ref(null)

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
        await reloadSession(sessionId.value)
      }
      await openRunDetailById(runId)
    } catch (error) {
      ElMessage.error(error.message || '恢复运行失败')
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

  return {
    runDetailDialogVisible,
    runDetailLoading,
    runDetailResuming,
    runDetail,
    openRunDetail,
    openRunDetailById,
    resumeRunFromDetail
  }
}