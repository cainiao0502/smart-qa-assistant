<template>
  <div class="message-actions" :class="{ 'has-rating': feedbackRating(message) !== 0 }">
    <button
      v-if="message.runId"
      type="button"
      class="action-btn"
      @click="$emit('open-run', message)"
    >
      <svg width="13" height="13" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <path d="M3 3.5h10M3 8h10M3 12.5h6" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
      </svg>
      运行详情
    </button>
    <button
      v-if="message.references?.length"
      type="button"
      class="action-btn"
      @click="$emit('open-sources', message)"
    >
      <svg width="13" height="13" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <path d="M6.2 9.8a3.2 3.2 0 0 0 4.5 0l2-2a3.2 3.2 0 0 0-4.5-4.5l-1 1" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" />
        <path d="M9.8 6.2a3.2 3.2 0 0 0-4.5 0l-2 2a3.2 3.2 0 0 0 4.5 4.5l1-1" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" />
      </svg>
      来源 {{ message.references.length }}
    </button>
    <button type="button" class="action-btn" @click="$emit('copy', message.content)">
      <svg width="13" height="13" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <rect x="5.2" y="2.6" width="8" height="9.4" rx="1.4" stroke="currentColor" stroke-width="1.3" />
        <path d="M10.6 2.6V1.8c0-.5-.4-.8-.8-.8H3.4c-.5 0-.8.4-.8.8v9.4c0 .5.4.8.8.8h1.8" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" />
      </svg>
      复制
    </button>
    <button
      v-if="message.runId"
      type="button"
      class="action-btn"
      :class="{ active: feedbackRating(message) === 1 }"
      :aria-pressed="feedbackRating(message) === 1"
      @click="$emit('feedback', message, 1)"
    >
      有帮助
    </button>
    <button
      v-if="message.runId"
      type="button"
      class="action-btn"
      :class="{ active: feedbackRating(message) === -1 }"
      :aria-pressed="feedbackRating(message) === -1"
      @click="$emit('feedback', message, -1)"
    >
      没帮助
    </button>
  </div>
</template>

<script setup>
defineProps({
  message: { type: Object, required: true },
  feedbackRating: { type: Function, required: true }
})

defineEmits(['open-run', 'open-sources', 'copy', 'feedback'])
</script>

<style scoped>
.message-actions {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-top: 8px;
  opacity: 0;
  transition: opacity var(--dur-hover) var(--ease-standard);
}

.message-row:hover .message-actions,
.message-actions:focus-within,
.message-actions.has-rating {
  opacity: 1;
}

.action-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 26px;
  padding: 0 8px;
  border: 1px solid transparent;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard);
}

.action-btn:hover {
  background: var(--surface-2);
  color: var(--content-primary);
}

.action-btn.active {
  background: var(--accent-soft);
  color: var(--accent);
}

@media (max-width: 600px) {
  .message-actions {
    opacity: 1;
  }

  .action-btn {
    height: 30px;
  }
}
</style>