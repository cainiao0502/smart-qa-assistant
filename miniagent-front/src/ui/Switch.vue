<template>
  <button
    type="button"
    role="switch"
    class="ui-switch"
    :class="{ 'is-on': modelValue }"
    :aria-checked="modelValue"
    :aria-label="label"
    :disabled="disabled"
    @click="$emit('update:modelValue', !modelValue)"
  >
    <span class="ui-switch__thumb"></span>
  </button>
</template>

<script setup>
defineProps({
  modelValue: Boolean,
  label: { type: String, default: '切换' },
  disabled: Boolean
})

defineEmits(['update:modelValue'])
</script>

<style scoped>
.ui-switch {
  position: relative;
  flex: none;
  width: 38px;
  height: 22px;
  padding: 0;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard);
}

.ui-switch.is-on {
  background: var(--accent);
  border-color: var(--accent);
}

.ui-switch:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ui-switch__thumb {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 16px;
  height: 16px;
  border-radius: 50%;
  background: var(--surface-4);
  box-shadow: var(--elevation-1);
  transition: transform var(--dur-pop) var(--spring-soft);
}

.ui-switch.is-on .ui-switch__thumb {
  transform: translateX(16px);
}

@media (prefers-reduced-motion: reduce) {
  .ui-switch__thumb {
    transition: none;
  }
}
</style>