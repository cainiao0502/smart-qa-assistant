<template>
  <article class="message-row user" :class="{ 'msg-enter': message._isNew }">
    <div class="message-stack user">
      <div class="message-meta">
        <div class="question-tools">
          <IconButton label="复制问题" size="sm" @click="$emit('copy', message.content)">
            <Icon name="copy" :size="16" />
          </IconButton>
          <IconButton label="重新编辑问题" size="sm" @click="$emit('edit', message.content)">
            <Icon name="edit" :size="16" />
          </IconButton>
        </div>
        <span v-if="message.createdAt">{{ formatDateTime(message.createdAt) }}</span>
        <span>你</span>
      </div>
      <div class="message-bubble user-bubble">{{ message.content }}</div>
    </div>
  </article>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'
import IconButton from '@/ui/IconButton.vue'

defineEmits(['copy', 'edit'])

defineProps({
  message: { type: Object, required: true },
  formatDateTime: { type: Function, required: true }
})
</script>

<style scoped>
.message-row.user {
  display: flex;
  align-items: flex-start;
  justify-content: flex-end;
  gap: 10px;
  padding: 6px 0;
}

.message-row.user.msg-enter {
  animation: msg-enter 240ms var(--ease-standard) both;
}

.message-stack.user {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 3px;
  max-width: min(620px, 82%);
  min-width: 0;
}

.message-meta {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: var(--text-xs);
  color: var(--content-muted);
  font-variant-numeric: tabular-nums;
}

.question-tools {
  display: flex;
  gap: 2px;
  transition: opacity var(--dur-hover);
}

@media (hover: hover) and (pointer: fine) {
  .message-row:not(:hover, :focus-within) .question-tools {
    opacity: 0;
  }
}

@media (pointer: coarse) {
  .question-tools :deep(.ui-icon-btn) { --icon-btn-size: 36px; }
}

.message-bubble {
  max-width: 100%;
  padding: 9px 15px;
  border-radius: 17px var(--radius-xs) 17px 17px;
  background: var(--accent-soft);
  color: var(--content-primary);
  font-size: var(--text-body);
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 600px) {
  .message-stack.user {
    max-width: 88%;
  }
}

@media (prefers-reduced-motion: reduce) {
  .message-row.user.msg-enter {
    animation: none;
  }
}
</style>
