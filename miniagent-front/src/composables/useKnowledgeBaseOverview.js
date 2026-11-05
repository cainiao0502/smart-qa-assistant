import { ref } from 'vue'
import { docApi, kbApi } from '@/api'
import { summarizeDocuments } from '@/utils/knowledge'

/**
 * 知识库列表 + 文档规模聚合。
 * 单个知识库的文档规模拉取失败时保留该行并标记 metricsError，不影响整页。
 */
async function mapWithConcurrency(items, limit, mapper) {
  const results = new Array(items.length)
  let cursor = 0
  const workerCount = Math.min(Math.max(limit, 1), items.length)
  const workers = Array.from({ length: workerCount }, async () => {
    while (cursor < items.length) {
      const index = cursor
      cursor += 1
      try {
        results[index] = { status: 'fulfilled', value: await mapper(items[index]) }
      } catch (reason) {
        results[index] = { status: 'rejected', reason }
      }
    }
  })
  await Promise.all(workers)
  return results
}

export function useKnowledgeBaseOverview() {
  const knowledgeBases = ref([])
  const loading = ref(false)
  const error = ref('')
  let epoch = 0

  async function load() {
    const current = ++epoch
    loading.value = true
    error.value = ''

    try {
      const response = await kbApi.list()
      if (current !== epoch) return
      const list = response.data || []

      // 限制并发，避免知识库很多时一次性打满文档接口。
      const enriched = await mapWithConcurrency(list, 6, async (kb) => {
        const docsResponse = await docApi.list(kb.id)
        return { ...kb, ...summarizeDocuments(docsResponse.data || []) }
      })

      if (current !== epoch) return

      knowledgeBases.value = enriched.map((result, index) => {
        if (result.status === 'fulfilled') return result.value
        return {
          ...list[index],
          documentCount: null,
          chunkCount: null,
          zeroChunkDocumentCount: 0,
          hasIndexAnomaly: false,
          metricsError: true
        }
      })
    } catch (loadError) {
      if (current === epoch) {
        error.value = loadError.message || '获取知识库列表失败'
        // 刷新失败时保留已有列表，避免页面临时清空。
        if (!knowledgeBases.value.length) {
          knowledgeBases.value = []
        }
      }
    } finally {
      if (current === epoch) {
        loading.value = false
      }
    }
  }

  function removeKb(kbId) {
    knowledgeBases.value = knowledgeBases.value.filter((kb) => String(kb.id) !== String(kbId))
  }

  function updateKb(kbId, patch) {
    knowledgeBases.value = knowledgeBases.value.map((kb) => {
      return String(kb.id) === String(kbId) ? { ...kb, ...patch } : kb
    })
  }

  return {
    knowledgeBases,
    loading,
    error,
    load,
    removeKb,
    updateKb
  }
}