<template>
  <div
    class="message-bubble markdown-body"
    :class="{ 'is-streaming': streaming, 'is-clarify': clarify }"
    @click="onBodyClick"
    v-html="html"
  ></div>
</template>

<script setup>
import { computed } from 'vue'
import { linkifyCitationsHtml, parseCitationHref } from '@/utils/citations'

const props = defineProps({
  content: { type: String, default: '' },
  streaming: Boolean,
  clarify: Boolean,
  references: { type: Array, default: () => [] },
  renderMarkdown: { type: Function, required: true },
  renderStreamMarkdown: { type: Function, required: true }
})

const emit = defineEmits(['open-reference'])

const html = computed(() => {
  if (!props.content) return ''
  const rendered = props.streaming
    ? props.renderStreamMarkdown(props.content)
    : props.renderMarkdown(props.content)
  return linkifyCitationsHtml(rendered, props.references)
})

function onBodyClick(event) {
  const link = event?.target?.closest?.('a.md-cite-link')
  if (!link) return
  const index = parseCitationHref(link.getAttribute('href') || '')
  if (index < 0) return
  const ref = props.references?.[index]
  if (!ref) return
  event.preventDefault()
  emit('open-reference', ref)
}
</script>

<style scoped>
.markdown-body {
  min-width: 0;
  max-width: 100%;
  font-size: var(--text-body);
  line-height: 1.75;
  color: var(--content-primary);
  word-break: break-word;
}

.markdown-body :deep(.md-cite-link) {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 0 5px;
  margin: 0 2px;
  border-radius: var(--radius-xs);
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 0.9em;
  font-weight: var(--weight-medium);
  text-decoration: none;
  cursor: pointer;
}

.markdown-body :deep(.md-cite-link:hover) {
  background: color-mix(in srgb, var(--accent) 18%, transparent);
}

.markdown-body :deep(.md-cite-page) {
  padding: 0 4px;
  border-radius: 3px;
  background: color-mix(in srgb, var(--accent) 16%, transparent);
  font-family: var(--font-mono);
  font-size: 0.78em;
}

.markdown-body.is-clarify {
  color: var(--content-secondary);
}

.markdown-body :deep(p) {
  margin: 0 0 10px;
}

.markdown-body :deep(p:last-child) {
  margin-bottom: 0;
}

.markdown-body :deep(h1),
.markdown-body :deep(h2),
.markdown-body :deep(h3),
.markdown-body :deep(h4) {
  margin: 20px 0 10px;
  font-weight: var(--weight-semibold);
  line-height: 1.4;
  color: var(--content-primary);
}

.markdown-body :deep(h1) {
  font-size: var(--text-title);
}

.markdown-body :deep(h2) {
  font-size: var(--text-heading);
}

.markdown-body :deep(h3) {
  font-size: var(--text-subhead);
}

.markdown-body :deep(h4) {
  font-size: var(--text-body);
}

.markdown-body :deep(h1:first-child),
.markdown-body :deep(h2:first-child),
.markdown-body :deep(h3:first-child) {
  margin-top: 0;
}

.markdown-body :deep(ul),
.markdown-body :deep(ol) {
  margin: 0 0 10px;
  padding-left: 22px;
}

.markdown-body :deep(li) {
  margin: 5px 0;
  padding-left: 2px;
}

.markdown-body :deep(li::marker) {
  color: var(--accent-strong);
  font-weight: var(--weight-medium);
}

.markdown-body :deep(li > p) {
  margin: 0;
}

.markdown-body :deep(a) {
  color: var(--accent);
  text-decoration: underline;
  text-underline-offset: 2px;
}

.markdown-body :deep(strong) {
  font-weight: var(--weight-semibold);
}

.markdown-body :deep(blockquote) {
  margin: 12px 0;
  padding: 8px 14px;
  border-left: 3px solid color-mix(in srgb, var(--accent) 45%, transparent);
  border-radius: 0 var(--radius-xs) var(--radius-xs) 0;
  background: var(--accent-soft);
  color: var(--content-secondary);
}

.markdown-body :deep(code) {
  padding: 1px 5px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
  color: var(--content-primary);
  font-family: var(--font-mono);
  font-size: 0.88em;
}

.markdown-body :deep(pre) {
  margin: 12px 0;
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-2);
  overflow-x: auto;
  scrollbar-width: thin;
  tab-size: 4;
}

.markdown-body :deep(pre code) {
  padding: 0;
  background: transparent;
  font-size: 12.5px;
  line-height: 1.65;
}

.markdown-body :deep(.md-table-wrap) {
  max-width: 100%;
  margin: 12px 0;
  overflow-x: auto;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-sm);
  scrollbar-width: thin;
  font-variant-numeric: tabular-nums;
}

.markdown-body :deep(.md-table-wrap table) {
  margin: 0;
  border-style: hidden;
  word-break: normal;
  overflow-wrap: anywhere;
}

.markdown-body :deep(.md-table-wrap :is(th, td)) {
  min-width: 6em;
  padding: 9px 12px;
  border-color: var(--stroke-subtle);
  vertical-align: top;
}

.markdown-body :deep(.md-table-wrap tbody tr:hover) {
  background: var(--accent-soft);
}

.markdown-body :deep(table) {
  width: 100%;
  margin: 12px 0;
  border-collapse: collapse;
  font-size: 13.5px;
}

.markdown-body :deep(th),
.markdown-body :deep(td) {
  padding: 7px 10px;
  border: 1px solid var(--stroke-default);
  text-align: left;
}

.markdown-body :deep(th) {
  background: var(--surface-2);
  font-weight: var(--weight-semibold);
}

.markdown-body :deep(hr) {
  margin: 18px 0;
  border: 0;
  border-top: 1px solid var(--stroke-subtle);
}

.markdown-body :deep(img) {
  max-width: 100%;
  border-radius: var(--radius-sm);
}

.markdown-body :deep(.stream-cursor) {
  display: inline-block;
  width: 6px;
  height: 1.05em;
  margin-left: 2px;
  border-radius: var(--radius-xs);
  vertical-align: -0.12em;
  background: var(--accent);
  animation: stream-cursor-blink 1s ease-in-out infinite;
}

.markdown-body :deep(.hljs) {
  display: inline;
  padding: 0;
  background: transparent;
  color: var(--content-primary);
}

:global([data-theme="dark"] .markdown-body .hljs :is(.hljs-keyword, .hljs-selector-tag, .hljs-doctag)) {
  color: #ff9b9b;
}

:global([data-theme="dark"] .markdown-body .hljs :is(.hljs-string, .hljs-regexp, .hljs-attr)) {
  color: #9bdec4;
}

:global([data-theme="dark"] .markdown-body .hljs :is(.hljs-literal, .hljs-number, .hljs-built_in, .hljs-title, .hljs-variable, .hljs-type, .hljs-attribute)) {
  color: #b5c9ff;
}

:global([data-theme="dark"] .markdown-body .hljs :is(.hljs-comment, .hljs-quote)) {
  color: var(--content-muted);
}

@media (prefers-reduced-motion: reduce) {
  .markdown-body :deep(.stream-cursor) {
    animation: none;
    opacity: 0.7;
  }
}
</style>
