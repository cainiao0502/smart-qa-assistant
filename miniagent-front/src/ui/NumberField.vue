<template>
  <span class="ui-number" :class="{ 'is-disabled': disabled }">
    <button type="button" class="ui-number__step" aria-label="减少" :disabled="disabled || atMin" @click="step(-1)">
      −
    </button>
    <input
      v-bind="$attrs"
      class="ui-number__input"
      type="number"
      :value="modelValue"
      :min="min"
      :max="max"
      :step="stepSize"
      :disabled="disabled"
      @input="handleInput"
    />
    <button type="button" class="ui-number__step" aria-label="增加" :disabled="disabled || atMax" @click="step(1)">
      +
    </button>
  </span>
</template>

<script setup>
import { computed } from 'vue'

defineOptions({ inheritAttrs: false })

const props = defineProps({
  modelValue: { type: Number, default: 0 },
  min: { type: Number, default: 1 },
  max: { type: Number, default: 20 },
  stepSize: { type: Number, default: 1 },
  disabled: Boolean
})

const emit = defineEmits(['update:modelValue'])

const atMin = computed(() => props.modelValue <= props.min)
const atMax = computed(() => props.modelValue >= props.max)

function clamp(value) {
  if (!Number.isFinite(value)) return props.modelValue
  return Math.min(props.max, Math.max(props.min, value))
}

function step(direction) {
  emit('update:modelValue', clamp(props.modelValue + direction * props.stepSize))
}

function handleInput(event) {
  emit('update:modelValue', clamp(Number(event.target.value)))
}
</script>

<style scoped>
.ui-number {
  display: inline-flex;
  align-items: center;
  height: 34px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-sm);
  background: var(--surface-3);
  overflow: hidden;
}

.ui-number__input {
  width: 48px;
  height: 100%;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--content-primary);
  font-family: var(--font-mono);
  font-size: var(--text-base);
  font-variant-numeric: tabular-nums;
  text-align: center;
  -moz-appearance: textfield;
  appearance: textfield;
}

.ui-number__input::-webkit-outer-spin-button,
.ui-number__input::-webkit-inner-spin-button {
  margin: 0;
  -webkit-appearance: none;
}

.ui-number__step {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 100%;
  border: 0;
  background: transparent;
  color: var(--content-secondary);
  font-size: var(--text-body);
  cursor: pointer;
  transition: background var(--dur-hover) var(--ease-standard);
}

.ui-number__step:hover:not(:disabled) {
  background: var(--accent-soft);
  color: var(--content-primary);
}

.ui-number__step:disabled {
  opacity: 0.3;
  cursor: not-allowed;
}

.ui-number.is-disabled {
  opacity: 0.55;
}
</style>