<template>
  <textarea
    ref="textareaRef"
    v-bind="$attrs"
    class="ui-textarea"
    :value="modelValue"
    :placeholder="placeholder"
    :disabled="disabled"
    :rows="rows"
    @input="handleInput"
  ></textarea>
</template>

<script setup>
import { nextTick, onMounted, ref, watch } from 'vue'

defineOptions({ inheritAttrs: false })

const props = defineProps({
  modelValue: { type: String, default: '' },
  placeholder: { type: String, default: '' },
  disabled: Boolean,
  rows: { type: Number, default: 1 },
  maxRows: { type: Number, default: 8 }
})

const emit = defineEmits(['update:modelValue'])

const textareaRef = ref(null)

function resize() {
  const el = textareaRef.value
  if (!el) return
  const style = window.getComputedStyle(el)
  const lineHeight = Number.parseFloat(style.lineHeight) || 22
  const verticalPadding = Number.parseFloat(style.paddingTop) + Number.parseFloat(style.paddingBottom)
  const maxHeight = lineHeight * props.maxRows + verticalPadding
  el.style.height = 'auto'
  const nextHeight = Math.min(el.scrollHeight, maxHeight)
  el.style.height = `${nextHeight}px`
  el.style.overflowY = el.scrollHeight > maxHeight ? 'auto' : 'hidden'
}

function handleInput(event) {
  emit('update:modelValue', event.target.value)
  resize()
}

watch(
  () => props.modelValue,
  () => nextTick(resize)
)

onMounted(resize)

defineExpose({
  focus: () => textareaRef.value?.focus(),
  blur: () => textareaRef.value?.blur(),
  resize
})
</script>

<style scoped>
.ui-textarea {
  display: block;
  width: 100%;
  min-height: 36px;
  padding: 10px 12px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-sm);
  background: var(--surface-3);
  color: var(--content-primary);
  font-size: var(--text-md);
  line-height: 1.6;
  resize: none;
  outline: 0;
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

.ui-textarea:focus {
  border-color: color-mix(in srgb, var(--accent) 48%, transparent);
  box-shadow: var(--focus-ring);
}

.ui-textarea::placeholder {
  color: var(--content-muted);
}

.ui-textarea:disabled {
  opacity: 0.55;
}
</style>