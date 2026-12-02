<template>
  <Drawer
    :model-value="modelValue"
    :title="detail?.name || '文档详情'"
    width="min(960px, 88vw)"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #eyebrow>
      <span class="drawer-note">原文、切片与 PDF 预览</span>
    </template>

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
      <DescriptionList :items="metaItems" />

      <Segmented v-model="activeTab" :options="tabs" label="文档详情视图" class="detail-tabs" />

      <section v-if="activeTab === 'content'" class="detail-panel">
        <pre v-if="detail.content" class="detail-text">{{ detail.content }}</pre>
        <EmptyState
          v-else
          title="暂无原文内容"
          description="文档解析完成后，原文会自动填充到这里。"
        />
      </section>

      <section v-else-if="activeTab === 'chunks'" ref="chunkListRef" class="detail-panel">
        <div v-if="detail.chunks?.length" class="chunk-list">
          <article
            v-for="chunk in detail.chunks"
            :key="chunk.chunkIndex"
            :data-chunk-index="chunk.chunkIndex"
            class="chunk-card"
            :class="{ 'is-highlighted': isHighlightedChunk(chunk.chunkIndex) }"
          >
            <header class="chunk-head">
              <span class="chunk-index">#{{ chunk.chunkIndex }}</span>
              <span v-if="chunk.page" class="chunk-meta">第 {{ chunk.page }} 页</span>
              <span v-if="chunk.section" class="chunk-meta" :title="chunk.section">{{ chunk.section }}</span>
              <span v-if="chunk.paragraphIndex" class="chunk-meta">段落 {{ chunk.paragraphIndex }}</span>
              <span v-if="chunk.tokenEstimate" class="chunk-tokens">~{{ chunk.tokenEstimate }} tokens</span>
            </header>
            <p class="chunk-text">{{ chunk.chunkText }}</p>
          </article>
        </div>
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
import { computed, defineAsyncComponent, nextTick, ref, watch } from 'vue'
import { docApi } from '@/api'
import { documentStatusMeta } from '@/utils/knowledge'
import { formatDate, formatNumber } from '@/utils/format'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import DescriptionList from '@/ui/DescriptionList.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'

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

let loadEpoch = 0

const isPdf = computed(() => String(detail.value?.fileType || '').toLowerCase() === 'pdf')
const previewPage = computed(() => Math.max(1, Math.trunc(Number(props.initialPage) || 1)))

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

async function scrollHighlightedChunk() {
  if (activeTab.value !== 'chunks' || props.highlightChunkIndex === null || props.highlightChunkIndex === undefined) {
    return
  }
  await nextTick()
  const card = chunkListRef.value?.querySelector(`[data-chunk-index="${props.highlightChunkIndex}"]`)
  card?.scrollIntoView?.({ block: 'center', behavior: 'smooth' })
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
    { label: '切片', value: `${formatNumber(detail.value.chunkCount || 0)} 个`, mono: true },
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

  try {
    const response = await docApi.getDetail(props.docId)
    if (current !== loadEpoch) return
    detail.value = response.data
    activeTab.value = resolveInitialTab(response.data)
    await scrollHighlightedChunk()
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
  () => [props.modelValue, props.docId],
  ([open]) => {
    if (open) load()
  }
)

watch(
  () => [props.initialTab, props.highlightChunkIndex],
  () => {
    if (!props.modelValue || !detail.value) return
    activeTab.value = resolveInitialTab(detail.value)
    scrollHighlightedChunk()
  }
)
</script>

<style scoped>
.drawer-note {
  font-size: var(--text-xs);
  color: var(--content-muted);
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
  gap: 16px;
}

.detail-tabs {
  align-self: flex-start;
}

.detail-panel {
  min-height: 200px;
}

.detail-text {
  max-height: calc(100vh - 300px);
  margin: 0;
  padding: 16px 18px;
  overflow: auto;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-sunken);
  color: var(--content-primary);
  font-family: var(--font-sans);
  font-size: var(--text-md);
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.chunk-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: calc(100vh - 300px);
  overflow: auto;
}

.chunk-card {
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
  content-visibility: auto;
  contain-intrinsic-size: auto 120px;
}

.chunk-card.is-highlighted {
  border-color: color-mix(in srgb, var(--accent) 55%, transparent);
  background: var(--accent-soft);
}

.chunk-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 6px;
}

.chunk-index {
  color: var(--accent);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.chunk-meta {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 220px;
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
  color: var(--content-secondary);
  font-size: var(--text-base);
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.detail-panel--preview {
  min-height: 320px;
}
</style>