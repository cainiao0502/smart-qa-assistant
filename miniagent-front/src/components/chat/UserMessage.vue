<template>
  <article class="message-row user" :class="{ 'msg-enter': message._isNew }">
    <div class="message-stack user">
      <div class="message-meta">
        <span v-if="message.createdAt">{{ formatDateTime(message.createdAt) }}</span>
        <span>你</span>
      </div>
      <div class="message-bubble user-bubble">{{ message.content }}</div>
    </div>
  </article>
</template>

<script setup>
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
  gap: 5px;
  max-width: min(620px, 82%);
  min-width: 0;
}

.message-meta {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.message-bubble {
  padding: 10px 14px;
  border-radius: var(--radius-lg) var(--radius-xs) var(--radius-lg) var(--radius-lg);
  background: var(--accent-soft);
  border: 1px solid color-mix(in srgb, var(--accent) 16%, transparent);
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