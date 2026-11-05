<template>
  <span class="ui-status-badge" :class="[`is-${tone}`, `is-${size}`]">
    <span
      v-if="dot"
      class="ui-status-badge__dot"
      :class="{ 'is-pulsing': pulse }"
      aria-hidden="true"
    ></span>
    <span class="ui-status-badge__label"><slot>{{ label }}</slot></span>
  </span>
</template>

<script setup>
defineProps({
  label: { type: String, default: '' },
  tone: {
    type: String,
    default: 'neutral',
    validator: (value) => ['neutral', 'accent', 'success', 'warning', 'danger', 'info'].includes(value)
  },
  dot: { type: Boolean, default: true },
  pulse: Boolean,
  size: {
    type: String,
    default: 'sm',
    validator: (value) => ['sm', 'md'].includes(value)
  }
})
</script>

<style scoped>
.ui-status-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 22px;
  padding: 0 8px;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  color: var(--content-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.ui-status-badge.is-md {
  height: 26px;
  padding: 0 10px;
  font-size: var(--text-sm);
}

.ui-status-badge__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  opacity: 0.8;
}

.ui-status-badge.is-accent {
  background: var(--accent-soft);
  color: var(--accent);
}

.ui-status-badge.is-success {
  background: var(--status-success-soft);
  color: var(--status-success);
}

.ui-status-badge.is-warning {
  background: var(--status-warning-soft);
  color: var(--status-warning);
}

.ui-status-badge.is-danger {
  background: var(--status-danger-soft);
  color: var(--status-danger);
}

.ui-status-badge.is-info {
  background: var(--status-info-soft);
  color: var(--status-info);
}

.ui-status-badge__dot.is-pulsing {
  animation: badge-pulse 1.4s ease-in-out infinite;
}

@keyframes badge-pulse {
  0%,
  100% {
    opacity: 0.85;
  }
  50% {
    opacity: 0.3;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ui-status-badge__dot.is-pulsing {
    animation: none;
  }
}
</style>