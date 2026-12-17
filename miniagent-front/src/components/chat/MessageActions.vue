<template>
  <div class="message-actions">
    <button
      v-if="message.references?.length"
      type="button"
      class="action-btn source-btn"
      @click="$emit('open-sources', message)"
    >
      <Icon name="book" :size="16" />
      来源 <span>{{ message.references.length }}</span>
    </button>
    <button
      v-if="showRunDetail"
      type="button"
      class="action-btn run-btn"
      aria-label="运行详情"
      title="运行详情"
      @click="$emit('open-run', message)"
    >
      <Icon name="list" :size="16" />
      <span>运行详情</span>
    </button>
    <button type="button" class="action-btn" aria-label="复制" title="复制" @click="$emit('copy', message.content)">
      <Icon name="copy" :size="17" />
    </button>
    <button
      v-if="message.runId"
      type="button"
      class="action-btn"
      :class="{ active: feedbackRating(message) === 1 }"
      :aria-pressed="feedbackRating(message) === 1"
      aria-label="有帮助"
      title="有帮助"
      @click="$emit('feedback', message, 1)"
    >
      <Icon name="thumb-up" :size="17" />
    </button>
    <button
      v-if="message.runId"
      type="button"
      class="action-btn"
      :class="{ active: feedbackRating(message) === -1 }"
      :aria-pressed="feedbackRating(message) === -1"
      aria-label="没帮助"
      title="没帮助"
      @click="$emit('feedback', message, -1)"
    >
      <Icon name="thumb-up" class="thumb-down" :size="17" />
    </button>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import Icon from '@/ui/Icon.vue'

const props = defineProps({
  message: { type: Object, required: true },
  feedbackRating: { type: Function, required: true }
})

defineEmits(['open-run', 'open-sources', 'copy', 'feedback'])

// AssistantActivity 在 Agent 执行 / 异常运行时已经提供「查看运行」入口，
// 这里避免同一 run 出现两个打开同一抽屉的按钮。
const showRunDetail = computed(() => {
  const message = props.message
  if (!message.runId) return false
  const hasAgentWork = Boolean(
    (message.agentSteps || []).length
    || (message.toolCalls || []).length
    || (message.agentPlan && message.agentPlan.length)
  )
  const status = String(message.runStatus || '').toUpperCase()
  const isRunning = status === 'RUNNING' || (!status && !message.content)
  const abnormal = ['FAILED', 'PARTIAL', 'INTERRUPTED', 'CANCELLED'].includes(status)
  return !(hasAgentWork || isRunning || abnormal)
})
</script>

<style scoped>
.message-actions {
  display: flex;
  align-items: center;
  gap: 2px;
  margin: 12px 0 0;
  flex-wrap: wrap;
}

.thumb-down {
  transform: rotate(180deg);
}

.action-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 32px;
  gap: 4px;
  height: 32px;
  padding: 0 6px;
  border: 1px solid transparent;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard);
}

.source-btn {
  color: var(--accent-strong);
  background: var(--accent-soft);
  border-radius: var(--radius-sm);
  padding-inline: 9px;
  margin-right: 4px;
  font-weight: var(--weight-medium);
  font-variant-numeric: tabular-nums;
}

.source-btn:hover {
  background: var(--accent-soft-hover);
  color: var(--accent-strong);
}

.action-btn:hover {
  background: var(--surface-2);
  color: var(--content-primary);
}

.action-btn.active {
  background: var(--accent-soft);
  color: var(--accent);
}

@media (max-width: 600px) {
  .action-btn {
    height: 36px;
    min-width: 36px;
  }

  .run-btn span { display: none; }
}
</style>
