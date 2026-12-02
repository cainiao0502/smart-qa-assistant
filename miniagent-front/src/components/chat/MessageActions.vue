<template>
  <div class="message-actions" :class="{ 'has-rating': feedbackRating(message) !== 0 }">
    <button
      v-if="message.runId"
      type="button"
      class="action-btn"
      @click="$emit('open-run', message)"
    >
      <Icon name="list" :size="13" />
      运行详情
    </button>
    <button
      v-if="message.references?.length"
      type="button"
      class="action-btn"
      @click="$emit('open-sources', message)"
    >
      <Icon name="link" :size="13" />
      来源 {{ message.references.length }}
    </button>
    <button type="button" class="action-btn" @click="$emit('copy', message.content)">
      <Icon name="copy" :size="13" />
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
import Icon from '@/ui/Icon.vue'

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