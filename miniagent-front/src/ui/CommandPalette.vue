<template>
  <Teleport to="body">
    <Transition name="ui-palette">
      <div v-if="modelValue" class="ui-palette" @click.self="close">
        <div class="ui-palette__dialog" role="dialog" aria-modal="true" aria-label="命令面板">
          <div class="ui-palette__search">
            <Icon class="ui-palette__search-icon" name="search" :size="21" />
            <input
              ref="inputRef"
              v-model="query"
              class="ui-palette__input"
              type="text"
              enterkeyhint="go"
              autocomplete="off"
              spellcheck="false"
              role="combobox"
              aria-autocomplete="list"
              :aria-expanded="true"
              :aria-controls="listboxId"
              :aria-activedescendant="activeOptionId"
              placeholder="输入命令或页面名称…"
              aria-label="搜索命令"
              @keydown="onInputKeydown"
            />
            <button
              v-if="query"
              type="button"
              class="ui-palette__clear"
              tabindex="-1"
              aria-label="清空搜索"
              @mousedown.prevent
              @click="clearQuery"
            >清空</button>
            <IconButton label="关闭命令面板" tabindex="-1" aria-keyshortcuts="Escape" @click="close">
              <Icon name="close" :size="18" />
            </IconButton>
          </div>

          <div ref="listRef" class="ui-palette__list">
            <div :id="listboxId" role="listbox" aria-label="命令列表">
              <template v-for="(command, index) in filteredCommands" :key="command.id">
                <p
                  v-if="!keyword && command.group && command.group !== filteredCommands[index - 1]?.group"
                  class="ui-palette__group"
                  aria-hidden="true"
                >{{ command.group }}</p>
                <button
                  :id="optionId(index)"
                  type="button"
                  role="option"
                  tabindex="-1"
                  class="ui-palette__item"
                  :class="{ 'is-active': index === activeIndex }"
                  :aria-selected="index === activeIndex"
                  :aria-label="command.label"
                  @mousemove="activeIndex = index"
                  @mousedown.prevent
                  @click="run(command)"
                >
                  <Icon :name="command.icon || 'command'" :size="20" />
                  <span class="ui-palette__item-label">
                    <template v-if="command.match">
                      {{ command.match.before }}<mark>{{ command.match.text }}</mark>{{ command.match.after }}
                    </template>
                    <template v-else>{{ command.label }}</template>
                  </span>
                  <Icon class="ui-palette__arrow" name="arrow-right" :size="18" />
                </button>
              </template>
            </div>
            <EmptyState
              v-if="!filteredCommands.length"
              class="ui-palette__empty"
              role="status"
              :illustration="searchArt"
              title="没有匹配的命令"
            />
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import Icon from './Icon.vue'
import IconButton from './IconButton.vue'
import EmptyState from './EmptyState.vue'
import searchArt from '@/assets/paper-search.webp'
import { isTopOverlay, nextOverlayId, popOverlay, pushOverlay } from './overlayStack'

const props = defineProps({
  modelValue: Boolean,
  commands: { type: Array, default: () => [] }
})

const emit = defineEmits(['update:modelValue'])

const paletteId = useId()
const layerId = nextOverlayId()
const listboxId = `${paletteId}-listbox`
const query = ref('')
const activeIndex = ref(0)
const inputRef = ref(null)
const listRef = ref(null)
let previousFocus = null

const keyword = computed(() => query.value.trim().toLowerCase())
const filteredCommands = computed(() => {
  const term = keyword.value
  if (!term) return props.commands
  const direct = []
  const related = []
  for (const command of props.commands) {
    const start = command.label.toLowerCase().indexOf(term)
    if (start >= 0) {
      const end = start + term.length
      const match = {
        before: command.label.slice(0, start),
        text: command.label.slice(start, end),
        after: command.label.slice(end)
      }
      direct.push({ ...command, match })
    } else {
      const aliases = [command.hint, command.group, ...(command.keywords || [])]
      if (aliases.some(text => text?.toLowerCase().includes(term))) related.push(command)
    }
  }
  return [...direct, ...related]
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

function clearQuery() {
  query.value = ''
  inputRef.value?.focus()
}

function run(command) {
  if (!command) return
  close()
  command.run?.()
}

function onInputKeydown(event) {
  if (event.isComposing || event.keyCode === 229) return
  const count = filteredCommands.value.length
  if (!count) return
  if (event.key === 'Enter') {
    event.preventDefault()
    run(filteredCommands.value[activeIndex.value])
    return
  }
  if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return
  event.preventDefault()
  const step = event.key === 'ArrowDown' ? 1 : -1
  activeIndex.value = (activeIndex.value + step + count) % count
  nextTick(() => {
    if (activeIndex.value === 0) listRef.value?.scrollTo?.(0, 0)
    else listRef.value?.querySelector('.is-active')?.scrollIntoView?.({ block: 'nearest' })
  })
}

function onGlobalKeydown(event) {
  if (!isTopOverlay(layerId) || event.isComposing || event.keyCode === 229) return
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

watch(query, () => {
  activeIndex.value = 0
  if (listRef.value) listRef.value.scrollTop = 0
})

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
      pushOverlay(layerId)
      document.addEventListener('keydown', onGlobalKeydown, true)
      await nextTick()
      inputRef.value?.focus()
    } else {
      popOverlay(layerId)
      document.removeEventListener('keydown', onGlobalKeydown, true)
      previousFocus?.focus?.()
      previousFocus = null
    }
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  popOverlay(layerId)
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
  padding: min(16dvh, 160px) 16px 16px;
  background: var(--scrim);
  backdrop-filter: blur(4px);
}

.ui-palette__dialog {
  display: flex;
  flex-direction: column;
  width: min(100%, 520px);
  max-height: 100%;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-4);
  box-shadow: var(--elevation-3);
  overflow: hidden;
}

.ui-palette__search {
  display: flex;
  flex: none;
  align-items: center;
  gap: 10px;
  padding: 11px 12px 11px 19px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.ui-palette__search-icon {
  color: var(--accent);
}

.ui-palette__input {
  flex: 1;
  min-width: 0;
  height: 32px;
  padding: 0;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--content-primary);
  font-size: var(--text-body);
  caret-color: var(--accent);
}

.ui-palette__input::placeholder {
  color: var(--content-muted);
}

.ui-palette__clear {
  flex: none;
  padding: 6px 4px;
  border: 0;
  background: transparent;
  color: var(--accent);
  cursor: pointer;
  font-size: var(--text-sm);
}

.ui-palette__clear:hover {
  color: var(--accent-strong);
  text-decoration: underline;
}

.ui-palette__list {
  min-height: 0;
  padding: 8px;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scroll-padding-block: 8px;
}

.ui-palette__group {
  padding: 4px 12px 6px;
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

.ui-palette__item + .ui-palette__group {
  margin-top: 6px;
  padding-top: 10px;
  border-top: 1px solid var(--stroke-subtle);
}

.ui-palette__item {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  min-height: 40px;
  padding: 6px 12px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--content-secondary);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-press), color var(--dur-press);
}

.ui-palette__item.is-active {
  color: var(--accent-strong);
  background: var(--accent-soft);
}

.ui-palette__item-label {
  flex: 1;
  overflow-wrap: anywhere;
  font-size: var(--text-base);
}

.ui-palette__item-label mark {
  color: var(--accent-strong);
  background: var(--accent-soft-hover);
  border-radius: 3px;
}

.ui-palette__arrow {
  opacity: 0;
  transform: translateX(-4px);
  transition: opacity var(--dur-press), transform var(--dur-hover) var(--ease-standard);
}

.is-active .ui-palette__arrow {
  opacity: 1;
  transform: none;
}

.ui-palette__empty {
  --empty-art-width: 150px;
  padding: 22px 12px;
}

@media (max-width: 540px), (max-height: 540px) {
  .ui-palette {
    padding: max(12px, env(safe-area-inset-top)) 10px max(12px, env(safe-area-inset-bottom));
  }

  .ui-palette__search {
    padding: 8px 8px 8px 16px;
    gap: 6px;
  }

  .ui-palette__input {
    font-size: var(--text-lg);
  }

  .ui-palette__item {
    min-height: 44px;
  }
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
