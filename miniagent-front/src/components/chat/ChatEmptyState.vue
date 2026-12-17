<template>
  <div :class="visible ? 'chat-empty' : 'chat-footer'">
    <div class="chat-center">
      <header v-if="visible" class="welcome">
        <img class="welcome-plane" src="@/assets/paper-plane.webp" alt="" width="198" height="86" />
        <h2 class="empty-title">今天想查点什么？</h2>
        <p>{{ hasKnowledge ? '已接入所选知识库，回答中的引用可以打开原文。' : '直接提问，或选择知识库，从文档中查找答案。' }}</p>
      </header>

      <slot />

      <div v-if="visible && prompts.length" class="quick-prompts">
        <button
          v-for="prompt in prompts"
          :key="prompt.title"
          type="button"
          class="prompt-card"
          :aria-pressed="selectedPrompt === prompt.text"
          :title="prompt.text"
          @click="$emit('select', prompt.text)"
        >
          <span class="prompt-icon" :class="prompt.icon"><Icon :name="prompt.icon || 'message'" :size="21" /></span>
          <span class="prompt-copy">
            <span class="prompt-title">{{ prompt.title }}</span>
            <span class="prompt-hint">{{ prompt.hint || prompt.text }}</span>
          </span>
          <Icon class="prompt-arrow" :name="selectedPrompt === prompt.text ? 'check' : 'arrow-right'" :size="16" />
        </button>
      </div>
    </div>
  </div>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'

defineProps({
  prompts: { type: Array, default: () => [] },
  selectedPrompt: { type: String, default: '' },
  hasKnowledge: Boolean,
  visible: { type: Boolean, default: true }
})

defineEmits(['select'])
</script>

<style scoped>
.chat-empty {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 40px 32px clamp(55px, 14vh, 180px);
  background: radial-gradient(ellipse 75% 50% at 50% 28%, color-mix(in srgb, var(--accent) 4%, transparent), transparent);
}

.chat-footer {
  flex: none;
  padding: 6px 32px 20px;
}

@media (min-width: 861px) {
  :global(body:has(#__vue-devtools-container__ .vue-devtools__panel) .chat-footer) {
    padding-bottom: 42px;
  }
}

.chat-center {
  width: min(100%, var(--content-max));
  margin: auto;
}

.welcome {
  margin-bottom: 28px;
  text-align: center;
}

.welcome-plane {
  display: block;
  margin: 0 auto 14px;
  height: auto;
  width: clamp(162px, 23vh, 215px);
  animation: takeoff 500ms var(--spring-soft) both;
}

@keyframes takeoff {
  from { opacity: 0; transform: translate(-12px, 8px) rotate(3deg); }
}

.empty-title {
  font-size: var(--text-display);
  font-weight: 650;
  letter-spacing: 0;
  line-height: 1.4;
  padding-left: .5em;
}

.welcome p {
  margin-top: 10px;
  font-size: var(--text-body);
  color: var(--content-muted);
  text-wrap: balance;
}

.quick-prompts {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-top: 18px;
}

.prompt-card {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  padding: 13px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-lg);
  background: var(--surface-1);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-hover), border-color var(--dur-hover), box-shadow var(--dur-hover);
}

.prompt-card:hover {
  border-color: var(--stroke-default);
  box-shadow: var(--elevation-1);
}

.prompt-card[aria-pressed="true"] {
  border-color: color-mix(in srgb, var(--accent) 38%, transparent);
  background: var(--accent-soft);
}

.prompt-icon {
  display: grid;
  flex: none;
  place-items: center;
  width: 34px;
  height: 34px;
  color: var(--accent);
  background: var(--accent-soft);
  border-radius: 11px;
}

.prompt-icon.layers {
  color: light-dark(#8153d8, #c4a5ff);
  background: light-dark(#f1ecff, #362e55);
}

.prompt-icon.idea {
  color: light-dark(#cb720b, #fec071);
  background: light-dark(#fff3de, #412e20);
}

.prompt-copy {
  display: grid;
  gap: 3px;
  min-width: 0;
}

.prompt-title {
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
}

.prompt-hint {
  color: var(--content-muted);
  font-size: var(--text-xs);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.prompt-arrow {
  margin-left: auto;
  color: var(--content-muted);
  transform: rotate(-45deg);
}

.prompt-card[aria-pressed="true"] .prompt-arrow {
  color: var(--accent);
  transform: none;
}

.prompt-card:hover .prompt-arrow {
  color: var(--accent);
}

@media (prefers-reduced-motion: no-preference) and (hover: hover) {
  .prompt-arrow { transition: transform var(--dur-pop) var(--ease-standard); }
  .prompt-card[aria-pressed="false"]:hover .prompt-arrow { transform: translate(2px, -2px) rotate(-45deg); }
}

@media (min-width: 861px) and (max-width: 1030px), (min-width: 681px) and (max-width: 795px) {
  .prompt-card { padding: 14px 12px; gap: 8px; }
  .prompt-arrow { display: none; }
}

@media (max-width: 680px) {
  .chat-empty {
    padding: 20px 16px 48px;
  }

  .chat-footer {
    padding: 6px 12px 12px;
  }

  .welcome {
    margin-bottom: 24px;
  }

  .welcome-plane {
    width: 155px;
    margin-bottom: 10px;
  }

  .empty-title { font-size: 26px; }
  .welcome p { font-size: var(--text-sm); }

  .quick-prompts {
    gap: 6px;
    margin-top: 14px;
  }

  .prompt-card {
    padding: 9px 0;
    gap: 6px;
    flex-direction: column;
    background: transparent;
    border-color: transparent;
  }

  .prompt-title { font-size: var(--text-sm); font-weight: var(--weight-medium); }
  .prompt-hint, .prompt-arrow { display: none; }
}

@media (max-height: 580px) {
  .welcome-plane,
  .welcome p { display: none; }
  .chat-empty { padding-block: 20px; }
  .welcome { margin-bottom: 18px; }
}

@media (prefers-reduced-motion: reduce) {
  .welcome-plane { animation: none; }
}
</style>
