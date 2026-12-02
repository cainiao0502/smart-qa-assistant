<template>
  <svg
    class="ui-icon"
    :width="size"
    :height="size"
    viewBox="0 0 20 20"
    fill="none"
    aria-hidden="true"
    focusable="false"
    :stroke-width="strokeWidth"
  >
    <path
      v-for="(d, index) in paths"
      :key="`p${index}`"
      :d="d"
      stroke="currentColor"
      stroke-linecap="round"
      stroke-linejoin="round"
    />
    <circle
      v-for="([cx, cy, r], index) in circles"
      :key="`c${index}`"
      :cx="cx"
      :cy="cy"
      :r="r"
      fill="currentColor"
    />
  </svg>
</template>

<script setup>
import { computed } from 'vue'
import { iconPaths, iconCircles } from './icons'

const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 16 },
  strokeWidth: { type: [Number, String], default: 1.5 }
})

const paths = computed(() => iconPaths[props.name] || [])
const circles = computed(() => iconCircles[props.name] || [])
</script>

<style scoped>
.ui-icon {
  display: block;
  flex: none;
  overflow: visible;
}
</style>
