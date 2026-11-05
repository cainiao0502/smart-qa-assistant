<template>
  <button
    class="ui-btn"
    :class="[`ui-btn--${variant}`, `ui-btn--${size}`, { 'is-block': block, 'is-loading': loading }]"
    :type="type"
    :disabled="disabled || loading"
  >
    <Spinner v-if="loading" :size="size === 'sm' ? 13 : 15" />
    <span v-else-if="$slots.icon" class="ui-btn__icon"><slot name="icon" /></span>
    <span class="ui-btn__label"><slot /></span>
  </button>
</template>

<script setup>
import Spinner from './Spinner.vue'

defineProps({
  variant: {
    type: String,
    default: 'secondary',
    validator: (value) => ['primary', 'secondary', 'ghost', 'danger'].includes(value)
  },
  size: {
    type: String,
    default: 'md',
    validator: (value) => ['sm', 'md', 'lg'].includes(value)
  },
  type: { type: String, default: 'button' },
  disabled: Boolean,
  loading: Boolean,
  block: Boolean
})
</script>

<style scoped>
.ui-btn {
  --btn-height: 34px;
  --btn-pad: 14px;
  --btn-font: var(--text-base);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-width: 0;
  height: var(--btn-height);
  padding: 0 var(--btn-pad);
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  font-size: var(--btn-font);
  font-weight: var(--weight-medium);
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
  user-select: none;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.ui-btn:active:not(:disabled) {
  transform: scale(0.97);
}

.ui-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ui-btn--sm {
  --btn-height: 28px;
  --btn-pad: 10px;
  --btn-font: var(--text-sm);
  border-radius: var(--radius-xs);
}

.ui-btn--lg {
  --btn-height: 40px;
  --btn-pad: 20px;
  --btn-font: var(--text-md);
}

.ui-btn--primary {
  background: var(--accent);
  border-color: var(--accent);
  color: var(--accent-contrast);
}

.ui-btn--primary:hover:not(:disabled) {
  background: var(--accent-strong);
  border-color: var(--accent-strong);
}

.ui-btn--primary:active:not(:disabled) {
  background: var(--accent-pressed);
}

.ui-btn--secondary {
  background: var(--surface-3);
  border-color: var(--stroke-default);
  color: var(--content-primary);
}

.ui-btn--secondary:hover:not(:disabled) {
  border-color: color-mix(in srgb, var(--accent) 32%, transparent);
  background: var(--surface-4);
}

.ui-btn--ghost {
  background: transparent;
  color: var(--content-secondary);
}

.ui-btn--ghost:hover:not(:disabled) {
  background: var(--accent-soft);
  color: var(--content-primary);
}

.ui-btn--danger {
  background: var(--status-danger);
  border-color: var(--status-danger);
  color: var(--content-inverse);
}

.ui-btn--danger:hover:not(:disabled) {
  filter: brightness(0.94);
}

.ui-btn.is-block {
  display: flex;
  width: 100%;
}

.ui-btn__icon {
  display: inline-flex;
  flex: none;
}

.ui-btn__label {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
}

@media (prefers-reduced-motion: reduce) {
  .ui-btn:active:not(:disabled) {
    transform: none;
  }
}
</style>