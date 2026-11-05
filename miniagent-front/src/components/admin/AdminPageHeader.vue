<template>
  <header class="admin-page-header">
    <div class="admin-page-header__copy">
      <h1>{{ title }}</h1>
      <p v-if="description">{{ description }}</p>
    </div>
    <div v-if="$slots.actions" class="admin-page-header__actions">
      <slot name="actions" />
    </div>
  </header>
</template>

<script setup>
defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' }
})
</script>

<style scoped>
.admin-page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex: none;
  padding: 18px 20px 14px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.admin-page-header__copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.admin-page-header__copy h1 {
  font-size: var(--text-xl);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.admin-page-header__copy p {
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.55;
}

.admin-page-header__actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

@media (max-width: 720px) {
  .admin-page-header {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
    padding: 14px 12px 10px;
  }
}
</style>