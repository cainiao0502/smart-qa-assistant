<template>
  <header class="chat-header">
    <div class="chat-heading">
      <h1 class="chat-title" :title="title">{{ title }}</h1>
    </div>

    <div class="chat-actions">
      <Button
        variant="secondary"
        size="sm"
        aria-label="新对话"
        @click="$emit('new-chat')"
      >
        <template #icon>
          <svg width="12" height="12" viewBox="0 0 12 12" fill="none" aria-hidden="true">
            <path d="M6 1.6v8.8M1.6 6h8.8" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
          </svg>
        </template>
        新对话
      </Button>
    </div>
  </header>
</template>

<script setup>
import Button from '@/ui/Button.vue'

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
  padding: 10px 20px;
  border-bottom: 1px solid var(--stroke-subtle);
  background: var(--surface-1);
}

.chat-heading {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.chat-title {
  max-width: min(56vw, 620px);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.chat-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

@media (max-width: 720px) {
  .chat-header {
    padding: 8px 10px;
    gap: 8px;
  }

  .chat-title {
    max-width: 52vw;
  }

  .chat-actions :deep(.ui-btn__label) {
    display: none;
  }
}
</style>