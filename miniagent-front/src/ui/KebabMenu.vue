<template>
  <div ref="rootRef" class="ui-kebab">
    <IconButton
      :label="label"
      :disabled="disabled"
      :active="open"
      aria-haspopup="menu"
      :aria-expanded="open"
      :aria-controls="open ? panelId : undefined"
      @click.stop="toggle"
    >
      <svg width="16" height="16" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <circle cx="3.2" cy="8" r="1.25" fill="currentColor" />
        <circle cx="8" cy="8" r="1.25" fill="currentColor" />
        <circle cx="12.8" cy="8" r="1.25" fill="currentColor" />
      </svg>
    </IconButton>
  </div>

  <Teleport to="body">
    <Transition name="ui-kebab-pop">
      <div
        v-if="open"
        :id="panelId"
        ref="panelRef"
        class="ui-kebab__panel"
        :style="panelStyle"
        role="menu"
        :aria-label="label"
        @keydown="onPanelKeydown"
      >
        <button
          v-for="item in items"
          :key="item.key"
          type="button"
          role="menuitem"
          class="ui-kebab__item"
          :class="{
            'is-danger': item.danger,
            'has-separator': item.separatorBefore
          }"
          :disabled="item.disabled"
          @click.stop="choose(item)"
        >
          <component :is="item.icon" v-if="item.icon" class="ui-kebab__icon" />
          <span>{{ item.label }}</span>
        </button>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup>
import { nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import IconButton from './IconButton.vue'

const props = defineProps({
  items: { type: Array, default: () => [] },
  label: { type: String, default: '更多操作' },
  align: {
    type: String,
    default: 'end',
    validator: (value) => ['start', 'end'].includes(value)
  },
  disabled: Boolean
})

const emit = defineEmits(['select'])

const panelId = `${useId()}-menu`
const rootRef = ref(null)
const panelRef = ref(null)
const open = ref(false)
const panelStyle = ref({})

function positionPanel() {
  const trigger = rootRef.value?.querySelector('button')
  if (!trigger) return
  const rect = trigger.getBoundingClientRect()
  const width = Math.max(rect.width, 168)
  const estimatedHeight = Math.min(props.items.length * 34 + 12, 320)
  const openUp = rect.bottom + estimatedHeight + 8 > window.innerHeight
  const left = props.align === 'end' ? rect.right - width : rect.left
  panelStyle.value = {
    top: `${openUp ? Math.max(8, rect.top - estimatedHeight - 6) : rect.bottom + 6}px`,
    left: `${Math.min(Math.max(8, left), window.innerWidth - width - 8)}px`,
    width: `${width}px`
  }
}

async function toggle() {
  if (props.disabled) return
  open.value = !open.value
  if (open.value) {
    await nextTick()
    positionPanel()
    panelRef.value?.querySelector('.ui-kebab__item:not([disabled])')?.focus()
  }
}

function close(restoreFocus = false) {
  open.value = false
  if (restoreFocus) {
    rootRef.value?.querySelector('button')?.focus()
  }
}

function choose(item) {
  if (item.disabled) return
  emit('select', item.key)
  close(true)
}

function onPanelKeydown(event) {
  if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    close(true)
    return
  }

  if (event.key === 'Tab') {
    // 关闭菜单并把焦点还给触发器，浏览器随后移动到抽屉内下一个控件。
    event.stopPropagation()
    close(true)
    return
  }

  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault()
    const items = [...(panelRef.value?.querySelectorAll('.ui-kebab__item:not([disabled])') || [])]
    if (!items.length) return
    const current = items.indexOf(document.activeElement)
    const next = event.key === 'ArrowDown'
      ? (current + 1) % items.length
      : (current - 1 + items.length) % items.length
    items[next]?.focus()
    return
  }

  if (event.key === 'Home' || event.key === 'End') {
    event.preventDefault()
    const items = [...(panelRef.value?.querySelectorAll('.ui-kebab__item:not([disabled])') || [])]
    const target = event.key === 'Home' ? items[0] : items[items.length - 1]
    target?.focus()
  }
}

function onPointerDown(event) {
  if (!open.value) return
  if (rootRef.value?.contains(event.target) || panelRef.value?.contains(event.target)) return
  close(false)
}

function onViewportChange() {
  if (open.value) positionPanel()
}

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
.ui-kebab {
  display: inline-flex;
}

.ui-kebab__panel {
  position: fixed;
  z-index: var(--z-popover);
  padding: 5px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-md);
  background: var(--surface-3);
  box-shadow: var(--elevation-3);
}

.ui-kebab__item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  height: 32px;
  padding: 0 10px;
  border: 0;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-primary);
  font-size: var(--text-base);
  text-align: left;
  cursor: pointer;
}

.ui-kebab__item:hover:not(:disabled),
.ui-kebab__item:focus-visible {
  background: var(--surface-sunken);
}

.ui-kebab__item.is-danger {
  color: var(--status-danger);
}

.ui-kebab__item.has-separator {
  margin-top: 5px;
  border-top: 1px solid var(--stroke-subtle);
  border-radius: 0 0 var(--radius-xs) var(--radius-xs);
  padding-top: 5px;
  height: 37px;
}

.ui-kebab__item:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ui-kebab__icon {
  width: 14px;
  height: 14px;
  flex: none;
}

.ui-kebab-pop-enter-active,
.ui-kebab-pop-leave-active {
  transition:
    opacity var(--dur-pop) var(--ease-standard),
    transform var(--dur-pop) var(--ease-standard);
  transform-origin: top right;
}

.ui-kebab-pop-enter-from,
.ui-kebab-pop-leave-to {
  opacity: 0;
  transform: translateY(-4px) scale(0.98);
}
</style>