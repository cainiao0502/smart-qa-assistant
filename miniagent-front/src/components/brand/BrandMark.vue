<template>
  <svg
    class="brand-mark"
    :width="size"
    :height="size"
    viewBox="0 0 40 40"
    fill="none"
    role="img"
    :aria-label="label || undefined"
    :aria-hidden="label ? undefined : 'true'"
  >
    <template v-if="variant === 'seal'">
      <rect x="1" y="1" width="38" height="38" rx="9.5" fill="currentColor" />
      <rect
        x="4.1"
        y="4.1"
        width="31.8"
        height="31.8"
        rx="6.6"
        stroke="var(--accent-contrast)"
        stroke-opacity="0.5"
        stroke-width="1"
      />
    </template>
    <rect
      v-else-if="variant === 'outline'"
      x="1.4"
      y="1.4"
      width="37.2"
      height="37.2"
      rx="9.2"
      stroke="currentColor"
      stroke-width="1.6"
    />
    <g
      stroke="currentColor"
      :stroke-width="variant === 'seal' ? 2.6 : 2.4"
      stroke-linecap="round"
      stroke-linejoin="round"
      :class="variant === 'seal' ? 'brand-mark__glyph is-inverse' : 'brand-mark__glyph'"
      :style="variant === 'seal' ? { color: 'var(--accent-contrast)' } : undefined"
    >
      <path d="M13.2 31.6V14.7c0-1.8 1.4-3.2 3.2-3.2h7.2c1.8 0 3.2 1.4 3.2 3.2v16.9" />
      <path d="M16.9 17.7h6.2v5.7h-6.2z" />
    </g>
  </svg>
</template>

<script setup>
defineProps({
  size: { type: [Number, String], default: 32 },
  variant: {
    type: String,
    default: 'seal',
    validator: (value) => ['seal', 'outline', 'ink'].includes(value)
  },
  label: { type: String, default: '' }
})
</script>

<style scoped>
.brand-mark {
  display: block;
  flex: none;
}

.brand-mark__glyph.is-inverse {
  color: var(--accent-contrast);
}
</style>
