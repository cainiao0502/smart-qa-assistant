<template>
  <div ref="rootRef" class="ui-select" :class="{ 'is-open': open, 'is-disabled': disabled }">
    <button
      ref="triggerRef"
      type="button"
      class="ui-select__trigger"
      :disabled="disabled"
      :aria-expanded="open"
      :aria-label="label || placeholder"
      :aria-controls="open ? listboxId : undefined"
      aria-haspopup="listbox"
      @click="toggle"
      @keydown.down.prevent="openPanel"
      @keydown.esc.prevent="closePanel"
    >
      <span class="ui-select__value">
        <template v-if="multiple">
          <template v-if="selectedOptions.length">
            <Chip
              v-for="option in visibleSelected"
              :key="option.value"
              tone="neutral"
            >
              {{ option.label }}
            </Chip>
            <span v-if="hiddenCount" class="ui-select__more">+{{ hiddenCount }}</span>
          </template>
          <span v-else class="ui-select__placeholder">{{ placeholder }}</span>
        </template>
        <template v-else>
          <span v-if="selectedOption" class="ui-select__single">{{ selectedOption.label }}</span>
          <span v-else class="ui-select__placeholder">{{ placeholder }}</span>
        </template>
      </span>
      <svg class="ui-select__chevron" viewBox="0 0 12 12" width="12" height="12" aria-hidden="true">
        <path d="M2.5 4.5 6 8l3.5-3.5" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
    </button>

    <Teleport to="body">
      <Transition name="ui-select-pop">
        <div
          v-if="open"
          :id="listboxId"
          ref="panelRef"
          class="ui-select__panel"
          :style="panelStyle"
          role="listbox"
          :aria-label="label || placeholder"
          :aria-multiselectable="multiple"
          @keydown.down.prevent="move(1)"
          @keydown.up.prevent="move(-1)"
          @keydown.home.prevent="moveToEdge('first')"
          @keydown.end.prevent="moveToEdge('last')"
          @keydown.enter.prevent="chooseActive"
          @keydown.tab.stop="onPanelTab"
          @keydown.esc.stop.prevent="closePanel"
        >
          <div v-if="searchable" class="ui-select__search">
            <input
              ref="searchRef"
              v-model="query"
              class="ui-select__search-input"
              type="text"
              role="combobox"
              aria-autocomplete="list"
              aria-expanded="true"
              :aria-controls="listboxId"
              :aria-activedescendant="activeOptionId"
              placeholder="搜索…"
            />
          </div>
          <div class="ui-select__list">
            <button
              v-for="(option, index) in filteredOptions"
              :id="optionId(index)"
              :key="option.value"
              type="button"
              role="option"
              class="ui-select__option"
              :class="{ 'is-selected': isSelected(option.value), 'is-active': index === activeIndex }"
              :aria-selected="isSelected(option.value)"
              :disabled="option.disabled"
              @click="choose(option)"
              @focus="activeIndex = index"
              @mouseenter="activeIndex = index"
            >
              <span class="ui-select__option-copy">
                <span class="ui-select__option-label">{{ option.label }}</span>
                <span v-if="option.hint" class="ui-select__option-hint">{{ option.hint }}</span>
              </span>
              <svg v-if="isSelected(option.value)" class="ui-select__check" viewBox="0 0 12 12" width="12" height="12" aria-hidden="true">
                <path d="M2 6.2 4.8 9 10 3.4" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
            </button>
            <p v-if="!filteredOptions.length" class="ui-select__empty">没有匹配项</p>
          </div>
        </div>
      </Transition>
    </Teleport>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import Chip from './Chip.vue'

const props = defineProps({
  modelValue: { type: [String, Number, Array], default: '' },
  options: { type: Array, default: () => [] },
  multiple: Boolean,
  searchable: Boolean,
  placeholder: { type: String, default: '请选择' },
  label: { type: String, default: '' },
  disabled: Boolean,
  maxTagCount: { type: Number, default: 2 }
})

const emit = defineEmits(['update:modelValue'])

const selectId = useId()
const listboxId = `${selectId}-listbox`
const open = ref(false)
const query = ref('')
const activeIndex = ref(0)
const rootRef = ref(null)
const triggerRef = ref(null)
const panelRef = ref(null)
const searchRef = ref(null)
const panelStyle = ref({})

const selectedValues = computed(() => {
  if (props.multiple) {
    return Array.isArray(props.modelValue) ? props.modelValue : []
  }
  return props.modelValue === '' || props.modelValue === null || props.modelValue === undefined
    ? []
    : [props.modelValue]
})

const selectedOptions = computed(() => {
  return props.options.filter((option) => selectedValues.value.includes(option.value))
})

const visibleSelected = computed(() => selectedOptions.value.slice(0, props.maxTagCount))
const hiddenCount = computed(() => Math.max(selectedOptions.value.length - props.maxTagCount, 0))
const selectedOption = computed(() => selectedOptions.value[0] || null)

const filteredOptions = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return props.options
  return props.options.filter((option) => {
    return `${option.label} ${option.hint || ''}`.toLowerCase().includes(keyword)
  })
})

function isSelected(value) {
  return selectedValues.value.includes(value)
}

function optionId(index) {
  return `${selectId}-option-${index}`
}

const activeOptionId = computed(() => {
  const option = filteredOptions.value[activeIndex.value]
  return option ? optionId(activeIndex.value) : undefined
})

function initialActiveIndex() {
  const list = filteredOptions.value
  const selectedIndex = list.findIndex((option) => !option.disabled && isSelected(option.value))
  if (selectedIndex >= 0) return selectedIndex
  const firstEnabled = list.findIndex((option) => !option.disabled)
  return firstEnabled >= 0 ? firstEnabled : 0
}

function scrollActiveIntoView() {
  const node = panelRef.value?.querySelector('.ui-select__option.is-active')
  node?.scrollIntoView?.({ block: 'nearest' })
}

function positionPanel() {
  const trigger = triggerRef.value
  if (!trigger) return
  const rect = trigger.getBoundingClientRect()
  const width = Math.max(rect.width, 220)
  const margin = 8
  const left = Math.min(Math.max(margin, rect.left), window.innerWidth - width - margin)
  const estimatedHeight = Math.min(320, 52 + filteredOptions.value.length * 42)
  const below = rect.bottom + 6
  const top = below + estimatedHeight > window.innerHeight - margin
    ? Math.max(margin, rect.top - estimatedHeight - 6)
    : below
  panelStyle.value = {
    top: `${top}px`,
    left: `${left}px`,
    width: `${width}px`
  }
}

function openPanel() {
  if (props.disabled || open.value) return
  open.value = true
  query.value = ''
  activeIndex.value = initialActiveIndex()
  nextTick(() => {
    positionPanel()
    if (props.searchable) {
      searchRef.value?.focus()
      scrollActiveIntoView()
      return
    }
    const target = panelRef.value?.querySelector('.ui-select__option.is-active')
      || panelRef.value?.querySelector('.ui-select__option:not([disabled])')
    target?.focus()
  })
}

function closePanel() {
  open.value = false
  triggerRef.value?.focus()
}

function toggle() {
  open.value ? closePanel() : openPanel()
}

function choose(option) {
  if (!option || option.disabled) return
  if (props.multiple) {
    const next = new Set(selectedValues.value)
    next.has(option.value) ? next.delete(option.value) : next.add(option.value)
    emit('update:modelValue', props.options.filter((item) => next.has(item.value)).map((item) => item.value))
    query.value = ''
    nextTick(positionPanel)
    return
  }
  emit('update:modelValue', option.value)
  closePanel()
}

function move(direction) {
  const list = filteredOptions.value
  if (!list.length) return

  let nextIndex = activeIndex.value
  for (let step = 0; step < list.length; step += 1) {
    nextIndex = (nextIndex + direction + list.length) % list.length
    if (!list[nextIndex]?.disabled) {
      activeIndex.value = nextIndex
      break
    }
  }

  if (props.searchable) {
    nextTick(scrollActiveIntoView)
    return
  }
  nextTick(() => {
    panelRef.value?.querySelector('.ui-select__option.is-active')?.focus()
  })
}

function moveToEdge(edge) {
  const list = filteredOptions.value
  if (!list.length) return
  const start = edge === 'first' ? -1 : 0
  const direction = edge === 'first' ? 1 : -1
  let nextIndex = start
  for (let step = 0; step < list.length; step += 1) {
    nextIndex = (nextIndex + direction + list.length) % list.length
    if (!list[nextIndex]?.disabled) {
      activeIndex.value = nextIndex
      break
    }
  }
  if (props.searchable) {
    nextTick(scrollActiveIntoView)
    return
  }
  nextTick(() => {
    panelRef.value?.querySelector('.ui-select__option.is-active')?.focus()
  })
}

function chooseActive() {
  const option = filteredOptions.value[activeIndex.value]
  if (option && !option.disabled) choose(option)
}

function onPanelTab() {
  // 关闭浮层并把焦点还给触发器，浏览器随后会把焦点移到抽屉内的下一个控件；
  // 这样 Tab 不会从 teleport 到 body 的列表逃出焦点陷阱。
  closePanel()
}

function onPointerDown(event) {
  if (!open.value) return
  if (rootRef.value?.contains(event.target) || panelRef.value?.contains(event.target)) return
  open.value = false
}

function onViewportChange() {
  if (open.value) positionPanel()
}

watch(query, () => {
  activeIndex.value = initialActiveIndex()
})

watch(
  () => filteredOptions.value.length,
  (length) => {
    if (activeIndex.value >= length) {
      activeIndex.value = Math.max(0, length - 1)
    }
  }
)

watch(open, (value) => {
  if (value) {
    document.addEventListener('pointerdown', onPointerDown, true)
    window.addEventListener('resize', onViewportChange)
    window.addEventListener('scroll', onViewportChange, true)
  } else {
    document.removeEventListener('pointerdown', onPointerDown, true)
    window.removeEventListener('resize', onViewportChange)
    window.removeEventListener('scroll', onViewportChange, true)
  }
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onPointerDown, true)
  window.removeEventListener('resize', onViewportChange)
  window.removeEventListener('scroll', onViewportChange, true)
})
</script>

<style scoped>
.ui-select {
  position: relative;
  min-width: 0;
}

.ui-select__trigger {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  min-height: 36px;
  padding: 4px 10px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-sm);
  background: var(--surface-3);
  color: var(--content-primary);
  text-align: left;
  cursor: pointer;
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

.ui-select__trigger:hover {
  border-color: color-mix(in srgb, var(--accent) 32%, transparent);
}

.ui-select.is-open .ui-select__trigger {
  border-color: color-mix(in srgb, var(--accent) 48%, transparent);
  box-shadow: var(--focus-ring);
}

.ui-select__value {
  display: flex;
  align-items: center;
  gap: 5px;
  flex: 1;
  min-width: 0;
  flex-wrap: wrap;
}

.ui-select__single {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-md);
}

.ui-select__placeholder {
  color: var(--content-muted);
  font-size: var(--text-md);
}

.ui-select__more {
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.ui-select__chevron {
  flex: none;
  color: var(--content-muted);
  transition: transform var(--dur-pop) var(--ease-standard);
}

.ui-select.is-open .ui-select__chevron {
  transform: rotate(180deg);
}

.ui-select.is-disabled {
  opacity: 0.55;
}

.ui-select__panel {
  position: fixed;
  z-index: var(--z-popover);
  display: flex;
  flex-direction: column;
  max-height: 320px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-md);
  background: var(--glass-bg-strong);
  box-shadow: var(--elevation-3);
  overflow: hidden;
}

@supports (backdrop-filter: blur(1px)) {
  .ui-select__panel {
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
    backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
  }
}

.ui-select__search {
  padding: 8px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.ui-select__search-input {
  width: 100%;
  height: 30px;
  padding: 0 10px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xs);
  background: var(--surface-2);
  color: var(--content-primary);
  font-size: var(--text-base);
  outline: 0;
}

.ui-select__list {
  padding: 4px;
  overflow-y: auto;
}

.ui-select__option {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 7px 9px;
  border: 0;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-primary);
  text-align: left;
  cursor: pointer;
}

.ui-select__option.is-active {
  background: var(--accent-soft);
}

.ui-select__option.is-selected {
  color: var(--accent);
}

.ui-select__option:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.ui-select__option-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
  flex: 1;
  min-width: 0;
}

.ui-select__option-label {
  font-size: var(--text-base);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ui-select__option-hint {
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.ui-select__check {
  flex: none;
}

.ui-select__empty {
  padding: 18px 12px;
  color: var(--content-muted);
  font-size: var(--text-sm);
  text-align: center;
}

.ui-select-pop-enter-active,
.ui-select-pop-leave-active {
  transition:
    opacity var(--dur-pop) var(--ease-standard),
    transform var(--dur-pop) var(--ease-standard);
  transform-origin: top center;
}

.ui-select-pop-enter-from,
.ui-select-pop-leave-to {
  opacity: 0;
  transform: translateY(-4px) scale(0.98);
}
</style>