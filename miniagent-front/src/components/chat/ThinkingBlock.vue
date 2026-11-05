<template>
  <div v-if="active" class="thinking-block" :class="{ 'is-fading': transitioning }">
    <button
      type="button"
      class="thinking-toggle"
      :aria-expanded="expanded"
      :aria-controls="content ? contentId : undefined"
      @click="expanded = !expanded"
    >
      <span class="thinking-spinner" aria-hidden="true">
        <svg width="14" height="14" viewBox="0 0 16 16" fill="none">
          <circle cx="8" cy="8" r="6" stroke="currentColor" stroke-width="1.6" stroke-dasharray="3.2 2.4" />
        </svg>
      </span>
      <span class="thinking-label">
        深度思考中<template v-if="showEllipsis">…</template>
      </span>
      <span v-if="content" class="thinking-hint">{{ content.length }} 字</span>
      <svg
        v-if="content"
        class="thinking-chevron"
        :class="{ 'is-open': expanded }"
        width="12"
        height="12"
        viewBox="0 0 12 12"
        fill="none"
        aria-hidden="true"
      >
        <path d="M2.5 4.5 6 8l3.5-3.5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
    </button>
    <p v-if="content && !expanded" class="thinking-preview">{{ previewText }}</p>
    <div v-if="content && expanded" :id="contentId" class="thinking-content">{{ content }}</div>
  </div>
</template>

<script setup>
import { computed, ref, useId } from 'vue'

const props = defineProps({
  active: Boolean,
  content: { type: String, default: '' },
  showEllipsis: Boolean,
  transitioning: Boolean
})

const expanded = ref(false)
const contentId = useId()

const previewText = computed(() => {
  const text = String(props.content || '').trim()
  if (!text) return ''
  const lines = text.split(/\r?\n/).filter((line) => line.trim())
  const lastLine = lines[lines.length - 1] || text
  return lastLine.length > 120 ? `${lastLine.slice(0, 120)}…` : lastLine
})
</script>

<style scoped>
.thinking-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-width: 720px;
  margin-bottom: 10px;
  transition: opacity var(--dur-pop) var(--ease-standard);
}

.thinking-block.is-fading {
  opacity: 0;
}

.thinking-toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  align-self: flex-start;
  padding: 5px 10px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-pill);
  background: var(--surface-1);
  color: var(--content-secondary);
  font-size: var(--text-sm);
  cursor: pointer;
}

.thinking-toggle:hover {
  background: var(--surface-2);
  color: var(--content-primary);
}

.thinking-spinner {
  display: inline-flex;
  color: var(--accent);
  animation: thinking-spin 1.6s linear infinite;
}

.thinking-label {
  font-weight: var(--weight-medium);
}

.thinking-hint {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.thinking-chevron {
  color: var(--content-muted);
  transition: transform var(--dur-hover) var(--ease-standard);
}

.thinking-chevron.is-open {
  transform: rotate(180deg);
}

.thinking-preview {
  max-width: 640px;
  margin: 0;
  padding-left: 10px;
  border-left: 2px solid color-mix(in srgb, var(--accent) 24%, transparent);
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.6;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.thinking-content {
  max-height: 220px;
  padding: 10px 12px;
  border-left: 2px solid color-mix(in srgb, var(--accent) 30%, transparent);
  border-radius: 0 var(--radius-xs) var(--radius-xs) 0;
  background: var(--surface-1);
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  overflow-y: auto;
}

@media (prefers-reduced-motion: reduce) {
  .thinking-spinner {
    animation: none;
  }
}
</style>