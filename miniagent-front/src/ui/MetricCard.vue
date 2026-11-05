<template>
  <article class="ui-metric-card" :class="`is-${tone}`">
    <span class="ui-metric-card__label">{{ label }}</span>
    <strong class="ui-metric-card__value">{{ value }}</strong>
    <span v-if="hint" class="ui-metric-card__hint">{{ hint }}</span>
  </article>
</template>

<script setup>
defineProps({
  label: { type: String, required: true },
  value: { type: [String, Number], default: '—' },
  hint: { type: String, default: '' },
  tone: {
    type: String,
    default: 'neutral',
    validator: (value) => ['neutral', 'accent', 'success', 'danger'].includes(value)
  }
})
</script>

<style scoped>
.ui-metric-card {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-height: 104px;
  padding: 16px 18px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
}

.ui-metric-card__label {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.ui-metric-card__value {
  color: var(--content-primary);
  font-size: var(--text-display);
  font-weight: var(--weight-semibold);
  font-variant-numeric: tabular-nums;
  line-height: 1.15;
}

.ui-metric-card.is-accent .ui-metric-card__value {
  color: var(--accent);
}

.ui-metric-card.is-success .ui-metric-card__value {
  color: var(--status-success);
}

.ui-metric-card.is-danger .ui-metric-card__value {
  color: var(--status-danger);
}

.ui-metric-card__hint {
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.5;
}
</style>