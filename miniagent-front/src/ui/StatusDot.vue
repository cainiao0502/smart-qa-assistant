<template>
  <span class="ui-status-dot" :class="[`is-${status}`, { 'is-pulsing': pulse }]" aria-hidden="true"></span>
</template>

<script setup>
defineProps({
  status: {
    type: String,
    default: 'idle',
    validator: (value) => ['idle', 'running', 'success', 'warning', 'failed', 'paused'].includes(value)
  },
  pulse: { type: Boolean, default: true }
})
</script>

<style scoped>
.ui-status-dot {
  display: inline-block;
  flex: none;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--content-muted);
}

.ui-status-dot.is-running {
  background: var(--status-warning);
}

.ui-status-dot.is-success {
  background: var(--status-success);
}

.ui-status-dot.is-warning {
  background: var(--status-warning);
}

.ui-status-dot.is-failed {
  background: var(--status-danger);
}

.ui-status-dot.is-paused {
  background: var(--content-muted);
}

.ui-status-dot.is-running.is-pulsing {
  animation: dot-pulse 1.4s ease-in-out infinite;
}

@keyframes dot-pulse {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.35;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ui-status-dot.is-pulsing {
    animation: none;
  }
}
</style>