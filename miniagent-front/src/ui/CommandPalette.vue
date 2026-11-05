<template>
  <Teleport to="body">
    <Transition name="ui-palette">
      <div v-if="modelValue" class="ui-palette" @click.self="close">
        <div ref="dialogRef" class="ui-palette__dialog" role="dialog" aria-modal="true" aria-label="命令面板">
          <div class="ui-palette__search">
            <svg class="ui-palette__search-icon" width="15" height="15" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <circle cx="7" cy="7" r="4.6" stroke="currentColor" stroke-width="1.5" />
              <path d="M10.5 10.5 14 14" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
            </svg>
            <input
              ref="inputRef"
              v-model="query"
              class="ui-palette__input"
              type="text"
              role="combobox"
              aria-autocomplete="list"
              :aria-expanded="true"
              :aria-controls="listboxId"
              :aria-activedescendant="activeOptionId"
              placeholder="输入命令或页面名称…"
              aria-label="搜索命令"
              @keydown.down.prevent="move(1)"
              @keydown.up.prevent="move(-1)"
              @keydown.enter.prevent="runActive"
              @keydown.esc.prevent="close"
            />
            <Kbd>Esc</Kbd>
          </div>

          <div :id="listboxId" class="ui-palette__list" role="listbox" aria-label="命令列表">
            <button
              v-for="(command, index) in filteredCommands"
              :id="optionId(index)"
              :key="command.id"
              type="button"
              role="option"
              class="ui-palette__item"
              :class="{ 'is-active': index === activeIndex }"
              :aria-selected="index === activeIndex"
              @mouseenter="activeIndex = index"
              @click="run(command)"
            >
              <span class="ui-palette__item-label">{{ command.label }}</span>
              <span v-if="command.hint" class="ui-palette__item-hint">{{ command.hint }}</span>
            </button>
          </div>
          <p v-if="!filteredCommands.length" class="ui-palette__empty" role="status">没有匹配的命令</p>

          <div class="ui-palette__footer">
            <span><Kbd>↑</Kbd><Kbd>↓</Kbd> 选择</span>
            <span><Kbd>Enter</Kbd> 执行</span>
            <span><Kbd>Esc</Kbd> 关闭</span>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import Kbd from './Kbd.vue'

const props = defineProps({
  modelValue: Boolean,
  commands: { type: Array, default: () => [] }
})

const emit = defineEmits(['update:modelValue'])

const paletteId = useId()
const listboxId = `${paletteId}-listbox`
const query = ref('')
const activeIndex = ref(0)
const inputRef = ref(null)
const dialogRef = ref(null)
let previousFocus = null

const filteredCommands = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return props.commands
  return props.commands.filter((command) => {
    return `${command.label} ${command.hint || ''} ${(command.keywords || []).join(' ')}`
      .toLowerCase()
      .includes(keyword)
  })
})

function optionId(index) {
  return `${paletteId}-option-${index}`
}

const activeOptionId = computed(() => {
  const command = filteredCommands.value[activeIndex.value]
  return command ? optionId(activeIndex.value) : undefined
})

function close() {
  emit('update:modelValue', false)
}

function run(command) {
  if (!command) return
  close()
  command.run?.()
}

function runActive() {
  run(filteredCommands.value[activeIndex.value])
}

function move(direction) {
  if (!filteredCommands.value.length) return
  activeIndex.value = (activeIndex.value + direction + filteredCommands.value.length) % filteredCommands.value.length
}

function onGlobalKeydown(event) {
  if (!props.modelValue) return
  if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    close()
    return
  }
  if (event.key === 'Tab') {
    // 命令面板是搜索型对话框：焦点固定留在输入框，用上下键移动命令。
    event.preventDefault()
    event.stopPropagation()
    inputRef.value?.focus()
  }
}

function scrollActiveIntoView() {
  nextTick(() => {
    dialogRef.value
      ?.querySelector('.ui-palette__item.is-active')
      ?.scrollIntoView?.({ block: 'nearest' })
  })
}

watch(query, () => {
  activeIndex.value = 0
  scrollActiveIntoView()
})

watch(activeIndex, scrollActiveIntoView)

watch(
  () => filteredCommands.value.length,
  (length) => {
    if (activeIndex.value >= length) {
      activeIndex.value = Math.max(0, length - 1)
    }
  }
)

watch(
  () => props.modelValue,
  async (value) => {
    if (value) {
      previousFocus = document.activeElement
      query.value = ''
      activeIndex.value = 0
      document.addEventListener('keydown', onGlobalKeydown, true)
      await nextTick()
      inputRef.value?.focus()
    } else {
      document.removeEventListener('keydown', onGlobalKeydown, true)
      previousFocus?.focus?.()
      previousFocus = null
    }
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onGlobalKeydown, true)
  previousFocus?.focus?.()
  previousFocus = null
})
</script>

<style scoped>
.ui-palette {
  position: fixed;
  inset: 0;
  z-index: var(--z-command);
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding-top: 16vh;
  background: var(--scrim);
}

.ui-palette__dialog {
  width: min(560px, calc(100vw - 32px));
  border: 1px solid var(--glass-border);
  border-radius: var(--radius-lg);
  background: var(--glass-bg-strong);
  box-shadow: var(--elevation-3);
  overflow: hidden;
}

@supports (backdrop-filter: blur(1px)) {
  .ui-palette__dialog {
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
    backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
  }
}

.ui-palette__search {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.ui-palette__search-icon {
  flex: none;
  color: var(--content-muted);
}

.ui-palette__input {
  flex: 1;
  min-width: 0;
  height: 26px;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--content-primary);
  font-size: var(--text-md);
}

.ui-palette__input::placeholder {
  color: var(--content-muted);
}

.ui-palette__list {
  max-height: 320px;
  padding: 6px;
  overflow-y: auto;
}

.ui-palette__item {
  display: flex;
  align-items: baseline;
  gap: 10px;
  width: 100%;
  padding: 9px 10px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--content-primary);
  text-align: left;
  cursor: pointer;
}

.ui-palette__item.is-active {
  background: var(--accent-soft);
}

.ui-palette__item-label {
  font-size: var(--text-base);
}

.ui-palette__item-hint {
  margin-left: auto;
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.ui-palette__empty {
  padding: 22px 12px;
  color: var(--content-muted);
  font-size: var(--text-sm);
  text-align: center;
}

.ui-palette__footer {
  display: flex;
  gap: 14px;
  padding: 8px 14px;
  border-top: 1px solid var(--stroke-subtle);
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.ui-palette__footer span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ui-palette-enter-active,
.ui-palette-leave-active {
  transition: opacity var(--dur-pop) var(--ease-standard);
}

.ui-palette-enter-active .ui-palette__dialog,
.ui-palette-leave-active .ui-palette__dialog {
  transition:
    transform var(--dur-modal) var(--spring-soft),
    opacity var(--dur-pop) var(--ease-standard);
}

.ui-palette-enter-from,
.ui-palette-leave-to {
  opacity: 0;
}

.ui-palette-enter-from .ui-palette__dialog,
.ui-palette-leave-to .ui-palette__dialog {
  transform: translateY(-8px) scale(0.98);
  opacity: 0;
}
</style>