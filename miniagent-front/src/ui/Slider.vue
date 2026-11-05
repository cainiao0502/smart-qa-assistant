<template>
  <span class="ui-slider" :class="{ 'is-disabled': disabled }">
    <input
      v-bind="$attrs"
      class="ui-slider__input"
      type="range"
      :value="modelValue"
      :style="{ '--slider-value': ratio }"
      :min="min"
      :max="max"
      :step="step"
      :disabled="disabled"
      @input="$emit('update:modelValue', Number($event.target.value))"
    />
  </span>
</template>

<script setup>
import { computed } from 'vue'

defineOptions({ inheritAttrs: false })

const props = defineProps({
  modelValue: { type: Number, default: 0 },
  min: { type: Number, default: 0 },
  max: { type: Number, default: 1 },
  step: { type: Number, default: 0.05 },
  disabled: Boolean
})

defineEmits(['update:modelValue'])

const ratio = computed(() => {
  if (props.max === props.min) return 0
  return Math.min(1, Math.max(0, (props.modelValue - props.min) / (props.max - props.min)))
})
</script>

<style scoped>
.ui-slider {
  display: flex;
  align-items: center;
  width: 100%;
  height: 28px;
}

.ui-slider__input {
  width: 100%;
  height: 4px;
  margin: 0;
  border-radius: var(--radius-pill);
  background: linear-gradient(
    to right,
    var(--accent) 0%,
    var(--accent) calc((var(--slider-value, 0.5)) * 100%),
    var(--surface-sunken) calc((var(--slider-value, 0.5)) * 100%),
    var(--surface-sunken) 100%
  );
  accent-color: var(--accent);
  cursor: pointer;
  appearance: none;
}

.ui-slider__input::-webkit-slider-thumb {
  width: 14px;
  height: 14px;
  border: 2px solid var(--surface-3);
  border-radius: 50%;
  background: var(--accent);
  box-shadow: var(--elevation-1);
  appearance: none;
}

.ui-slider__input::-moz-range-thumb {
  width: 12px;
  height: 12px;
  border: 2px solid var(--surface-3);
  border-radius: 50%;
  background: var(--accent);
}

.ui-slider.is-disabled {
  opacity: 0.45;
  pointer-events: none;
}
</style>