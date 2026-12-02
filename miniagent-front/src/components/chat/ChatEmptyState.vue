<template>
  <section class="chat-empty">
    <div class="empty-brand" aria-hidden="true">
      <BrandMark :size="52" />
    </div>

    <h2 class="empty-title">今天想查点什么？</h2>
    <p class="empty-desc">
      从知识库检索、多步 Agent 执行到最终回答，都在同一个对话里完成。
    </p>

    <div v-if="prompts.length" class="quick-prompts">
      <button
        v-for="(prompt, index) in prompts"
        :key="prompt.title"
        type="button"
        class="prompt-card"
        @click="$emit('select', prompt.text)"
      >
        <span class="prompt-index mono" aria-hidden="true">{{ String(index + 1).padStart(2, '0') }}</span>
        <span class="prompt-copy">
          <span class="prompt-title">{{ prompt.title }}</span>
          <span class="prompt-text">{{ prompt.text }}</span>
        </span>
        <Icon class="prompt-arrow" name="arrow-right" :size="15" />
      </button>
    </div>
  </section>
</template>

<script setup>
import BrandMark from '@/components/brand/BrandMark.vue'
import Icon from '@/ui/Icon.vue'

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
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: min(560px, 72vh);
  padding: 40px 16px 48px;
  text-align: center;
}

.empty-brand {
  margin-bottom: 22px;
  color: var(--accent);
}

.empty-title {
  font-size: var(--text-2xl);
  font-weight: var(--weight-semibold);
  line-height: 1.3;
  letter-spacing: -0.02em;
  color: var(--content-primary);
}

.empty-desc {
  max-width: 460px;
  margin-top: 10px;
  font-size: var(--text-md);
  line-height: 1.7;
  color: var(--content-muted);
}

.quick-prompts {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  width: min(720px, 100%);
  margin-top: 32px;
}

.prompt-card {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
  min-height: 132px;
  padding: 14px 16px 16px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-md);
  background: var(--surface-3);
  color: var(--content-secondary);
  text-align: left;
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.prompt-card:hover {
  border-color: color-mix(in srgb, var(--accent) 28%, var(--stroke-default));
  background: var(--surface-2);
}

.prompt-card:active {
  transform: scale(0.985);
}

.prompt-index {
  color: var(--content-muted);
  font-size: var(--text-2xs);
  letter-spacing: 0.08em;
}

.prompt-copy {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}

.prompt-title {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
  line-height: 1.4;
}

.prompt-text {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.6;
}

.prompt-arrow {
  margin-top: auto;
  color: var(--content-muted);
  transition:
    color var(--dur-hover) var(--ease-standard),
    transform var(--dur-hover) var(--ease-standard);
}

.prompt-card:hover .prompt-arrow {
  color: var(--accent);
  transform: translateX(2px);
}

@media (max-width: 720px) {
  .chat-empty {
    min-height: auto;
    padding: 28px 4px 24px;
    align-items: flex-start;
    text-align: left;
  }

  .empty-brand {
    margin-bottom: 16px;
  }

  .empty-title {
    font-size: var(--text-title);
  }

  .quick-prompts {
    grid-template-columns: minmax(0, 1fr);
    margin-top: 22px;
  }

  .prompt-card {
    min-height: 0;
    padding: 12px 14px;
  }

  .prompt-arrow {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .prompt-card:active {
    transform: none;
  }
}
</style>
