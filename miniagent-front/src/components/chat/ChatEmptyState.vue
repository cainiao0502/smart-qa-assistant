<template>
  <section class="chat-empty">
    <div class="empty-mark" aria-hidden="true">问</div>
    <h2 class="empty-title">今天我能帮你完成什么？</h2>
    <p class="empty-desc">从知识库检索、多步 Agent 执行到最终回答，都在同一个对话里完成。</p>

    <div class="quick-prompts">
      <button
        v-for="prompt in prompts"
        :key="prompt.title"
        type="button"
        class="prompt-chip"
        @click="$emit('select', prompt.text)"
      >
        <span class="prompt-title">{{ prompt.title }}</span>
        <span class="prompt-text">{{ prompt.text }}</span>
      </button>
    </div>
  </section>
</template>

<script setup>
defineProps({
  prompts: {
    type: Array,
    default: () => []
  }
})

defineEmits(['select'])
</script>

<style scoped>
.chat-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: min(560px, 70vh);
  padding: 32px 16px 40px;
  text-align: center;
}

.empty-mark {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  margin-bottom: 18px;
  border-radius: var(--radius-md);
  background: var(--accent);
  color: var(--accent-contrast);
  font-family: var(--font-serif);
  font-size: var(--text-2xl);
  font-weight: var(--weight-semibold);
  box-shadow: var(--elevation-2);
}

.empty-title {
  font-family: var(--font-serif);
  font-size: var(--text-3xl);
  font-weight: var(--weight-semibold);
  line-height: 1.35;
  color: var(--content-primary);
  letter-spacing: 0.01em;
}

.empty-desc {
  max-width: 480px;
  margin-top: 8px;
  font-size: var(--text-md);
  line-height: 1.7;
  color: var(--content-muted);
}

.quick-prompts {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  width: min(640px, 100%);
  margin-top: 28px;
}

.prompt-chip {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
  color: var(--content-secondary);
  text-align: left;
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.prompt-chip:hover {
  background: var(--surface-3);
  border-color: var(--stroke-default);
}

.prompt-chip:active {
  transform: scale(0.98);
}

.prompt-title {
  color: var(--accent);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
}

.prompt-text {
  font-size: var(--text-base);
  line-height: 1.55;
  color: var(--content-primary);
}

@media (max-width: 720px) {
  .empty-title {
    font-size: var(--text-2xl);
  }

  .quick-prompts {
    grid-template-columns: 1fr;
    margin-top: 22px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .prompt-chip:active {
    transform: none;
  }
}
</style>