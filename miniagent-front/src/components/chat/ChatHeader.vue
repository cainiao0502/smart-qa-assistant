<template>
  <header class="chat-header">
    <div class="chat-heading">
      <h1 class="chat-title" :title="title">{{ title }}</h1>
    </div>

    <div class="chat-actions">
      <button type="button" class="chat-action" @click="$emit('new-chat')">
        <Icon name="plus" :size="14" />
        <span>新对话</span>
      </button>
    </div>
  </header>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'

defineProps({
  title: { type: String, default: '新对话' }
})

defineEmits(['new-chat'])
</script>

<style scoped>
.chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex: none;
  min-height: 52px;
  padding: 10px 24px;
  border-bottom: 1px solid var(--stroke-subtle);
  background: var(--surface-1);
}

.chat-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.chat-title {
  max-width: min(56vw, 620px);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.008em;
  color: var(--content-primary);
}

.chat-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.chat-action {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-sm);
  background: var(--surface-3);
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.chat-action:hover {
  border-color: color-mix(in srgb, var(--accent) 30%, var(--stroke-default));
  color: var(--accent);
}

.chat-action:active {
  transform: scale(0.97);
}

@media (max-width: 720px) {
  .chat-header {
    padding: 8px 14px;
    gap: 8px;
  }

  .chat-title {
    max-width: 56vw;
  }

  .chat-action {
    width: 32px;
    padding: 0;
    justify-content: center;
  }

  .chat-action span {
    display: none;
  }
}
</style>
