<template>
  <div v-if="message.role === 'assistant' && references.length" class="reference-panel" :class="{ open: panelOpen }">
    <div class="reference-toolbar">
      <button
        type="button"
        class="reference-header"
        :aria-controls="panelId"
        :aria-expanded="panelOpen"
        @click="panelOpen = !panelOpen"
      >
        <Icon name="book" :size="18" />
        <span v-if="standalone">{{ references.length }} 条摘录</span>
        <template v-else>
          <span>参考来源</span>
          <span class="ref-count">{{ references.length }} 条</span>
        </template>
        <Icon class="ref-chevron" name="chevron-right" :size="14" />
      </button>
      <button v-if="panelOpen && references.length > 1" type="button" class="toggle-all" @click="toggleAll">
        {{ allExpanded ? '全部收起' : '全部展开' }}
      </button>
    </div>
    <div :id="panelId" ref="list" class="reference-body" :inert="!panelOpen" :aria-hidden="!panelOpen">
      <div class="reference-body-inner">
        <article
          v-for="(reference, refIndex) in references"
          :key="refIndex"
          class="reference-item"
          :class="{ expanded: expandedItems.has(refIndex) }"
        >
          <div class="item-head-wrap">
            <button
              type="button"
              class="item-head"
              :aria-expanded="expandedItems.has(refIndex)"
              :aria-controls="`${panelId}-${refIndex}`"
              :disabled="!panelOpen"
              @click="toggleItem(refIndex)"
              @keydown.up.prevent="focusHeading(refIndex - 1)"
              @keydown.down.prevent="focusHeading(refIndex + 1)"
              @keydown.home.prevent="focusHeading(0)"
              @keydown.end.prevent="focusHeading(references.length - 1)"
            >
              <span class="item-index">{{ refIndex + 1 }}</span>
              <span class="item-info">
                <span class="item-name" :title="documentName(reference)">{{ documentName(reference) }}</span>
                <span v-if="!expandedItems.has(refIndex)" class="item-preview">
                  {{ reference.section || reference.chunkText }}
                </span>
              </span>
              <Icon class="item-chevron" name="chevron-right" :size="14" />
            </button>
            <button
              v-if="reference.docId"
              type="button"
              class="item-jump-btn"
              :disabled="!panelOpen"
              :aria-label="`查看${documentName(reference)}${reference.page ? '第 ' + reference.page + ' 页' : '原文'}`"
              @click="$emit('open-source', reference)"
            >
              <span>{{ reference.page ? `第 ${reference.page} 页` : '查看原文' }}</span>
              <Icon name="external" :size="14" />
            </button>
          </div>
          <div
            :id="`${panelId}-${refIndex}`"
            class="item-body"
            :inert="!expandedItems.has(refIndex)"
            :aria-hidden="!expandedItems.has(refIndex)"
          >
            <div class="item-body-inner">
              <p v-if="reference.section" class="item-section">{{ reference.section }}</p>
              <blockquote v-if="reference.chunkText" class="item-text">{{ reference.chunkText }}</blockquote>
              <div class="item-meta">
                <span v-if="reference.fileType">{{ reference.fileType.toUpperCase() }}</span>
                <span v-if="reference.score != null">相关度 {{ formatScore(reference.score) }}</span>
                <span v-if="reference.rerankScore != null">重排 {{ formatScore(reference.rerankScore) }}</span>
                <button
                  v-if="reference.chunkText"
                  type="button"
                  class="item-copy"
                  :disabled="!panelOpen || !expandedItems.has(refIndex)"
                  :aria-label="`复制第 ${refIndex + 1} 条摘录`"
                  @click="copyMessage(reference.chunkText)"
                >
                  <Icon name="copy" :size="16" />
                  复制摘录
                </button>
              </div>
              <p v-if="reference.hitReason" class="item-reason">{{ reference.hitReason }}</p>
            </div>
          </div>
        </article>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, useId, watch } from 'vue'
import Icon from '@/ui/Icon.vue'
import { copyMessage } from '@/utils/chatActions'

const props = defineProps({
  message: { type: Object, required: true },
  standalone: Boolean
})

defineEmits(['open-source'])

const references = computed(() => {
  if (Array.isArray(props.message.references)) return props.message.references
  if (typeof props.message.referencesJson === 'string' && props.message.referencesJson !== 'null') {
    try {
      const parsed = JSON.parse(props.message.referencesJson)
      return Array.isArray(parsed) ? parsed : []
    } catch { return [] }
  }
  return []
})

const panelId = useId()
const list = ref(null)
const panelOpen = ref(true)
const expandedItems = ref(new Set([0]))
const allExpanded = computed(() => references.value.every((_, index) => expandedItems.value.has(index)))

watch(references, () => {
  panelOpen.value = true
  expandedItems.value = new Set([0])
})

function documentName(reference) {
  return reference.documentName || (reference.docId ? `文档 #${reference.docId}` : '引用片段')
}

function focusHeading(index) {
  const headings = list.value.querySelectorAll('.item-head')
  headings[(index + headings.length) % headings.length].focus()
}

function toggleItem(index) {
  if (expandedItems.value.has(index)) expandedItems.value.delete(index)
  else expandedItems.value.add(index)
}

function toggleAll() {
  expandedItems.value = allExpanded.value ? new Set() : new Set(references.value.keys())
}

function formatScore(score) {
  return Number(score).toFixed(3)
}
</script>

<style scoped>
.reference-toolbar,
.reference-panel button,
.item-head-wrap,
.item-meta {
  display: flex;
  align-items: center;
}

.reference-panel button {
  border: 0;
  background: transparent;
  border-radius: var(--radius-sm);
  padding: 0;
  font: inherit;
  gap: 6px;
  text-align: left;
  cursor: pointer;
  transition: color var(--dur-hover), background var(--dur-hover);
}

.reference-panel button:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}

.reference-panel .reference-header {
  min-height: 40px;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.reference-header :first-child {
  color: var(--accent);
}

.ref-count,
.item-preview,
.item-meta,
.item-reason {
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-normal);
  font-variant-numeric: tabular-nums;
}

.item-chevron,
.ref-chevron {
  color: var(--content-muted);
  transition: transform var(--dur-pop) var(--ease-standard);
}

.reference-panel.open .ref-chevron,
.reference-item.expanded .item-chevron {
  transform: rotate(90deg);
}

.reference-panel .toggle-all,
.reference-panel .item-copy,
.reference-panel .item-jump-btn {
  flex: none;
  min-height: 32px;
  margin-left: auto;
  padding: 0 7px;
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  color: var(--content-secondary);
  gap: 4px;
  white-space: nowrap;
}

.reference-panel .item-jump-btn {
  color: var(--accent-strong);
  background: var(--accent-soft);
}

.reference-panel button:hover {
  color: var(--accent-strong);
}

.reference-panel .item-jump-btn:hover,
.reference-panel .item-copy:hover,
.reference-panel .toggle-all:hover {
  background: var(--accent-soft-hover);
}

.reference-body,
.item-body {
  display: grid;
  grid-template-rows: 0fr;
  grid-template-columns: minmax(0, 1fr);
  transition: grid-template-rows var(--dur-pop) var(--ease-standard);
}

.reference-panel.open .reference-body,
.reference-item.expanded .item-body {
  grid-template-rows: 1fr;
}

.reference-body-inner,
.item-body-inner {
  min-height: 0;
  overflow: hidden;
}

.reference-item {
  border-top: 1px solid var(--stroke-subtle);
}

.item-head-wrap {
  gap: 8px;
}

.reference-panel .item-head {
  flex: 1;
  min-width: 0;
  min-height: 52px;
  padding: 10px 0;
  gap: 8px;
  color: var(--content-primary);
  font-weight: var(--weight-semibold);
  font-size: var(--text-base);
}

.item-index {
  flex: none;
  display: grid;
  place-items: center;
  min-width: 24px;
  height: 24px;
  padding-inline: 4px;
  border-radius: var(--radius-xs);
  background: var(--surface-2);
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.reference-item.expanded .item-index,
.item-head:hover .item-index {
  color: var(--accent-contrast);
  background: var(--accent);
}

.item-info {
  display: grid;
  min-width: 0;
  flex: 1;
  gap: 2px;
}

.item-preview,
.reference-item:not(.expanded) .item-name {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.item-name,
.item-section,
.item-reason,
.item-meta,
.item-text {
  overflow-wrap: anywhere;
}

.item-section {
  margin: 0 0 6px;
  font-size: var(--text-sm);
  color: var(--content-secondary);
}

.item-text {
  margin: 0;
  border-left: 3px solid color-mix(in srgb, var(--accent) 55%, transparent);
  padding: 10px 13px;
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
  background: var(--surface-2);
  color: var(--content-primary);
  white-space: pre-wrap;
  font-size: var(--text-base);
  line-height: 1.8;
}

.item-meta {
  flex-wrap: wrap;
  gap: 2px 12px;
  margin: 5px 0 8px;
}

.item-meta:empty {
  display: none;
}

.item-reason {
  margin: 0 0 12px;
}

@media (max-width: 480px) {
  .reference-item.expanded .item-head-wrap {
    display: grid;
    grid-template-columns: 1fr auto;
    align-items: start;
    gap: 0;
    padding-block: 8px;
  }

  .reference-item.expanded .item-head {
    display: grid;
    grid-template-columns: auto auto 1fr;
    grid-column: 1 / -1;
    grid-row: 1;
    padding: 0;
    row-gap: 5px;
  }

  .reference-item.expanded .item-index {
    margin-block: 8px;
  }

  .reference-item.expanded .item-info {
    grid-column: 1 / -1;
    grid-row: 2;
  }

  .reference-item.expanded .item-jump-btn {
    grid-column: 2;
    grid-row: 1;
    position: relative;
  }
}

@media (pointer: coarse) {
  .reference-panel .item-jump-btn,
  .reference-panel .item-copy,
  .reference-panel .toggle-all {
    min-height: 40px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .reference-body,
  .item-body,
  .ref-chevron,
  .item-chevron,
  .reference-panel button {
    transition: none;
  }
}
</style>
