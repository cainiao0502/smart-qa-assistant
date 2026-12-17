<template>
  <div class="ui-empty">
    <img
      v-if="illustration"
      class="ui-empty__art"
      :src="illustration"
      alt=""
      width="640"
      height="320"
      draggable="false"
    />
    <div v-else-if="$slots.icon" class="ui-empty__icon"><slot name="icon" /></div>
    <h3 class="ui-empty__title">{{ title }}</h3>
    <p v-if="description" class="ui-empty__desc">{{ description }}</p>
    <div v-if="$slots.action" class="ui-empty__action"><slot name="action" /></div>
  </div>
</template>

<script setup>
defineProps({
  title: { type: String, required: true },
  illustration: { type: String, default: '' },
  description: { type: String, default: '' }
})
</script>

<style scoped>
.ui-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 32px 20px;
  text-align: center;
}

.ui-empty__art {
  display: block;
  flex: none;
  width: min(100%, var(--empty-art-width, 212px));
  height: auto;
  margin-bottom: 4px;
  user-select: none;
}

.ui-empty__icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  margin-bottom: 4px;
  border-radius: var(--radius-md);
  background: var(--accent-soft);
  color: var(--accent);
}

.ui-empty__title {
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.ui-empty__desc {
  max-width: 380px;
  text-wrap: balance;
  font-size: var(--text-base);
  line-height: 1.65;
  color: var(--content-muted);
}

.ui-empty__action {
  margin-top: 8px;
}
</style>
