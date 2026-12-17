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
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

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
let observer

function resize() {
  const el = textareaRef.value
  if (!el) return
  const style = window.getComputedStyle(el)
  const lineHeight = Number.parseFloat(style.lineHeight) || 22
  const verticalPadding = Number.parseFloat(style.paddingTop) + Number.parseFloat(style.paddingBottom)
  const borders = Number.parseFloat(style.borderTopWidth) + Number.parseFloat(style.borderBottomWidth)
  const maxHeight = lineHeight * props.maxRows + verticalPadding
  const previousScroll = el.scrollTop
  el.style.height = 'auto'
  el.style.overflowY = 'hidden'
  const nextHeight = Math.min(el.scrollHeight, maxHeight)
  el.style.height = `${Math.ceil(nextHeight + borders)}px`
  el.style.overflowY = 'auto'
  if (previousScroll) el.scrollTop = previousScroll
}

function handleInput(event) {
  emit('update:modelValue', event.target.value)
}

watch(() => [props.modelValue, props.rows, props.maxRows], resize, { flush: 'post' })

onMounted(() => {
  resize()
  if (typeof ResizeObserver === 'undefined') return
  let width = textareaRef.value.offsetWidth
  observer = new ResizeObserver(() => {
    const nextWidth = textareaRef.value?.offsetWidth
    if (!nextWidth || nextWidth === width) return
    width = nextWidth
    resize()
  })
  observer.observe(textareaRef.value, { box: 'border-box' })
})

onBeforeUnmount(() => observer?.disconnect())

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
