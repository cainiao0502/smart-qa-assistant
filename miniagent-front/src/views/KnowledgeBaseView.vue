<template>
  <section class="knowledge-page">
    <header class="knowledge-header">
      <div class="knowledge-heading">
        <h1>知识库</h1>
        <p>{{ summaryLine }}</p>
      </div>
      <Button variant="primary" @click="createOpen = true">
        <template #icon>
          <svg width="12" height="12" viewBox="0 0 12 12" fill="none" aria-hidden="true">
            <path d="M6 1.6v8.8M1.6 6h8.8" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
          </svg>
        </template>
        新建知识库
      </Button>
    </header>

    <Toolbar>
      <template #start>
        <TextField
          v-model="query"
          class="knowledge-search"
          placeholder="搜索知识库"
          clearable
          aria-label="搜索知识库"
        />
      </template>
      <template #end>
        <SelectMenu
          v-model="healthFilter"
          :options="healthOptions"
          label="健康状态筛选"
          class="knowledge-filter"
        />
        <IconButton label="刷新知识库列表" @click="load">
          <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M13.2 6.4A5.4 5.4 0 1 0 13 9.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
            <path d="M13.4 3v3.6H9.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </IconButton>
        <span class="knowledge-count">{{ filteredKbs.length }} / {{ knowledgeBases.length }}</span>
      </template>
    </Toolbar>

    <div class="knowledge-body">
      <div v-if="error" class="ui-error-banner knowledge-error" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <DataTable
        v-if="!error || knowledgeBases.length"
        :columns="columns"
        :rows="filteredKbs"
        :loading="loading"
        row-key="id"
        clickable
        @row-click="goToDocuments"
      >
        <template #cell-name="{ row }">
          <div class="kb-cell">
            <span class="kb-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 18 18" fill="none">
                <path d="M2.8 4.4A1.6 1.6 0 0 1 4.4 2.8h3.2l1.4 1.6h4.6a1.6 1.6 0 0 1 1.6 1.6v7.6a1.6 1.6 0 0 1-1.6 1.6H4.4a1.6 1.6 0 0 1-1.6-1.6V4.4Z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round" />
              </svg>
            </span>
            <span class="kb-cell-copy">
              <span class="kb-cell-title">
                <strong :title="row.name">{{ row.name }}</strong>
                <Chip
                  v-if="row.role && row.role !== 'OWNER'"
                  :tone="roleTone(row.role)"
                >
                  {{ roleLabel(row.role) }}
                </Chip>
                <StatusBadge
                  v-if="row.hasIndexAnomaly"
                  label="索引异常"
                  tone="warning"
                  :title="`${row.zeroChunkDocumentCount} 篇已索引文档切片为 0`"
                />
              </span>
              <span class="kb-cell-desc" :title="row.description || ''">
                {{ row.description || '暂无描述' }}
              </span>
            </span>
          </div>
        </template>

        <template #cell-documents="{ row }">
          <span v-if="row.metricsError" class="kb-metrics-missing" title="文档规模加载失败">—</span>
          <span v-else>{{ formatNumber(row.documentCount) }}</span>
        </template>

        <template #cell-chunks="{ row }">
          <span v-if="row.metricsError" class="kb-metrics-missing" title="文档规模加载失败">—</span>
          <span v-else>{{ formatNumber(row.chunkCount) }}</span>
        </template>

        <template #cell-createdAt="{ row }">
          <span class="kb-date">{{ formatDate(row.createdAt) }}</span>
        </template>

        <template #cell-actions="{ row }">
          <KebabMenu
            :items="menuItems(row)"
            label="知识库操作"
            @select="(key) => handleMenu(key, row)"
          />
        </template>

        <template #empty>
          <EmptyState
            :title="knowledgeBases.length ? '没有匹配的知识库' : '还没有知识库'"
            :description="knowledgeBases.length
              ? '换个关键词，或清空筛选条件。'
              : '创建一个知识库，把文档装进去，聊天页就能基于内容回答。'"
          >
            <template #icon>
              <svg width="20" height="20" viewBox="0 0 18 18" fill="none" aria-hidden="true">
                <path d="M2.8 4.4A1.6 1.6 0 0 1 4.4 2.8h3.2l1.4 1.6h4.6a1.6 1.6 0 0 1 1.6 1.6v7.6a1.6 1.6 0 0 1-1.6 1.6H4.4a1.6 1.6 0 0 1-1.6-1.6V4.4Z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round" />
              </svg>
            </template>
            <template v-if="knowledgeBases.length" #action>
              <Button variant="ghost" size="sm" @click="resetFilters">清空筛选</Button>
            </template>
          </EmptyState>
        </template>
      </DataTable>
    </div>

    <KbCreateDrawer v-model="createOpen" @created="load" />
    <KbShareDrawer v-model="shareOpen" :kb="shareTarget" />
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { docApi, kbApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useKnowledgeBaseOverview } from '@/composables/useKnowledgeBaseOverview'
import { useToast } from '@/composables/useToast'
import { summarizeDocuments, roleLabel, roleTone } from '@/utils/knowledge'
import { formatDate, formatNumber } from '@/utils/format'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Chip from '@/ui/Chip.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import TextField from '@/ui/TextField.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Toolbar from '@/ui/Toolbar.vue'
import DataTable from '@/ui/DataTable.vue'
import KebabMenu from '@/ui/KebabMenu.vue'
import EmptyState from '@/ui/EmptyState.vue'
import KbCreateDrawer from '@/components/knowledge/KbCreateDrawer.vue'
import KbShareDrawer from '@/components/knowledge/KbShareDrawer.vue'

const router = useRouter()
const toast = useToast()
const {
  knowledgeBases,
  loading,
  error,
  load,
  removeKb,
  updateKb
} = useKnowledgeBaseOverview()

const query = ref('')
const healthFilter = ref('all')
const createOpen = ref(false)
const shareOpen = ref(false)
const shareTarget = ref(null)

const healthOptions = [
  { value: 'all', label: '全部' },
  { value: 'anomaly', label: '索引异常' }
]

const columns = [
  { key: 'name', label: '知识库' },
  { key: 'documents', label: '文档', width: 88, align: 'right', mono: true, secondary: true },
  { key: 'chunks', label: '切片', width: 88, align: 'right', mono: true, secondary: true },
  { key: 'createdAt', label: '创建时间', width: 120, secondary: true },
  { key: 'actions', label: '', width: 56, align: 'center' }
]

const filteredKbs = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  return knowledgeBases.value.filter((kb) => {
    if (healthFilter.value === 'anomaly' && !kb.hasIndexAnomaly) return false
    if (!keyword) return true
    return `${kb.name} ${kb.description || ''}`.toLowerCase().includes(keyword)
  })
})

const totalDocuments = computed(() => {
  return knowledgeBases.value.reduce((sum, kb) => sum + Number(kb.documentCount || 0), 0)
})

const totalChunks = computed(() => {
  return knowledgeBases.value.reduce((sum, kb) => sum + Number(kb.chunkCount || 0), 0)
})

const summaryLine = computed(() => {
  if (loading.value && !knowledgeBases.value.length) return '正在读取知识库…'
  return `共 ${knowledgeBases.value.length} 个知识库 · ${formatNumber(totalDocuments.value)} 份文档 · ${formatNumber(totalChunks.value)} 个切片`
})

function menuItems(kb) {
  const items = [{ key: 'view', label: '查看文档' }]
  if (kb.role === 'OWNER') {
    items.push({ key: 'share', label: '成员权限' })
  }
  if (kb.metricsError) {
    items.push({ key: 'retry-metrics', label: '重试规模' })
  }
  if (kb.role === 'OWNER') {
    items.push({ key: 'delete', label: '删除知识库', danger: true, separatorBefore: true })
  }
  return items
}

function goToDocuments(kb) {
  router.push({ path: `/knowledge/${kb.id}` })
}

function resetFilters() {
  query.value = ''
  healthFilter.value = 'all'
}

async function handleMenu(command, kb) {
  if (command === 'view') {
    goToDocuments(kb)
    return
  }
  if (command === 'share') {
    shareTarget.value = kb
    shareOpen.value = true
    return
  }
  if (command === 'retry-metrics') {
    await retryMetrics(kb)
    return
  }
  if (command === 'delete') {
    await deleteKb(kb)
  }
}

async function retryMetrics(kb) {
  try {
    const response = await docApi.list(kb.id)
    updateKb(kb.id, { ...summarizeDocuments(response.data || []), metricsError: false })
    toast.success('文档规模已更新')
  } catch (error) {
    toast.error(error.message || '获取文档规模失败')
  }
}

async function deleteKb(kb) {
  const ok = await confirm({
    title: '删除知识库',
    message: `删除“${kb.name}”会一并删除其文档与切片数据，此操作不可撤销。`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await kbApi.delete(kb.id)
    removeKb(kb.id)
    toast.success('知识库已删除')
  } catch (error) {
    toast.error(error.message || '删除知识库失败')
  }
}

onMounted(load)
</script>

<style scoped>
.knowledge-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xl);
  background: var(--surface-2);
}

.knowledge-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 20px 14px;
  flex: none;
}

.knowledge-heading {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.knowledge-heading h1 {
  font-size: var(--text-xl);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.knowledge-heading p {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.knowledge-search {
  width: 260px;
}

.knowledge-filter {
  width: 132px;
}

.knowledge-count {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.knowledge-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}

.knowledge-error {
  margin: 12px 20px;
}

.kb-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.kb-icon {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 30px;
  height: 30px;
  border-radius: var(--radius-sm);
  background: var(--accent-soft);
  color: var(--accent);
}

.kb-cell-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.kb-cell-title {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.kb-cell-title strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.kb-cell-desc {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.kb-date {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.kb-metrics-missing {
  color: var(--content-muted);
  cursor: help;
}

@media (max-width: 900px) {
  .knowledge-header {
    flex-direction: column;
    align-items: flex-start;
    padding: 14px 12px 10px;
  }

  .knowledge-search {
    width: 100%;
  }

  .knowledge-error {
    margin: 10px 12px;
  }

  .knowledge-count {
    display: none;
  }
}
</style>