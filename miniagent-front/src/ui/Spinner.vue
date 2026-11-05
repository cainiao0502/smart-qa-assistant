<template>
  <svg
    class="ui-spinner"
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    aria-hidden="true"
  >
    <circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="2.4" opacity="0.22" />
    <path
      d="M21 12a9 9 0 0 0-9-9"
      stroke="currentColor"
      stroke-width="2.4"
      stroke-linecap="round"
    />
  </svg>
</template>

<script setup>
defineProps({
  size: { type: [Number, String], default: 16 }
})
</script>

<style scoped>
.ui-spinner {
  animation: thinking-spin 0.8s linear infinite;
  flex: none;
}

@media (prefers-reduced-motion: reduce) {
  .ui-spinner {
    animation: none;
    opacity: 0.7;
  }
}
</style>