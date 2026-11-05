<template>
  <footer class="composer-area">
    <div class="composer">
      <div v-if="steeringVisible" class="steering-row">
        <span class="steering-label">
          <span class="steering-dot" aria-hidden="true"></span>
          运行中插话
        </span>
        <input
          class="steering-input"
          type="text"
          maxlength="500"
          :value="steering"
          :disabled="steeringSending"
          aria-label="运行中插话"
          placeholder="补充约束或纠正方向，例如：只查 2026 年的数据"
          @input="$emit('update:steering', $event.target.value)"
          @keydown="onSteeringKeydown"
        />
        <button
          type="button"
          class="steering-submit"
          :disabled="steeringSending || !steering.trim()"
          @click="$emit('send-steering')"
        >
          {{ steeringSending ? '发送中…' : '插话' }}
        </button>
      </div>

      <TextArea
        ref="textareaRef"
        class="chat-textarea"
        :model-value="question"
        :placeholder="placeholder"
        :max-rows="8"
        aria-label="输入你的问题"
        @update:model-value="$emit('update:question', $event)"
        @keydown="onKeydown"
      />

      <div class="composer-bar">
        <div class="composer-left">
          <button
            type="button"
            class="context-chip"
            :class="{ 'is-kb': isKnowledgeBaseMode }"
            :title="`打开上下文设置 · ${kbName}`"
            @click="$emit('open-context')"
          >
            <span class="context-dot" aria-hidden="true"></span>
            <span class="context-name">{{ kbName }}</span>
            <span v-if="contextSummary" class="context-summary">{{ contextSummary }}</span>
            <svg width="10" height="10" viewBox="0 0 12 12" fill="none" aria-hidden="true">
              <path d="M2.5 4.5 6 8l3.5-3.5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </button>
        </div>

        <div class="composer-right">
          <span class="composer-hint">Enter 发送 · Shift+Enter 换行</span>
          <Button
            v-if="isLoading"
            variant="danger"
            size="sm"
            class="send-btn stop"
            @click="$emit('stop')"
          >
            停止
          </Button>
          <Button
            v-else
            variant="primary"
            size="sm"
            class="send-btn"
            :disabled="!question.trim() || isSessionLoading"
            @click="$emit('send')"
          >
            发送
          </Button>
        </div>
      </div>
    </div>
  </footer>
</template>

<script setup>
import { ref } from 'vue'
import TextArea from '@/ui/TextArea.vue'
import Button from '@/ui/Button.vue'

const props = defineProps({
  question: { type: String, default: '' },
  isLoading: Boolean,
  isSessionLoading: Boolean,
  isKnowledgeBaseMode: Boolean,
  kbName: { type: String, default: '通用助手' },
  contextSummary: { type: String, default: '' },
  steering: { type: String, default: '' },
  steeringSending: Boolean,
  steeringVisible: Boolean,
  placeholder: { type: String, default: '输入你的问题，按 Enter 发送' }
})

const emit = defineEmits([
  'update:question',
  'update:steering',
  'send',
  'send-steering',
  'stop',
  'open-context'
])

const textareaRef = ref(null)

function onKeydown(event) {
  if (event.key !== 'Enter' || event.shiftKey) return
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  if (!props.question.trim() || props.isLoading || props.isSessionLoading) return
  emit('send')
}

function onSteeringKeydown(event) {
  if (event.key !== 'Enter') return
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  if (props.steeringSending || !props.steering.trim()) return
  emit('send-steering')
}

function focus() {
  textareaRef.value?.focus()
}

defineExpose({ focus })
</script>

<style scoped>
.composer-area {
  flex: none;
  padding: 10px 20px 16px;
  background: var(--surface-2);
}

.composer {
  width: min(var(--content-max), 100%);
  margin: 0 auto;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-xl);
  background: var(--glass-bg-strong);
  box-shadow: var(--elevation-2);
  overflow: hidden;
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

@supports (backdrop-filter: blur(1px)) {
  .composer {
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
    backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
  }
}

.composer:focus-within {
  border-color: color-mix(in srgb, var(--accent) 40%, transparent);
  box-shadow:
    var(--elevation-2),
    var(--focus-ring);
}

.steering-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px 6px 12px;
  border-bottom: 1px solid var(--stroke-subtle);
  background: color-mix(in srgb, var(--status-warning-soft) 70%, transparent);
}

.steering-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex: none;
  color: var(--status-warning);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.steering-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--status-warning);
}

.steering-input {
  flex: 1;
  min-width: 0;
  height: 26px;
  padding: 0 10px;
  border: 0;
  border-radius: var(--radius-pill);
  background: var(--surface-2);
  color: var(--content-primary);
  font-family: inherit;
  font-size: var(--text-base);
  outline: 0;
}

.steering-input::placeholder {
  color: var(--content-muted);
}

.steering-input:focus-visible {
  box-shadow: var(--focus-ring);
}

.steering-input:disabled {
  opacity: 0.55;
}

.steering-submit {
  flex: none;
  height: 26px;
  padding: 0 12px;
  border: 1px solid color-mix(in srgb, var(--status-warning) 36%, transparent);
  border-radius: var(--radius-pill);
  background: var(--surface-2);
  color: var(--status-warning);
  font-family: inherit;
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  cursor: pointer;
}

.steering-submit:hover:not(:disabled) {
  background: var(--status-warning-soft);
}

.steering-submit:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.composer :deep(.chat-textarea) {
  min-height: 52px;
  padding: 14px 16px 6px;
  border: 0;
  border-radius: 0;
  background: transparent;
  box-shadow: none;
  font-size: var(--text-body);
  line-height: 1.7;
}

.composer :deep(.chat-textarea:focus) {
  border: 0;
  box-shadow: none;
}

.composer-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 4px 10px 9px 12px;
}

.composer-left {
  display: flex;
  align-items: center;
  min-width: 0;
}

.context-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 320px;
  height: 28px;
  padding: 0 9px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-pill);
  background: var(--surface-1);
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard);
}

.context-chip:hover {
  background: var(--surface-2);
  border-color: var(--stroke-default);
}

.context-dot {
  flex: none;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--content-muted);
}

.context-chip.is-kb .context-dot {
  background: var(--status-success);
}

.context-name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-secondary);
  font-weight: var(--weight-medium);
}

.context-summary {
  flex: none;
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.composer-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}

.composer-hint {
  color: var(--content-muted);
  font-size: var(--text-xs);
  white-space: nowrap;
}

.composer-right :deep(.send-btn) {
  height: 32px;
  padding: 0 18px;
  border-radius: var(--radius-sm);
}

@media (max-width: 720px) {
  .composer-area {
    padding: 8px 10px 12px;
  }

  .composer :deep(.chat-textarea) {
    font-size: var(--text-lg); /* 防止 iOS 聚焦缩放 */
  }

  .composer-hint {
    display: none;
  }

  .context-summary {
    display: none;
  }

  .steering-label {
    display: none;
  }

  .composer-right :deep(.send-btn) {
    height: 36px;
  }
}
</style>