<template>
  <header class="page-header" :class="{ 'is-compact': compact }">
    <div class="page-header__copy">
      <span v-if="eyebrow" class="eyebrow page-header__eyebrow">{{ eyebrow }}</span>
      <div class="page-header__title-row">
        <slot name="back" />
        <h1 class="page-header__title">{{ title }}</h1>
      </div>
      <p v-if="description" class="page-header__desc">{{ description }}</p>
    </div>

    <div v-if="$slots.actions" class="page-header__actions">
      <slot name="actions" />
    </div>

  </header>
</template>

<script setup>
defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' },
  eyebrow: { type: String, default: '' },
  compact: Boolean
})
</script>

<style scoped>
.page-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px 20px;
  flex: none;
  padding: 22px 28px 16px;
  border-bottom: 1px solid var(--stroke-subtle);
  background: var(--surface-1);
}

.page-header.is-compact {
  padding: 16px 20px 12px;
}

.page-header__copy {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
  flex: 1;
}

.page-header__eyebrow {
  margin-bottom: 2px;
}

.page-header__title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.page-header__title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-xl);
  font-weight: var(--weight-semibold);
  line-height: 1.3;
  letter-spacing: -0.014em;
  color: var(--content-primary);
}

.page-header__desc {
  max-width: 720px;
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.6;
}

.page-header__actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
  padding-top: 4px;
}

@media (max-width: 720px) {
  .page-header {
    padding: 16px 16px 12px;
    gap: 10px;
  }

  .page-header__title {
    font-size: var(--text-lg);
  }

  .page-header__actions {
    padding-top: 0;
  }
}
</style>
