<template>
  <button
    class="ui-icon-btn"
    :class="[`ui-icon-btn--${size}`, `ui-icon-btn--${variant}`, { 'is-active': active }]"
    type="button"
    :aria-label="label"
    :title="label"
    :disabled="disabled"
  >
    <slot />
  </button>
</template>

<script setup>
defineProps({
  label: { type: String, required: true },
  size: {
    type: String,
    default: 'md',
    validator: (value) => ['sm', 'md', 'lg'].includes(value)
  },
  variant: {
    type: String,
    default: 'ghost',
    validator: (value) => ['ghost', 'soft', 'danger'].includes(value)
  },
  active: Boolean,
  disabled: Boolean
})
</script>

<style scoped>
.ui-icon-btn {
  --icon-btn-size: 32px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: var(--icon-btn-size);
  height: var(--icon-btn-size);
  padding: 0;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--content-secondary);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.ui-icon-btn:active:not(:disabled) {
  transform: scale(0.94);
}

.ui-icon-btn:hover:not(:disabled) {
  background: var(--accent-soft);
  color: var(--content-primary);
}

.ui-icon-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.ui-icon-btn--sm {
  --icon-btn-size: 26px;
  border-radius: var(--radius-xs);
}

.ui-icon-btn--lg {
  --icon-btn-size: 38px;
  border-radius: var(--radius-md);
}

.ui-icon-btn--soft {
  background: var(--surface-sunken);
  border-color: var(--stroke-subtle);
}

.ui-icon-btn--danger {
  color: var(--status-danger);
}

.ui-icon-btn--danger:hover:not(:disabled) {
  background: var(--status-danger-soft);
}

.ui-icon-btn.is-active {
  background: var(--accent-soft);
  color: var(--accent);
}

@media (prefers-reduced-motion: reduce) {
  .ui-icon-btn:active:not(:disabled) {
    transform: none;
  }
}
</style>