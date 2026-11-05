<template>
  <dl class="ui-desc" :class="{ 'is-dense': dense }">
    <div v-for="item in items" :key="item.label" class="ui-desc__row">
      <dt class="ui-desc__label">{{ item.label }}</dt>
      <dd
        class="ui-desc__value"
        :class="{ 'is-mono': item.mono }"
        :title="item.title || String(item.value ?? '')"
      >
        {{ item.value === null || item.value === undefined || item.value === '' ? '—' : item.value }}
      </dd>
    </div>
  </dl>
</template>

<script setup>
defineProps({
  items: { type: Array, default: () => [] },
  dense: Boolean
})
</script>

<style scoped>
.ui-desc {
  display: flex;
  flex-direction: column;
  margin: 0;
  border-top: 1px solid var(--stroke-subtle);
}

.ui-desc__row {
  display: grid;
  grid-template-columns: 84px minmax(0, 1fr);
  gap: 12px;
  padding: 9px 0;
  border-bottom: 1px solid var(--stroke-subtle);
}

.ui-desc.is-dense .ui-desc__row {
  padding: 6px 0;
}

.ui-desc__label {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.ui-desc__value {
  margin: 0;
  color: var(--content-primary);
  font-size: var(--text-base);
  line-height: 1.55;
  word-break: break-word;
}

.ui-desc__value.is-mono {
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
}
</style>