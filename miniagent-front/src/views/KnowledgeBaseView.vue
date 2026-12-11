<template>
  <section class="knowledge-page">
    <PageHeader title="知识库" :description="summaryLine">
      <template #actions>
        <Button v-if="isAdmin" variant="primary" @click="createOpen = true">
          <template #icon>
            <Icon name="plus" :size="14" />
          </template>
          新建知识库
        </Button>
      </template>
    </PageHeader>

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
          <Icon name="refresh" :size="15" />
        </IconButton>
        <span class="knowledge-count mono">{{ filteredKbs.length }} / {{ knowledgeBases.length }}</span>
      </template>
    </Toolbar>

    <div class="knowledge-body">
      <div v-if="error" class="ui-error-banner knowledge-error" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <div v-if="loading && !knowledgeBases.length" class="kb-grid" aria-busy="true">
        <div v-for="index in 3" :key="`kb-skeleton-${index}`" class="kb-card is-skeleton">
          <span class="kb-skeleton-line is-title"></span>
          <span class="kb-skeleton-line"></span>
          <span class="kb-skeleton-line is-short"></span>
        </div>
      </div>

      <EmptyState
        v-else-if="!filteredKbs.length"
        class="knowledge-empty"
        :title="knowledgeBases.length ? '没有匹配的知识库' : '还没有知识库'"
        :description="knowledgeBases.length
          ? '换个关键词，或清空筛选条件。'
          : '创建一个知识库，把文档装进去，聊天页就能基于内容回答。'"
      >
        <template #icon>
          <Icon name="folder" :size="20" />
        </template>
        <template #action>
          <Button
            v-if="knowledgeBases.length"
            variant="ghost"
            size="sm"
            @click="resetFilters"
          >
            清空筛选
          </Button>
          <Button
            v-else-if="isAdmin"
            variant="primary"
            size="sm"
            @click="createOpen = true"
          >
            新建知识库
          </Button>
        </template>
      </EmptyState>

      <div v-else class="kb-grid">
        <article
          v-for="row in filteredKbs"
          :key="row.id"
          class="kb-card"
          @click="onCardClick(row, $event)"
        >
          <header class="kb-card__head">
            <span class="kb-card__icon" aria-hidden="true">
              <Icon name="folder" :size="17" />
            </span>
            <h2 class="kb-card__name" :title="row.name">
              <router-link class="kb-card__link" :to="`/knowledge/${row.id}`">{{ row.name }}</router-link>
            </h2>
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
            <span class="kb-card__menu" @click.stop @keydown.stop>
              <KebabMenu
                :items="menuItems(row)"
                label="知识库操作"
                @select="(key) => handleMenu(key, row)"
              />
            </span>
          </header>

          <p class="kb-card__desc" :title="row.description || ''">
            {{ row.description || '暂无描述' }}
          </p>

          <div
            v-if="isAdmin"
            class="kb-card__visibility"
            @click.stop
            @keydown.stop
          >
            <span>普通用户可检索</span>
            <Switch
              :model-value="Boolean(row.userRetrievable)"
              label="普通用户可检索"
              @update:model-value="(value) => toggleVisibility(row, value)"
            />
          </div>

          <footer class="kb-card__foot">
            <span class="kb-card__stats mono">
              <span v-if="row.metricsError" title="文档规模加载失败">—</span>
              <template v-else>
                {{ formatNumber(row.documentCount) }} 文档 · {{ formatNumber(row.chunkCount) }} 切片
              </template>
            </span>
            <span class="kb-card__date">{{ formatDate(row.createdAt) }}</span>
          </footer>
        </article>

        <button v-if="isAdmin" type="button" class="kb-card kb-card--new" @click="createOpen = true">
          <Icon name="plus" :size="18" />
          <span>新建知识库</span>
        </button>
      </div>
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
import { tokenStore } from '@/utils/auth'
import { summarizeDocuments, roleLabel, roleTone } from '@/utils/knowledge'
import { formatDate, formatNumber } from '@/utils/format'
import Button from '@/ui/Button.vue'
import Icon from '@/ui/Icon.vue'
import PageHeader from '@/ui/PageHeader.vue'
import IconButton from '@/ui/IconButton.vue'
import Chip from '@/ui/Chip.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import TextField from '@/ui/TextField.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Switch from '@/ui/Switch.vue'
import Toolbar from '@/ui/Toolbar.vue'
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

const isAdmin = computed(() => tokenStore.getUser()?.role === 'admin')

const healthOptions = [
  { value: 'all', label: '全部' },
  { value: 'anomaly', label: '索引异常' }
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
  if (isAdmin.value) {
    items.push({ key: 'share', label: '成员权限' })
  }
  if (kb.metricsError) {
    items.push({ key: 'retry-metrics', label: '重试规模' })
  }
  if (isAdmin.value) {
    items.push({ key: 'delete', label: '删除知识库', danger: true, separatorBefore: true })
  }
  return items
}

async function toggleVisibility(kb, value) {
  try {
    await kbApi.updateVisibility(kb.id, Boolean(value))
    updateKb(kb.id, { userRetrievable: Boolean(value) })
    toast.success(value ? '已允许普通用户检索' : '已关闭普通用户检索')
  } catch (error) {
    toast.error(error.message || '更新知识库可见性失败')
  }
}

function goToDocuments(kb) {
  router.push({ path: `/knowledge/${kb.id}` })
}

function onCardClick(kb, event) {
  if (event.target?.closest?.('a, button')) return
  if (window.getSelection?.()?.toString()) return
  goToDocuments(kb)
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
  background: var(--surface-1);
}

.knowledge-search {
  width: 280px;
}

.knowledge-filter {
  width: 136px;
}

.knowledge-count {
  color: var(--content-muted);
  font-size: var(--text-2xs);
  letter-spacing: 0.04em;
}

.knowledge-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.knowledge-error {
  margin: 16px 28px 0;
}

.knowledge-empty {
  flex: 1;
}

.kb-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  gap: 12px;
  align-content: start;
  padding: 20px 28px 28px;
}

.kb-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
  padding: 14px 16px 12px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-md);
  background: var(--surface-3);
  color: var(--content-secondary);
  text-align: left;
  cursor: pointer;
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    background var(--dur-hover) var(--ease-standard);
}

.kb-card:hover {
  border-color: color-mix(in srgb, var(--accent) 24%, var(--stroke-default));
  background: var(--surface-2);
}

.kb-card__link:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 3px;
  border-radius: var(--radius-xs);
}

.kb-card__head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.kb-card__icon {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-xs);
  background: var(--accent-soft);
  color: var(--accent);
}

.kb-card__name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.kb-card__link {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
}

.kb-card__menu {
  flex: none;
  margin-left: -4px;
}

.kb-card__desc {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  min-height: 2.9em;
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.55;
}

.kb-card__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid var(--stroke-subtle);
  color: var(--content-muted);
  font-size: var(--text-xs);
  letter-spacing: 0.02em;
}

.kb-card__stats {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kb-card__date {
  flex: none;
}

.kb-card__visibility {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 7px 10px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xs);
  background: var(--surface-1);
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.kb-card--new {
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 164px;
  border-style: dashed;
  border-color: var(--stroke-default);
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.kb-card--new:hover {
  border-color: color-mix(in srgb, var(--accent) 36%, var(--stroke-default));
  background: var(--accent-soft);
  color: var(--accent);
}

.kb-card.is-skeleton {
  cursor: default;
  gap: 12px;
  min-height: 164px;
}

.kb-skeleton-line {
  display: block;
  height: 10px;
  width: 78%;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  animation: kb-skeleton-fade 1.4s ease-in-out infinite;
}

.kb-skeleton-line.is-title {
  width: 52%;
  height: 14px;
}

.kb-skeleton-line.is-short {
  width: 40%;
}

@keyframes kb-skeleton-fade {
  0%,
  100% {
    opacity: 0.55;
  }
  50% {
    opacity: 1;
  }
}

@media (max-width: 900px) {
  .knowledge-search {
    width: 100%;
  }

  .kb-grid {
    grid-template-columns: minmax(0, 1fr);
    padding: 14px 16px 20px;
  }

  .knowledge-error {
    margin: 12px 16px 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kb-skeleton-line {
    animation: none;
  }
}
</style>
