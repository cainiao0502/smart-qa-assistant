<template>
  <button
    v-if="visible"
    type="button"
    class="activity-strip"
    :class="{ 'is-clickable': Boolean(message.runId) }"
    :disabled="!message.runId"
    @click="message.runId && $emit('open-run', message)"
  >
    <StatusDot :status="dotStatus" :pulse="isRunning" />
    <span class="activity-text">{{ summary }}</span>
    <span v-if="usageText" class="activity-usage">{{ usageText }}</span>
    <span v-if="message.runId" class="activity-link">
      查看运行
      <svg width="10" height="10" viewBox="0 0 12 12" fill="none" aria-hidden="true">
        <path d="M4.5 2.5 8 6l-3.5 3.5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
    </span>
  </button>
</template>

<script setup>
import { computed } from 'vue'
import { useExecutionTasks } from '@/composables/useExecutionTasks'
import StatusDot from '@/ui/StatusDot.vue'

const props = defineProps({
  message: { type: Object, required: true }
})

defineEmits(['open-run'])

const { buildExecutionTasks, getExecutionProgressMeta, formatRunUsage } = useExecutionTasks()

const tasks = computed(() => buildExecutionTasks(props.message))
const progress = computed(() => getExecutionProgressMeta(props.message))
const usageText = computed(() => formatRunUsage(props.message.usage))
const toolCount = computed(() => (props.message.toolCalls || []).length)
const stepCount = computed(() => (props.message.agentSteps || []).length)

const statusCode = computed(() => String(props.message.runStatus || '').toUpperCase())

const visible = computed(() => {
  const hasAgentWork = Boolean(
    stepCount.value
    || toolCount.value
    || (props.message.agentPlan && props.message.agentPlan.length)
  )
  const abnormal = ['FAILED', 'PARTIAL', 'INTERRUPTED', 'CANCELLED'].includes(statusCode.value)
  return hasAgentWork || isRunning.value || abnormal
})

const isRunning = computed(() => {
  const status = statusCode.value
  return status === 'RUNNING' || (!status && !props.message.content)
})

const dotStatus = computed(() => {
  if (isRunning.value) return 'running'
  const status = String(props.message.runStatus || '').toUpperCase()
  if (status === 'FAILED') return 'failed'
  if (status === 'PARTIAL' || status === 'INTERRUPTED' || status === 'CANCELLED') return 'warning'
  return 'success'
})

const summary = computed(() => {
  if (isRunning.value) {
    return progress.value.summary || '正在执行'
  }
  const parts = []
  if (tasks.value.length) {
    const completed = tasks.value.filter((task) => task.status === 'SUCCESS').length
    parts.push(`${completed}/${tasks.value.length} 步完成`)
  } else if (stepCount.value) {
    parts.push(`${stepCount.value} 步`)
  }
  if (toolCount.value) {
    parts.push(`${toolCount.value} 次工具调用`)
  }
  if (!parts.length) {
    const status = String(props.message.runStatus || '').toUpperCase()
    parts.push(status === 'FAILED' ? '运行失败' : status === 'PARTIAL' ? '部分完成' : '运行结束')
  }
  return parts.join(' · ')
})
</script>

<style scoped>
.activity-strip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  margin-top: 10px;
  padding: 6px 10px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-pill);
  background: var(--surface-1);
  color: var(--content-secondary);
  font-size: var(--text-sm);
  text-align: left;
}

.activity-strip.is-clickable {
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard);
}

.activity-strip.is-clickable:hover {
  background: var(--surface-2);
  border-color: var(--stroke-default);
}

.activity-strip:disabled {
  cursor: default;
}

.activity-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-weight: var(--weight-medium);
}

.activity-usage {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.activity-link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  flex: none;
  color: var(--accent);
  font-size: var(--text-sm);
}
</style>