<template>
  <span class="ui-chip" :class="`ui-chip--${tone}`">
    <slot />
    <button
      v-if="removable"
      type="button"
      class="ui-chip__remove"
      :aria-label="removeLabel"
      @click.stop="$emit('remove')"
    >
      <svg width="10" height="10" viewBox="0 0 10 10" fill="none" aria-hidden="true">
        <path d="M2 2l6 6M8 2l-6 6" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
      </svg>
    </button>
  </span>
</template>

<script setup>
defineProps({
  tone: {
    type: String,
    default: 'neutral',
    validator: (value) => ['neutral', 'accent', 'success', 'warning', 'danger', 'info'].includes(value)
  },
  removable: Boolean,
  removeLabel: { type: String, default: '移除' }
})

defineEmits(['remove'])
</script>

<style scoped>
.ui-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 100%;
  padding: 3px 9px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  line-height: 1.5;
  white-space: nowrap;
}

.ui-chip--accent {
  background: var(--accent-soft);
  border-color: color-mix(in srgb, var(--accent) 24%, transparent);
  color: var(--accent);
}

.ui-chip--success {
  background: var(--status-success-soft);
  border-color: color-mix(in srgb, var(--status-success) 28%, transparent);
  color: var(--status-success);
}

.ui-chip--warning {
  background: var(--status-warning-soft);
  border-color: color-mix(in srgb, var(--status-warning) 28%, transparent);
  color: var(--status-warning);
}

.ui-chip--danger {
  background: var(--status-danger-soft);
  border-color: color-mix(in srgb, var(--status-danger) 28%, transparent);
  color: var(--status-danger);
}

.ui-chip--info {
  background: var(--status-info-soft);
  border-color: color-mix(in srgb, var(--status-info) 28%, transparent);
  color: var(--status-info);
}

.ui-chip__remove {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 15px;
  height: 15px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: currentColor;
  opacity: 0.65;
  cursor: pointer;
}

.ui-chip__remove:hover {
  opacity: 1;
  background: color-mix(in srgb, currentColor 14%, transparent);
}
</style>