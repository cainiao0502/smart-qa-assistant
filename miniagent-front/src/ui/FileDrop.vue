<template>
  <div
    class="ui-file-drop"
    :class="{ 'is-dragging': dragging, 'is-disabled': disabled }"
    @dragenter.prevent="onDragEnter"
    @dragover.prevent
    @dragleave.prevent="onDragLeave"
    @drop.prevent="onDrop"
  >
    <slot />

    <div v-if="dragging" class="ui-file-drop__overlay" aria-hidden="true">
      <div class="ui-file-drop__card">
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path d="M12 16V4m0 0L7.5 8.5M12 4l4.5 4.5M4 16.5V19a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-2.5" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        <span>{{ overlayText }}</span>
      </div>
    </div>

    <input
      ref="inputRef"
      class="ui-file-drop__input"
      type="file"
      :accept="accept"
      :multiple="multiple"
      :disabled="disabled"
      @change="onInputChange"
    />
  </div>
</template>

<script setup>
import { ref } from 'vue'

const props = defineProps({
  accept: { type: String, default: '' },
  multiple: Boolean,
  disabled: Boolean,
  overlayText: { type: String, default: '松手即可上传文档' }
})

const emit = defineEmits(['files', 'reject'])

const inputRef = ref(null)
const dragging = ref(false)
let dragDepth = 0

function openPicker() {
  if (props.disabled) return
  inputRef.value?.click()
}

function splitValid(files) {
  const list = [...files]
  if (!props.accept) return { valid: list, invalid: [] }

  const extensions = props.accept
    .split(',')
    .map((item) => item.trim().toLowerCase())
    .filter((item) => item.startsWith('.'))

  if (!extensions.length) return { valid: list, invalid: [] }

  const valid = []
  const invalid = []
  for (const file of list) {
    const lower = file.name.toLowerCase()
    if (extensions.some((extension) => lower.endsWith(extension))) {
      valid.push(file)
    } else {
      invalid.push(file)
    }
  }
  return { valid, invalid }
}

function emitFiles(files) {
  const { valid, invalid } = splitValid(files)
  if (valid.length) emit('files', props.multiple ? valid : valid.slice(0, 1))
  if (invalid.length) emit('reject', invalid)
}

function onDragEnter(event) {
  if (props.disabled) return
  dragDepth += 1
  if (event.dataTransfer?.types?.includes('Files')) {
    dragging.value = true
  }
}

function onDragLeave() {
  dragDepth = Math.max(0, dragDepth - 1)
  if (dragDepth === 0) {
    dragging.value = false
  }
}

function onDrop(event) {
  dragDepth = 0
  dragging.value = false
  if (props.disabled) return
  const files = event.dataTransfer?.files
  if (files?.length) emitFiles(files)
}

function onInputChange(event) {
  const files = event.target.files
  if (files?.length) emitFiles(files)
  event.target.value = ''
}

defineExpose({ openPicker })
</script>

<style scoped>
.ui-file-drop {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

.ui-file-drop__input {
  display: none;
}

.ui-file-drop__overlay {
  position: absolute;
  inset: 8px;
  z-index: var(--z-sticky);
  display: grid;
  place-items: center;
  border: 1.5px dashed color-mix(in srgb, var(--accent) 55%, transparent);
  border-radius: var(--radius-lg);
  background: color-mix(in srgb, var(--accent-soft) 80%, var(--surface-2));
  pointer-events: none;
}

.ui-file-drop__card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 18px;
  border-radius: var(--radius-pill);
  background: var(--surface-3);
  box-shadow: var(--elevation-2);
  color: var(--accent);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.ui-file-drop.is-disabled {
  opacity: 0.6;
}
</style>