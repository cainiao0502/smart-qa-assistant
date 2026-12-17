<template>
  <section class="knowledge-page" :class="{ 'has-actions': isAdmin }">
    <PageHeader title="知识库" :description="summaryLine">
      <template #actions>
        <Button v-if="isAdmin" variant="primary" @click="createOpen = true">
          <template #icon>
            <Icon name="plus" :size="18" />
          </template>
          新建知识库
        </Button>
      </template>
    </PageHeader>

    <LibraryToolbar
      ref="toolbarRef"
      v-model:query="query"
      v-model:filter="healthFilter"
      noun="知识库"
      filter-label="健康状态筛选"
      :options="healthOptions"
      :count="filteredKbs.length"
      :loading="loading || updatingVisibility.size > 0"
      @refresh="load"
    >
      <div class="view-switch" role="group" aria-label="知识库视图">
        <IconButton label="网格视图" :aria-pressed="!compact" :active="!compact" @click="compact = false">
          <Icon name="grid" :size="19" />
        </IconButton>
        <IconButton label="列表视图" :aria-pressed="compact" :active="compact" @click="compact = true">
          <Icon name="list" :size="19" />
        </IconButton>
      </div>
    </LibraryToolbar>

    <div class="knowledge-body">
      <div v-if="error" class="ui-error-banner knowledge-error" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <div v-if="loading && !knowledgeBases.length" class="kb-grid" aria-busy="true">
        <div v-for="index in 3" :key="`kb-skeleton-${index}`" class="kb-card is-skeleton">
          <Skeleton :rows="4" />
        </div>
      </div>

      <EmptyState
        v-else-if="!filteredKbs.length && !error"
        class="knowledge-empty"
        :illustration="knowledgeBases.length ? searchArt : libraryArt"
        :title="knowledgeBases.length ? '没有匹配的知识库' : '还没有知识库'"
        :description="!knowledgeBases.length && !isAdmin ? '请联系管理员共享知识库。' : ''"
      >
        <template v-if="knowledgeBases.length || isAdmin" #action>
          <Button v-if="knowledgeBases.length" variant="secondary" size="sm" @click="toolbarRef?.reset()">
            清空筛选
          </Button>
          <Button v-else variant="secondary" @click="createOpen = true">
            <template #icon><Icon name="plus" :size="16" /></template>
            创建第一个知识库
          </Button>
        </template>
      </EmptyState>

      <div v-else class="kb-grid" :class="{ 'is-compact': compact }">
        <article
          v-for="row in filteredKbs"
          :key="row.id"
          class="kb-card"
          @click="onCardClick(row, $event)"
        >
          <LibraryFolder :empty="isAdmin && row.documentCount === 0" />
          <div class="kb-card__tags">
            <span v-if="row.role && row.role !== 'OWNER'" class="kb-role">{{ roleLabel(row.role) }}</span>
            <StatusBadge
              v-if="isAdmin && row.hasIndexAnomaly"
              label="索引异常"
              tone="warning"
              :title="`${row.zeroChunkDocumentCount} 份文档已完成索引，但没有生成切片`"
            />
            <span v-if="isAdmin" class="kb-card__menu" @click.stop @keydown.stop>
              <KebabMenu
                :items="menuItems(row)"
                label="知识库操作"
                @select="(key) => handleMenu(key, row)"
              />
            </span>
          </div>

          <header class="kb-card__head">
            <h2 class="kb-card__name" :title="row.name">
              <router-link class="kb-card__link" :to="kbDestination(row)">{{ row.name }}</router-link>
            </h2>
            <p class="kb-card__desc" :title="row.description || ''">
              {{ row.description || '暂无描述' }}
            </p>
          </header>

          <div class="kb-card__stats">
            <span v-if="isAdmin && row.metricsError">文档统计加载失败</span>
            <template v-else-if="isAdmin">
              <span><Icon name="file" :size="16" />{{ formatNumber(row.documentCount) }} 份文档</span>
              <span><Icon name="grid" :size="15" />{{ formatNumber(row.chunkCount) }} 个切片</span>
            </template>
            <span v-else>可用于问答</span>
            <span v-if="isAdmin" class="kb-card__date" title="创建日期">{{ formatDate(row.createdAt) }}</span>
          </div>

          <footer class="kb-card__foot">
            <div v-if="isAdmin" class="kb-card__visibility" @click.stop>
              <Switch
                :model-value="Boolean(row.userRetrievable)"
                label="普通用户可检索"
                :disabled="updatingVisibility.has(row.id) || loading"
                @update:model-value="(value) => toggleVisibility(row, value)"
              />
              <span>普通用户可检索</span>
            </div>
            <span v-else class="kb-card__date">{{ formatDate(row.createdAt) }} 创建</span>
            <router-link
              v-if="!isAdmin || row.chunkCount > 0"
              class="kb-card__ask"
              :to="kbDestination(row)"
              :aria-label="`在${row.name}中开始提问`"
            >
              <Icon name="message" :size="17" />开始提问
            </router-link>
            <span v-else class="kb-card__open" aria-hidden="true">管理文档<Icon name="chevron-right" :size="16" /></span>
          </footer>
        </article>
      </div>
    </div>

    <KbCreateDrawer v-model="createOpen" @created="onCreated" />
    <KbShareDrawer v-model="shareOpen" :kb="shareTarget" />
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { docApi, kbApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useKnowledgeBaseOverview } from '@/composables/useKnowledgeBaseOverview'
import { useToast } from '@/composables/useToast'
import { isAdminRole, tokenStore } from '@/utils/auth'
import { summarizeDocuments, roleLabel } from '@/utils/knowledge'
import { formatDate, formatNumber } from '@/utils/format'
import Button from '@/ui/Button.vue'
import Icon from '@/ui/Icon.vue'
import PageHeader from '@/ui/PageHeader.vue'
import IconButton from '@/ui/IconButton.vue'
import Skeleton from '@/ui/Skeleton.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import Switch from '@/ui/Switch.vue'
import KebabMenu from '@/ui/KebabMenu.vue'
import EmptyState from '@/ui/EmptyState.vue'
import LibraryToolbar from '@/components/knowledge/LibraryToolbar.vue'
import LibraryFolder from '@/components/knowledge/LibraryFolder.vue'
import libraryArt from '@/assets/paper-library.webp'
import searchArt from '@/assets/paper-search.webp'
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
const toolbarRef = ref(null)
const healthFilter = ref('all')
const compact = ref(false)
const updatingVisibility = reactive(new Set())
const createOpen = ref(false)
const shareOpen = ref(false)
const shareTarget = ref(null)

const isAdmin = computed(() => isAdminRole(tokenStore.getUser()?.role))

const allHealthOptions = [
  { value: 'all', label: '全部状态' },
  { value: 'searchable', label: '已有切片' },
  { value: 'empty', label: '暂无文档' },
  { value: 'anomaly', label: '索引异常' }
]
const healthOptions = computed(() => isAdmin.value
  ? allHealthOptions
  : [{ value: 'all', label: '全部知识库' }])

const filteredKbs = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  return knowledgeBases.value.filter((kb) => {
    if (isAdmin.value && healthFilter.value === 'anomaly' && !kb.hasIndexAnomaly) return false
    if (isAdmin.value && healthFilter.value === 'searchable' && !kb.chunkCount) return false
    if (isAdmin.value && healthFilter.value === 'empty' && kb.documentCount !== 0) return false
    if (!keyword) return true
    return `${kb.name} ${kb.description || ''}`.toLowerCase().includes(keyword)
  })
})

const summaryLine = computed(() => {
  const list = knowledgeBases.value
  if (loading.value && !list.length) return '正在读取知识库…'
  if (error.value && !list.length) return ''
  const count = `共 ${formatNumber(list.length)} 个知识库`
  if (!isAdmin.value) return count
  if (list.some((kb) => kb.metricsError)) return `${count}，部分文档统计暂不可用`
  const documents = list.reduce((sum, kb) => sum + kb.documentCount, 0)
  const chunks = list.reduce((sum, kb) => sum + kb.chunkCount, 0)
  return `${count}，${formatNumber(documents)} 份文档，${formatNumber(chunks)} 个切片`
})

function menuItems(kb) {
  const items = []
  if (isAdmin.value) {
    items.push({ key: 'share', label: '成员权限' })
  }
  if (kb.metricsError) {
    items.push({ key: 'retry-metrics', label: '重新统计文档' })
  }
  if (isAdmin.value) {
    items.push({ key: 'delete', label: '删除知识库', danger: true, separatorBefore: true })
  }
  return items
}

async function toggleVisibility(kb, value) {
  if (updatingVisibility.has(kb.id)) return
  updatingVisibility.add(kb.id)
  try {
    await kbApi.updateVisibility(kb.id, Boolean(value))
    updateKb(kb.id, { userRetrievable: Boolean(value) })
    toast.success(value ? '已允许普通用户检索' : '已关闭普通用户检索')
  } catch (error) {
    toast.error(error.message || '更新知识库可见性失败')
  } finally {
    updatingVisibility.delete(kb.id)
  }
}

function onCardClick(kb, event) {
  if (event.target?.closest?.('a, button')) return
  if (window.getSelection?.()?.toString()) return
  router.push(kbDestination(kb))
}

function kbDestination(kb) {
  return isAdmin.value
    ? `/knowledge/${kb.id}`
    : { path: '/', query: { kb: kb.id } }
}

function resetFilters() {
  query.value = ''
  healthFilter.value = 'all'
}

function onCreated() {
  resetFilters()
  load()
}

async function handleMenu(command, kb) {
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
  container-type: inline-size;
  max-width: 1200px;
  margin: 0 auto;
  padding: 36px clamp(20px, 3vw, 44px) 48px;
}

.page-header {
  padding: 0 0 30px;
  border-bottom: 0;
}

.knowledge-page :deep(.page-header__title) {
  font-size: var(--text-title);
}

.knowledge-page :deep(.page-header__desc) {
  font-size: var(--text-base);
}

.view-switch {
  display: flex;
  padding: 2px;
  gap: 2px;
  background: var(--surface-2);
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
}

.view-switch .ui-icon-btn {
  height: 30px;
}

.view-switch .is-active {
  color: var(--accent);
  background: var(--surface-3);
  box-shadow: var(--elevation-1);
}

.knowledge-error {
  margin-bottom: 16px;
}

.knowledge-empty {
  min-height: min(46vh, 420px);
}

.kb-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 305px), 1fr));
  gap: 18px;
}

.kb-card {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  grid-template-areas:
    'folder tags'
    'head head'
    'stats stats'
    'foot foot';
  grid-template-rows: auto 1fr auto auto;
  gap: 15px;
  min-width: 0;
  padding: 20px 20px 12px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-xl);
  background: var(--surface-3);
  box-shadow: var(--elevation-1);
  cursor: pointer;
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

.kb-card:not(.is-skeleton):is(:hover, :focus-within) {
  --folder-lift: -4px;
  --folder-skew: -12deg;
  border-color: color-mix(in srgb, var(--accent) 35%, var(--stroke-default));
  box-shadow: var(--elevation-2);
}

.kb-card.is-skeleton {
  display: flex;
  align-items: center;
  min-height: 216px;
  cursor: default;
}

.library-folder {
  grid-area: folder;
}

.kb-card__tags {
  grid-area: tags;
  display: flex;
  justify-content: flex-end;
  align-items: center;
  align-self: start;
  flex-wrap: wrap;
  gap: 8px;
  min-height: 30px;
  margin-top: -4px;
}

.kb-card__menu {
  display: inline-flex;
  margin-right: -8px;
}

.kb-role {
  padding: 2px 7px;
  border-radius: var(--radius-xs);
  color: var(--content-secondary);
  background: var(--surface-2);
  font-size: var(--text-xs);
}

.kb-card__head {
  grid-area: head;
  min-width: 0;
}

.kb-card__name {
  font-size: var(--text-subhead);
  font-weight: var(--weight-semibold);
  line-height: 1.4;
}

.kb-card__link {
  display: block;
  width: fit-content;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  border-radius: var(--radius-xs);
}

.kb-card__desc {
  display: -webkit-box;
  overflow: hidden;
  margin-top: 5px;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow-wrap: anywhere;
  color: var(--content-muted);
  font-size: var(--text-base);
  line-height: 1.55;
}

.kb-card__stats {
  grid-area: stats;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 14px;
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.kb-card__stats > span,
.kb-card__ask,
.kb-card__open {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.kb-card__stats .kb-card__date {
  margin-left: auto;
}

.kb-card__foot {
  grid-area: foot;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 11px;
  border-top: 1px solid var(--stroke-subtle);
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.kb-card__ask,
.kb-card__open {
  min-height: 32px;
  font-weight: var(--weight-medium);
  font-size: var(--text-base);
  white-space: nowrap;
}

.kb-card__ask {
  color: var(--accent);
  padding: 0 8px;
  margin-right: -8px;
  border-radius: var(--radius-sm);
}

.kb-card__ask:hover {
  background: var(--accent-soft);
}

.kb-card__open {
  color: var(--content-secondary);
}

.kb-card__visibility {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: default;
}

@container (min-width: 660px) {
  .kb-grid.is-compact {
    grid-template-columns: 1fr;
    gap: 0;
  }

  .is-compact .kb-card {
    grid-template-columns: 50px minmax(0, 1fr) 180px auto 118px;
    grid-template-rows: auto;
    grid-template-areas: 'folder head stats foot tags';
    align-items: center;
    padding: 14px;
    border: 0;
    border-bottom: 1px solid var(--stroke-subtle);
    border-radius: 0;
    background: transparent;
    box-shadow: none;
  }

  .is-compact .library-folder {
    scale: .84;
    transform-origin: left center;
  }

  .is-compact .kb-card:is(:hover, :focus-within) {
    background: var(--surface-2);
    box-shadow: none;
  }

  .is-compact .kb-card__tags {
    align-self: center;
    margin: 0;
  }

  .is-compact .kb-card__tags:has(.ui-status-badge) .kb-role {
    display: none;
  }

  .is-compact .kb-card__name {
    font-size: var(--text-md);
  }

  .is-compact .kb-card__desc {
    margin-top: 3px;
    -webkit-line-clamp: 1;
  }

  .is-compact .kb-card__foot {
    padding: 0;
    border: 0;
    gap: 20px;
  }

  .is-compact .kb-card__date {
    display: none;
  }
}

@container (min-width: 660px) and (max-width: 840px) {
  .is-compact .kb-card {
    grid-template-columns: 50px minmax(0, 1fr) auto 118px;
    grid-template-areas:
      'folder head foot tags'
      'folder stats foot tags';
    row-gap: 4px;
  }

  .is-compact .kb-card__desc {
    display: none;
  }
}

@container (max-width: 659px) {
  .view-switch {
    display: none;
  }
}

@media (max-width: 720px) {
  .knowledge-page {
    padding: 22px 16px 30px;
  }

  .page-header {
    padding-bottom: 20px;
  }

  .has-actions .page-header {
    position: relative;
  }

  .has-actions :deep(.page-header__actions) {
    position: absolute;
    right: 0;
    top: 0;
  }

  .has-actions :deep(.page-header__desc) {
    margin-top: 5px;
    font-size: var(--text-sm);
  }

  .kb-grid {
    gap: 14px;
  }

  .kb-card {
    padding: 16px 16px 10px;
    gap: 12px;
  }
}
</style>
