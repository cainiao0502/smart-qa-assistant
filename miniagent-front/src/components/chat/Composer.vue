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
            <Icon name="chevron-down" :size="12" />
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
            <template #icon>
              <Icon name="send" :size="14" />
            </template>
            发送
          </Button>
        </div>
      </div>
    </div>
  </footer>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import TextArea from '@/ui/TextArea.vue'
import Button from '@/ui/Button.vue'
import Icon from '@/ui/Icon.vue'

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

function onGlobalKeydown(event) {
  if (event.key !== '/' || event.metaKey || event.ctrlKey || event.altKey) return
  const target = event.target
  const tag = target?.tagName
  if (tag === 'INPUT' || tag === 'TEXTAREA' || target?.isContentEditable) return
  if (document.querySelector('[role="dialog"]')) return
  event.preventDefault()
  textareaRef.value?.focus?.()
}

onMounted(() => {
  document.addEventListener('keydown', onGlobalKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onGlobalKeydown)
})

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
  padding: 10px 28px 20px;
  background: var(--surface-1);
}

.composer {
  width: min(var(--content-max), 100%);
  margin: 0 auto;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-3);
  box-shadow: var(--elevation-1);
  overflow: hidden;
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

.composer:focus-within {
  border-color: color-mix(in srgb, var(--accent) 36%, var(--stroke-default));
  box-shadow: var(--elevation-2);
}

.steering-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px 7px 14px;
  border-bottom: 1px solid var(--stroke-subtle);
  background: var(--status-warning-soft);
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
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--status-warning);
}

.steering-input {
  flex: 1;
  min-width: 0;
  height: 28px;
  padding: 0 10px;
  border: 0;
  border-radius: var(--radius-xs);
  background: var(--surface-1);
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
  height: 28px;
  padding: 0 12px;
  border: 1px solid color-mix(in srgb, var(--status-warning) 34%, transparent);
  border-radius: var(--radius-xs);
  background: var(--surface-1);
  color: var(--status-warning);
  font-family: inherit;
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  cursor: pointer;
}

.steering-submit:hover:not(:disabled) {
  background: var(--surface-3);
}

.steering-submit:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.composer :deep(.chat-textarea) {
  min-height: 56px;
  padding: 14px 16px 6px;
  border: 0;
  border-radius: 0;
  background: transparent;
  box-shadow: none;
  font-size: var(--text-md);
  line-height: 1.65;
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
  padding: 4px 8px 8px 10px;
}

.composer-left {
  display: flex;
  align-items: center;
  min-width: 0;
}

.context-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  max-width: 340px;
  height: 30px;
  padding: 0 9px;
  border: 1px solid transparent;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard);
}

.context-chip:hover {
  border-color: var(--stroke-subtle);
  background: var(--surface-2);
}

.context-dot {
  flex: none;
  width: 5px;
  height: 5px;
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
  letter-spacing: 0.02em;
}

.composer-right {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: none;
}

.composer-hint {
  color: var(--content-muted);
  font-size: var(--text-xs);
  letter-spacing: 0.02em;
  white-space: nowrap;
}

.composer-right :deep(.send-btn) {
  height: 32px;
  padding: 0 14px;
  border-radius: var(--radius-sm);
}

@media (max-width: 720px) {
  .composer-area {
    padding: 8px 10px 10px;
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
    height: 34px;
  }
}
</style>
