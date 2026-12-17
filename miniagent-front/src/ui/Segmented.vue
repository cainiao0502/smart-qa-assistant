<template>
  <div ref="rootRef" class="ui-segmented" role="tablist" :aria-label="label">
    <button
      v-for="(option, index) in options"
      :key="option.value"
      :id="option.tabId"
      :aria-controls="option.panelId"
      type="button"
      role="tab"
      class="ui-segmented__item"
      :class="{ 'is-active': option.value === modelValue }"
      :aria-selected="option.value === modelValue"
      :tabindex="option.value === modelValue ? 0 : -1"
      @click="$emit('update:modelValue', option.value)"
      @keydown="onKeydown($event, index)"
    >
      <slot :option="option" :selected="option.value === modelValue">{{ option.label }}</slot>
    </button>
  </div>
</template>

<script setup>
import { nextTick, ref } from 'vue'

const props = defineProps({
  modelValue: { type: [String, Number], default: '' },
  options: { type: Array, default: () => [] },
  label: { type: String, default: '视图切换' }
})

const emit = defineEmits(['update:modelValue'])

const rootRef = ref(null)

function selectAt(index) {
  const option = props.options[index]
  if (!option) return
  emit('update:modelValue', option.value)
  nextTick(() => {
    rootRef.value?.querySelectorAll('[role="tab"]')[index]?.focus()
  })
}

function onKeydown(event, index) {
  if (!props.options.length) return
  const key = event.key
  if (!['ArrowRight', 'ArrowLeft', 'Home', 'End'].includes(key)) return
  event.preventDefault()

  let nextIndex = index
  if (key === 'ArrowRight') nextIndex = (index + 1) % props.options.length
  if (key === 'ArrowLeft') nextIndex = (index - 1 + props.options.length) % props.options.length
  if (key === 'Home') nextIndex = 0
  if (key === 'End') nextIndex = props.options.length - 1
  selectAt(nextIndex)
}
</script>

<style scoped>
.ui-segmented {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-2);
}

.ui-segmented__item {
  height: 28px;
  padding: 0 11px;
  border: 0;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard);
}

.ui-segmented__item:hover {
  color: var(--content-primary);
}

.ui-segmented__item.is-active {
  background: var(--surface-3);
  color: var(--content-primary);
  box-shadow: var(--elevation-1);
}
</style>
