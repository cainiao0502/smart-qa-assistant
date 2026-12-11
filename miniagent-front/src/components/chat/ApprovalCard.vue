<template>
  <section class="approval-card" :class="`is-${statusKey}`">
    <p class="visually-hidden" role="alert">{{ alertMessage }}</p>
    <header class="approval-head">
      <span v-if="approval.status === 'PENDING' || approval.status === 'SUBMITTING'" class="approval-badge">需要授权</span>
      <strong class="approval-name">{{ approval.displayName || approval.toolName }}</strong>
      <span v-if="approval.source" class="approval-source">{{ approval.source }}</span>
    </header>

    <p v-if="approval.riskSummary" class="approval-risk">{{ approval.riskSummary }}</p>

    <details v-if="hasArgs" class="approval-details">
      <summary>调用参数</summary>
      <pre>{{ formattedArgs }}</pre>
    </details>

    <footer class="approval-foot">
      <template v-if="isPending">
        <span v-if="approval.status === 'PENDING'" class="approval-timer" aria-hidden="true">
          <template v-if="hasTimeout">
            <template v-if="remaining > 0">剩余 {{ remaining }} 秒，超时按拒绝处理</template>
            <template v-else>已超时，等待服务端处理</template>
          </template>
          <template v-else>等待你确认</template>
        </span>
        <span v-else class="approval-result is-failed">{{ statusText }}</span>
        <div class="approval-actions">
          <Button
            variant="secondary"
            size="sm"
            :disabled="approval.status === 'SUBMITTING' || isExpired"
            @click="$emit('approval', message, false)"
          >
            拒绝执行
          </Button>
          <Button
            variant="primary"
            size="sm"
            :disabled="approval.status === 'SUBMITTING' || isExpired"
            :loading="approval.status === 'SUBMITTING'"
            @click="$emit('approval', message, true)"
          >
            允许执行
          </Button>
        </div>
      </template>
      <span v-else class="approval-result" :class="`is-${statusKey}`">{{ statusText }}</span>
    </footer>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { approvalStatusText, formatApprovalArgs, hasApprovalArgs } from '@/utils/chatMessage'
import Button from '@/ui/Button.vue'

const props = defineProps({
  message: { type: Object, required: true }
})

defineEmits(['approval'])

const approval = computed(() => props.message.approval || {})
const statusKey = computed(() => String(approval.value.status || '').toLowerCase())
const isPending = computed(() => approval.value.status === 'PENDING' || approval.value.status === 'FAILED')
const hasArgs = computed(() => hasApprovalArgs(approval.value.arguments))
const formattedArgs = computed(() => formatApprovalArgs(approval.value.arguments))
const statusText = computed(() => approvalStatusText(approval.value.status))

const alertMessage = computed(() => {
  if (approval.value.status === 'PENDING') {
    return `需要授权：${approval.value.displayName || approval.value.toolName}`
  }
  if (approval.value.status === 'APPROVED') return '已允许执行'
  if (approval.value.status === 'REJECTED') return '已拒绝执行'
  if (approval.value.status === 'FAILED') return '授权提交失败，可重试'
  return ''
})

const remaining = ref(0)
const hasTimeout = computed(() => Number(approval.value.timeoutSeconds) > 0)
const isExpired = computed(() => (
  approval.value.status === 'PENDING' && hasTimeout.value && remaining.value <= 0
))
let timer = 0

function stopTimer() {
  if (timer) {
    window.clearInterval(timer)
    timer = 0
  }
}

function restartCountdown() {
  stopTimer()
  remaining.value = Number(approval.value.timeoutSeconds) || 0
  if (approval.value.status !== 'PENDING' || !hasTimeout.value) {
    return
  }
  timer = window.setInterval(() => {
    remaining.value = Math.max(0, remaining.value - 1)
    if (remaining.value <= 0) {
      stopTimer()
    }
  }, 1000)
}

watch(
  () => [approval.value.approvalId, approval.value.timeoutSeconds, approval.value.status],
  restartCountdown,
  { immediate: true }
)

onBeforeUnmount(stopTimer)
</script>

<style scoped>
.approval-card {
  max-width: 720px;
  margin-top: 12px;
  padding: 12px 14px;
  border: 1px solid color-mix(in srgb, var(--status-warning) 34%, transparent);
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--status-warning-soft) 70%, var(--surface-1));
}

.approval-card.is-approved {
  border-color: color-mix(in srgb, var(--status-success) 30%, transparent);
  background: var(--status-success-soft);
}

.approval-card.is-rejected {
  border-color: var(--stroke-default);
  background: var(--surface-1);
}

.approval-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.approval-badge {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  background: var(--status-warning);
  color: var(--content-inverse);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.approval-name {
  font-size: var(--text-base);
  color: var(--content-primary);
}

.approval-source {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.approval-risk {
  margin-top: 7px;
  font-size: var(--text-sm);
  line-height: 1.6;
  color: var(--content-secondary);
}

.approval-details {
  margin-top: 8px;
}

.approval-details summary {
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
}

.approval-details pre {
  max-height: 160px;
  margin: 6px 0 0;
  padding: 8px 10px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
  color: var(--content-secondary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  line-height: 1.55;
  overflow: auto;
}

.approval-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 10px;
}

.approval-timer {
  color: var(--status-warning);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.approval-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
}

.approval-result {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.approval-result.is-approved {
  color: var(--status-success);
}

.approval-result.is-rejected,
.approval-result.is-failed {
  color: var(--status-danger);
}

@media (max-width: 600px) {
  .approval-foot {
    flex-direction: column;
    align-items: stretch;
  }

  .approval-actions {
    justify-content: flex-end;
  }
}
</style>