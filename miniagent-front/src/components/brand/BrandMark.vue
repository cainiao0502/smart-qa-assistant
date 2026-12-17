<template>
  <img
    class="brand-mark"
    :src="`${baseUrl}favicon.svg`"
    :width="size"
    :height="size"
    :alt="label"
    :aria-hidden="label ? undefined : 'true'"
  />
</template>

<script setup>
const baseUrl = import.meta.env.BASE_URL

defineProps({
  size: { type: [Number, String], default: 32 },
  label: { type: String, default: '' }
})
</script>

<style scoped>
.brand-mark {
  display: block;
  flex: none;
}

[data-theme="dark"] .brand-mark {
  filter: brightness(1.35) saturate(0.85);
}
</style>
