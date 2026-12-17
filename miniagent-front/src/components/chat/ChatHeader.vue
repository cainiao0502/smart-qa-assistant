<template>
  <header class="chat-header">
    <BrandMark class="mobile-brand" :size="28" />
    <h1 class="chat-title" :title="title">{{ title }}</h1>
    <button
      class="chat-action context-chip"
      title="对话设置 (Ctrl+Shift+K)"
      aria-label="对话设置"
      type="button"
      @click="$emit('open-context')"
    >
      <Icon name="settings" :size="19" />
      <span>对话设置</span>
    </button>
    <IconButton label="新建对话" class="mobile-new" @click="$emit('new-chat')">
      <Icon name="compose" :size="20" />
    </IconButton>
  </header>
</template>

<script setup>
import BrandMark from '@/components/brand/BrandMark.vue'
import Icon from '@/ui/Icon.vue'
import IconButton from '@/ui/IconButton.vue'

defineProps({
  title: { type: String, default: '智能对话' }
})

defineEmits(['new-chat', 'open-context'])
</script>

<style scoped>
.chat-header {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: none;
  min-height: 66px;
  padding: 0 28px 0 32px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.chat-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.chat-action {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  height: 36px;
  padding: 0 12px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-md);
  background: var(--surface-3);
  color: var(--content-secondary);
  font-size: var(--text-sm);
  cursor: pointer;
}

.chat-action:hover {
  color: var(--accent);
  background: var(--accent-soft);
  border-color: transparent;
}

.mobile-brand,
.mobile-new {
  display: none;
}

@media (max-width: 860px) {
  .chat-header {
    min-height: 58px;
    padding: 0 14px;
    gap: 8px;
  }

  .mobile-brand,
  .mobile-new {
    display: inline-flex;
  }

  .chat-action {
    border: 0;
    width: 36px;
    padding: 0;
    background: none;
  }

  .chat-action span {
    display: none;
  }
}
</style>
