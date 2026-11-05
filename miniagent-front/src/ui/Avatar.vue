<template>
  <span class="ui-avatar" :style="{ width: `${size}px`, height: `${size}px`, fontSize: `${fontSize}px` }" aria-hidden="true">
    {{ initial }}
  </span>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  name: { type: String, default: '' },
  size: { type: Number, default: 32 }
})

const initial = computed(() => (props.name || 'U').trim().charAt(0).toUpperCase())
const fontSize = computed(() => Math.max(12, Math.round(props.size * 0.4)))
</script>

<style scoped>
.ui-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  border-radius: 50%;
  background: var(--accent-soft);
  border: 1px solid color-mix(in srgb, var(--accent) 22%, transparent);
  color: var(--accent);
  font-weight: var(--weight-semibold);
  line-height: 1;
  user-select: none;
}
</style>