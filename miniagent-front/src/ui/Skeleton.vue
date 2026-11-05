<template>
  <div class="ui-skeleton" :class="{ 'is-animated': animated }" aria-hidden="true">
    <span
      v-for="index in rows"
      :key="index"
      class="ui-skeleton__row"
      :style="{ width: index === rows ? '62%' : `${88 - (index % 3) * 12}%` }"
    ></span>
  </div>
</template>

<script setup>
defineProps({
  rows: { type: Number, default: 3 },
  animated: { type: Boolean, default: true }
})
</script>

<style scoped>
.ui-skeleton {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}

.ui-skeleton__row {
  display: block;
  height: 12px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
}

.ui-skeleton.is-animated .ui-skeleton__row {
  animation: skeleton-fade 1.4s ease-in-out infinite;
}

@keyframes skeleton-fade {
  0%,
  100% {
    opacity: 0.65;
  }
  50% {
    opacity: 1;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ui-skeleton.is-animated .ui-skeleton__row {
    animation: none;
  }
}
</style>