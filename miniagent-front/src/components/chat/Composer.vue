<template>
  <footer class="composer-area">
    <div class="composer" :class="{ 'is-welcome': welcome }">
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
        :placeholder="placeholder || (isKnowledgeBaseMode ? '向所选知识库提问…' : welcome ? '输入你的问题…' : '继续提问…')"
        title="Enter 发送，Shift + Enter 换行"
        :max-rows="8"
        aria-label="输入你的问题"
        @update:model-value="$emit('update:question', $event)"
        @keydown="onKeydown"
      />

      <div class="composer-bar">
        <div class="composer-left">
          <SelectMenu
            class="kb-select"
            :class="{ 'is-selected': isKnowledgeBaseMode }"
            :model-value="selectedKbIds"
            :options="kbOptions"
            :disabled="isSessionLoading"
            label="选择知识库"
            multiple
            searchable
            @update:model-value="$emit('update:selectedKbIds', $event)"
          >
            <template #value>
              <Icon name="book" :size="18" />
              <span class="kb-name" :title="isKnowledgeBaseMode ? kbName : undefined">{{ isKnowledgeBaseMode ? kbName : '知识库' }}</span>
            </template>
            <template #empty>暂无可用的知识库</template>
          </SelectMenu>
          <button
            v-if="agentAvailable"
            type="button"
            class="agent-btn"
            :aria-pressed="agentEnabled"
            title="启用 Agent 模式，让助手分步规划并调用工具"
            @click="$emit('update:agentEnabled', !agentEnabled)"
          >
            <Icon name="workflow" :size="17" />
            Agent
          </button>
          <button
            v-if="contextSummary"
            type="button"
            class="composer-summary"
            :aria-label="'对话设置，' + contextSummary"
            :title="contextSummary"
            @click="$emit('open-context')"
          >
            <Icon name="filter" :size="16" />
            <span>{{ contextSummary }}</span>
          </button>
        </div>

        <div class="composer-right">
          <button
            v-if="editing"
            type="button"
            class="cancel-edit"
            aria-label="取消编辑"
            title="取消编辑并恢复草稿"
            @click="$emit('cancel-edit')"
          >
            <Icon name="close" :size="17" />
            <span>取消编辑</span>
          </button>
          <button
            v-if="isLoading"
            type="button"
            aria-label="停止生成"
            title="停止生成"
            class="send-btn stop"
            @click="$emit('stop')"
          >
            <Icon name="stop" :size="22" />
          </button>
          <button
            v-else
            type="button"
            aria-label="发送"
            title="发送 (Enter)"
            class="send-btn"
            :disabled="!question.trim() || isSessionLoading"
            @click="$emit('send')"
          >
            <Icon name="arrow-up" :size="22" :stroke-width="1.9" />
          </button>
        </div>
      </div>
    </div>
  </footer>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import TextArea from '@/ui/TextArea.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Icon from '@/ui/Icon.vue'

const props = defineProps({
  question: { type: String, default: '' },
  isLoading: Boolean,
  isSessionLoading: Boolean,
  isKnowledgeBaseMode: Boolean,
  agentEnabled: Boolean,
  agentAvailable: Boolean,
  welcome: Boolean,
  editing: Boolean,
  selectedKbIds: { type: Array, default: () => [] },
  knowledgeBases: { type: Array, default: () => [] },
  kbName: { type: String, default: '通用助手' },
  contextSummary: { type: String, default: '' },
  steering: { type: String, default: '' },
  steeringSending: Boolean,
  steeringVisible: Boolean,
  placeholder: { type: String, default: '' }
})

const emit = defineEmits([
  'update:question',
  'update:agentEnabled',
  'update:selectedKbIds',
  'update:steering',
  'send',
  'send-steering',
  'stop',
  'cancel-edit',
  'open-context'
])

const textareaRef = ref(null)
watch(() => props.welcome, () => textareaRef.value?.resize(), { flush: 'post' })
const kbOptions = computed(() => props.knowledgeBases.map(kb => ({ value: kb.id, label: kb.name })))

function onKeydown(event) {
  if (event.isComposing || event.keyCode === 229) return
  if (props.editing && event.key === 'Escape') {
    event.preventDefault()
    emit('cancel-edit')
    return
  }
  if (event.key !== 'Enter' || event.shiftKey) return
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
.composer {
  overflow: hidden;
  border-radius: 18px;
  border: 1px solid color-mix(in srgb, var(--accent) 12%, var(--stroke-default));
  background: var(--surface-3);
  box-shadow: var(--elevation-1);
  transition: border-color var(--dur-hover), box-shadow var(--dur-hover);
}

.composer.is-welcome {
  box-shadow: var(--elevation-2), 0 16px 38px -24px var(--accent-soft-hover);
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

.composer:focus-within {
  border-color: color-mix(in srgb, var(--accent) 60%, var(--stroke-default));
  box-shadow: var(--elevation-2), 0 0 0 3px var(--accent-soft);
}

.composer :deep(.chat-textarea) {
  min-height: 42px;
  max-height: max(42px, 30dvh);
  padding: 12px 16px 6px;
  background: transparent;
  border: none;
  box-shadow: none;
  font-size: var(--text-lg);
  line-height: 24px;
  caret-color: var(--accent);
  scrollbar-width: thin;
}

.composer.is-welcome :deep(.chat-textarea) {
  min-height: 50px;
  padding: 15px 18px 11px;
}

.composer-bar,
.composer-left,
.composer-right,
.agent-btn,
.send-btn,
.composer-summary {
  display: flex;
  align-items: center;
}

.composer-bar {
  justify-content: space-between;
  gap: 10px;
  padding: 2px 11px 10px 12px;
}

.is-welcome .composer-bar {
  padding: 2px 13px 12px 14px;
}

.composer-left {
  gap: 8px;
  min-width: 0;
}

.kb-select {
  min-width: 0;
  max-width: 236px;
}

.composer-summary,
.agent-btn,
.kb-select :deep(.ui-select__trigger) {
  width: auto;
  max-width: 100%;
  gap: 6px;
  min-height: 32px;
  padding: 0 10px;
  border: 1px solid var(--stroke-default);
  border-radius: 9px;
  background: transparent;
  color: var(--content-secondary);
  cursor: pointer;
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  white-space: nowrap;
  transition: background var(--dur-hover), color var(--dur-hover), border-color var(--dur-hover);
}

.agent-btn,
.composer-summary {
  flex: none;
}

.composer-summary,
.agent-btn[aria-pressed="true"],
.kb-select.is-selected :deep(.ui-select__trigger) {
  background: var(--accent-soft);
  border-color: var(--accent-soft-hover);
  color: var(--accent-strong);
}

.composer-summary:hover,
.agent-btn:hover,
.kb-select :deep(.ui-select__trigger:hover) {
  border-color: color-mix(in srgb, var(--accent) 36%, var(--stroke-default));
  color: var(--accent-strong);
}

.kb-select :deep(.ui-select__value) {
  gap: 6px;
  flex-wrap: nowrap;
}

.kb-name {
  overflow: hidden;
  text-overflow: ellipsis;
}

.composer-right {
  flex: none;
  gap: 6px;
}

.cancel-edit {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 34px;
  min-width: 34px;
  gap: 3px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--content-secondary);
  font-size: var(--text-sm);
  cursor: pointer;
}

.cancel-edit:hover {
  background: var(--surface-2);
  color: var(--content-primary);
}

.send-btn {
  justify-content: center;
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 50%;
  background: var(--accent);
  color: var(--accent-contrast);
  cursor: pointer;
  transition: background var(--dur-hover), box-shadow var(--dur-hover), transform var(--dur-press);
}

.send-btn:disabled {
  background: var(--surface-sunken);
  color: var(--content-muted);
  cursor: not-allowed;
}

.send-btn:hover:not(:disabled) {
  background: var(--accent-strong);
  box-shadow: 0 3px 10px color-mix(in srgb, var(--accent) 24%, transparent);
}

@media (prefers-reduced-motion: no-preference) {
  .send-btn:active:not(:disabled) { transform: scale(.94); }
}

.stop :deep(path) {
  fill: currentColor;
}

@media (max-width: 680px) {
  .composer-bar, .is-welcome .composer-bar { padding: 2px 9px 9px 10px; }
  .steering-label { display: none; }
  .composer-left { gap: 6px; }
  .composer-summary span, .cancel-edit span { display: none; }
  .composer-summary,
  .agent-btn,
  .kb-select :deep(.ui-select__trigger) { min-height: 36px; padding: 0 8px; gap: 4px; }

  .composer.is-welcome :deep(.chat-textarea),
  .composer :deep(.chat-textarea) {
    font-size: 16px;
    padding: 12px 14px 6px;
    min-height: 42px;
  }

  .composer.is-welcome :deep(.chat-textarea) { min-height: 46px; }
}

@media (max-width: 420px) {
  .composer-bar:has(.composer-summary):has(.cancel-edit) .kb-select :deep(.ui-select__value svg) { display: none; }
  .composer-bar:has(.composer-summary):has(.cancel-edit) .agent-btn :deep(svg) { display: none; }
}
</style>
