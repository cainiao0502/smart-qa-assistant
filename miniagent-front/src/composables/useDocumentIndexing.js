import { onBeforeUnmount, ref } from 'vue'
import { taskApi } from '@/api'

const POLL_INTERVAL_MS = 1500
const MAX_ATTEMPTS = 120

/**
 * 文档索引任务轮询。定时器、失败重试与卸载清理都收敛在这里，
 * epoch 用来阻止切库/关闭后仍在飞行中的响应写回。
 */
export function useDocumentIndexing({ onComplete, onTimeout } = {}) {
  const indexingDocId = ref(null)
  const taskProgress = ref({})

  let timer = 0
  let epoch = 0

  function stop() {
    epoch += 1
    if (timer) {
      window.clearTimeout(timer)
      timer = 0
    }
    indexingDocId.value = null
    taskProgress.value = {}
  }

  async function start(docId, taskId) {
    stop()
    const current = epoch + 1
    epoch = current
    indexingDocId.value = docId
    taskProgress.value = { [docId]: 'PENDING' }

    let attempts = 0

    async function poll() {
      if (current !== epoch) return

      try {
        const response = await taskApi.get(taskId)
        if (current !== epoch) return
        const task = response.data

        if (task?.progress) {
          taskProgress.value = { ...taskProgress.value, [docId]: task.progress }
        }

        if (task && (task.status === 'SUCCESS' || task.status === 'FAILED')) {
          indexingDocId.value = null
          taskProgress.value = {}
          try {
            await onComplete?.(task, docId)
          } catch {
            /* 完成回调的失败由调用方处理，不阻塞轮询状态收尾 */
          }
          return
        }
      } catch {
        /* 单次查询失败继续重试 */
      }

      attempts += 1
      if (attempts >= MAX_ATTEMPTS) {
        indexingDocId.value = null
        taskProgress.value = {}
        onTimeout?.(docId)
        return
      }

      timer = window.setTimeout(poll, POLL_INTERVAL_MS)
    }

    await poll()
  }

  onBeforeUnmount(stop)

  return {
    indexingDocId,
    taskProgress,
    start,
    stop
  }
}