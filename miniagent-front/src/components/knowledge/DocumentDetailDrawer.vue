<template>
  <Drawer
    :model-value="modelValue"
    :title="detail?.name || '文档详情'"
    width="min(960px, 88vw)"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #header-actions>
      <StatusBadge
        v-if="detail"
        :label="documentStatusMeta(detail).label"
        :tone="documentStatusMeta(detail).tone"
      />
    </template>

    <div v-if="loading" class="detail-loading">
      <Skeleton :rows="8" />
    </div>

    <div v-else-if="error" class="detail-error">
      <p>{{ error }}</p>
      <Button variant="ghost" size="sm" @click="load">重试</Button>
    </div>

    <div v-else-if="detail" class="detail-body">
      <DescriptionList :items="metaItems" class="detail-meta" />

      <div class="detail-toolbar">
        <Segmented v-model="activeTab" :options="tabs" label="文档详情视图" />
        <IconButton
          v-if="activeTab === 'content' && detail.content"
          label="复制原文"
          @click="copyMessage(detail.content)"
        >
          <Icon name="copy" :size="18" />
        </IconButton>
        <div v-if="activeTab === 'chunks' && detail.chunks?.length" class="chunk-search">
          <Icon name="search" :size="18" />
          <TextField
            ref="searchRef"
            v-model="chunkQuery"
            placeholder="搜索切片内容或章节"
            aria-label="搜索切片"
            clearable
            @keydown.esc="onSearchEscape"
          >
            <template v-if="chunkQuery.trim()" #suffix>
              <span class="chunk-count" role="status">{{ filteredChunks.length }} 条</span>
            </template>
          </TextField>
        </div>
      </div>

      <section v-if="activeTab === 'content'" class="detail-panel">
        <pre v-if="detail.content" class="detail-text" tabindex="0" aria-label="文档原文">{{ detail.content }}</pre>
        <EmptyState
          v-else
          title="暂无原文内容"
          description="文档解析完成后，原文会自动填充到这里。"
        />
      </section>

      <section v-else-if="activeTab === 'chunks'" class="detail-panel">
        <div v-if="filteredChunks.length" ref="chunkListRef" class="chunk-list" tabindex="0" aria-label="文档切片">
          <article
            v-for="chunk in filteredChunks"
            :key="chunk.chunkIndex"
            :data-chunk-index="chunk.chunkIndex"
            class="chunk-card"
            :class="{ 'is-highlighted': isHighlightedChunk(chunk.chunkIndex) }"
          >
            <header class="chunk-head">
              <span class="chunk-index">#{{ chunk.chunkIndex }}</span>
              <button
                v-if="isPdf && chunk.page"
                type="button"
                class="chunk-page"
                :aria-label="`预览第 ${chunk.page} 页`"
                @click="previewChunk(chunk.page)"
              >
                第 {{ chunk.page }} 页<Icon name="external" :size="13" />
              </button>
              <span v-else-if="chunk.page" class="chunk-meta">第 {{ chunk.page }} 页</span>
              <span v-if="chunk.section" class="chunk-meta" :title="chunk.section">
                <HighlightedText :text="chunk.section" />
              </span>
              <span v-if="chunk.paragraphIndex != null" class="chunk-meta">段落 {{ chunk.paragraphIndex }}</span>
              <span v-if="chunk.tokenEstimate" class="chunk-tokens">~{{ chunk.tokenEstimate }} tokens</span>
              <IconButton
                v-if="chunk.chunkText"
                :label="`复制切片 #${chunk.chunkIndex}`"
                class="chunk-copy"
                size="sm"
                @click="copyMessage(chunk.chunkText)"
              >
                <Icon name="copy" :size="16" />
              </IconButton>
            </header>
            <p class="chunk-text"><HighlightedText :text="chunk.chunkText" /></p>
          </article>
        </div>
        <EmptyState
          v-else-if="chunkQuery.trim()"
          :illustration="searchArt"
          title="没有匹配的切片"
        >
          <template #action>
            <Button variant="secondary" size="sm" @click="clearSearch">清空搜索</Button>
          </template>
        </EmptyState>
        <EmptyState
          v-else
          title="暂无切片数据"
          description="完成索引后，这里会显示每个切片的页码、章节与内容。"
        />
      </section>

      <section v-else class="detail-panel detail-panel--preview">
        <PdfPreview :doc-id="detail.id" :initial-page="previewPage" />
      </section>
    </div>

    <EmptyState
      v-else
      title="没有可展示的文档"
      description="文档可能已被删除，或详情暂时不可用。"
    />
  </Drawer>
</template>

<script setup>
import { computed, defineAsyncComponent, h, ref, watch } from 'vue'
import { docApi } from '@/api'
import searchArt from '@/assets/paper-search.webp'
import { documentStatusMeta } from '@/utils/knowledge'
import { formatDate } from '@/utils/format'
import { copyMessage } from '@/utils/chatActions'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import DescriptionList from '@/ui/DescriptionList.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'
import Icon from '@/ui/Icon.vue'
import IconButton from '@/ui/IconButton.vue'
import TextField from '@/ui/TextField.vue'

const PdfPreview = defineAsyncComponent(() => import('./PdfPreview.vue'))

const props = defineProps({
  modelValue: Boolean,
  docId: { type: [String, Number], default: null },
  kbName: { type: String, default: '知识库' },
  initialTab: { type: String, default: 'content' },
  initialPage: { type: Number, default: 1 },
  highlightChunkIndex: { type: Number, default: null }
})

defineEmits(['update:modelValue'])

const detail = ref(null)
const loading = ref(false)
const error = ref('')
const activeTab = ref('content')
const chunkListRef = ref(null)
const searchRef = ref(null)
const chunkQuery = ref('')
const previewPage = ref(1)

let loadEpoch = 0

const isPdf = computed(() => String(detail.value?.fileType || '').toLowerCase() === 'pdf')
const searchPattern = computed(() => {
  const literal = chunkQuery.value.trim().replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  return literal ? new RegExp(`(${literal})`, 'i') : null
})

const filteredChunks = computed(() => {
  const chunks = detail.value?.chunks || []
  const pattern = searchPattern.value
  if (!pattern) return chunks
  return chunks.filter((chunk) => pattern.test(`${chunk.section || ''} ${chunk.chunkText || ''}`))
})

function HighlightedText({ text }) {
  const pattern = searchPattern.value
  if (!pattern || !text) return text
  return String(text).split(pattern).map((part, index) => index % 2 ? h('mark', part) : part)
}

function clearSearch() {
  chunkQuery.value = ''
  searchRef.value?.focus()
}

function onSearchEscape(event) {
  if (!chunkQuery.value && !event.isComposing) return
  event.stopPropagation()
  if (!event.isComposing) clearSearch()
}

function previewChunk(page) {
  previewPage.value = Number(page)
  activeTab.value = 'preview'
}

function isHighlightedChunk(chunkIndex) {
  return props.highlightChunkIndex !== null
    && props.highlightChunkIndex !== undefined
    && Number(chunkIndex) === Number(props.highlightChunkIndex)
}

function resolveInitialTab(docDetail) {
  const candidate = props.initialTab || 'content'
  const pdf = String(docDetail?.fileType || '').toLowerCase() === 'pdf'
  if (candidate === 'preview' && !pdf) {
    return props.highlightChunkIndex !== null && props.highlightChunkIndex !== undefined
      ? 'chunks'
      : 'content'
  }
  return ['content', 'chunks', 'preview'].includes(candidate) ? candidate : 'content'
}

const tabs = computed(() => {
  const list = [
    { value: 'content', label: '原文' },
    { value: 'chunks', label: `切片 ${detail.value?.chunks?.length || 0}` }
  ]
  if (isPdf.value) {
    list.push({ value: 'preview', label: '预览' })
  }
  return list
})

const metaItems = computed(() => {
  if (!detail.value) return []
  return [
    { label: '类型', value: String(detail.value.fileType || 'unknown').toUpperCase() },
    { label: '知识库', value: props.kbName },
    { label: '创建时间', value: formatDate(detail.value.createdAt) }
  ]
})

async function load() {
  if (!props.docId) return
  const current = ++loadEpoch
  loading.value = true
  error.value = ''
  detail.value = null
  activeTab.value = 'content'
  chunkQuery.value = ''
  previewPage.value = props.initialPage

  try {
    const response = await docApi.getDetail(props.docId)
    if (current !== loadEpoch) return
    detail.value = response.data
    activeTab.value = resolveInitialTab(response.data)
  } catch (loadError) {
    if (current === loadEpoch) {
      error.value = loadError.message || '获取文档详情失败'
    }
  } finally {
    if (current === loadEpoch) {
      loading.value = false
    }
  }
}

watch(
  [() => props.modelValue, () => props.docId],
  ([open]) => {
    if (open) load()
    else loadEpoch += 1
  },
  { immediate: true }
)

watch(
  [() => props.initialTab, () => props.highlightChunkIndex, () => props.initialPage],
  () => {
    if (!props.modelValue || !detail.value) return
    chunkQuery.value = ''
    previewPage.value = props.initialPage
    activeTab.value = resolveInitialTab(detail.value)
  }
)

watch(
  [chunkListRef, () => props.highlightChunkIndex, chunkQuery],
  ([list, index, query]) => {
    if (!list) return
    if (index == null || query.trim()) list.scrollTop = 0
    else list.querySelector(`[data-chunk-index="${index}"]`)?.scrollIntoView({ block: 'center' })
  },
  { flush: 'post' }
)
</script>

<style scoped>
:global(.ui-drawer:has(.detail-body) .ui-drawer__title) {
  display: -webkit-box;
  overflow: hidden;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow-wrap: anywhere;
}

.detail-loading {
  padding: 8px 0;
}

.detail-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid color-mix(in srgb, var(--status-danger) 30%, transparent);
  border-radius: var(--radius-sm);
  background: var(--status-danger-soft);
  color: var(--status-danger);
  font-size: var(--text-base);
}

.detail-body {
  display: flex;
  flex-direction: column;
  height: 100%;
  gap: 14px;
}

.detail-meta {
  display: grid;
  grid-template-columns: minmax(72px, 1fr) minmax(96px, 2fr) minmax(100px, 1fr);
  gap: 12px;
  padding: 12px 16px;
  border: 0;
  border-radius: var(--radius-md);
  background: var(--surface-2);
}

.detail-meta :deep(.ui-desc__row) {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 0;
  border: 0;
}

.detail-meta :deep(.ui-desc__value) {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.detail-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.chunk-search {
  position: relative;
  flex: 1 1 200px;
  max-width: 320px;
  min-width: 0;
}

.chunk-search > .ui-icon {
  position: absolute;
  z-index: 1;
  top: 50%;
  left: 10px;
  transform: translateY(-50%);
  color: var(--content-muted);
  pointer-events: none;
}

.chunk-search :deep(.ui-field__input) {
  padding-left: 34px;
}

.chunk-count {
  white-space: nowrap;
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.detail-panel {
  flex: 1;
  min-height: 180px;
}

.detail-text {
  max-height: 100%;
  margin: 0;
  padding: 18px clamp(16px, 4vw, 40px);
  overflow: auto;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-3);
  color: var(--content-primary);
  font-family: var(--font-sans);
  font-size: var(--text-body);
  line-height: 1.95;
  white-space: pre-wrap;
  word-break: break-word;
}

.chunk-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 100%;
  overflow: auto;
  border-radius: var(--radius-md);
}

.chunk-card {
  padding: 10px 16px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
  flex: none;
  content-visibility: auto;
  contain-intrinsic-size: auto 120px;
}

.chunk-card.is-highlighted {
  border-color: color-mix(in srgb, var(--accent) 55%, transparent);
  background: var(--accent-soft);
  box-shadow: var(--elevation-inset-accent);
}

.chunk-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 6px;
}

.chunk-copy {
  margin-left: auto;
}

.chunk-tokens + .chunk-copy {
  margin-left: 0;
}

.chunk-index {
  color: var(--accent);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.chunk-page {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 6px;
  color: var(--accent);
  background: var(--accent-soft);
  border: 0;
  border-radius: var(--radius-xs);
  cursor: pointer;
  font-size: var(--text-sm);
}

.chunk-page:hover {
  background: var(--accent-soft-hover);
}

.chunk-meta {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: min(100%, 260px);
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.chunk-tokens {
  margin-left: auto;
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.chunk-text {
  color: var(--content-primary);
  font-size: var(--text-base);
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}

.chunk-card :deep(mark) {
  color: var(--accent-strong);
  background: var(--accent-soft-hover);
  border-radius: 3px;
}

.detail-panel--preview {
  min-height: 240px;
}

@media (max-width: 540px) {
  .detail-body {
    gap: 12px;
  }

  .detail-meta {
    grid-template-columns: 46px minmax(0, 1fr) 86px;
    padding: 12px;
  }

  .detail-meta :deep(.ui-desc__value) {
    font-size: var(--text-sm);
  }

  .detail-toolbar {
    gap: 10px;
  }

  .chunk-search {
    flex-basis: 100%;
    max-width: none;
  }

  .chunk-card {
    padding: 10px 12px 12px;
  }

  .chunk-head {
    gap: 4px 6px;
  }

  .chunk-copy {
    --icon-btn-size: 32px;
  }
}
</style>
