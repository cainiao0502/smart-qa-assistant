<template>
  <Teleport to="body">
    <Transition name="ui-overlay">
      <div v-if="modelValue" class="ui-drawer__overlay" @click="onOverlayClick"></div>
    </Transition>
    <Transition :name="`ui-drawer-${side}`">
      <aside
        v-if="modelValue"
        ref="panelRef"
        class="ui-drawer"
        :class="`ui-drawer--${side}`"
        :style="{ '--drawer-width': width }"
        role="dialog"
        aria-modal="true"
        :aria-labelledby="titleId"
        tabindex="-1"
      >
        <header class="ui-drawer__header">
          <div class="ui-drawer__heading">
            <slot name="eyebrow" />
            <h2 :id="titleId" class="ui-drawer__title">{{ title }}</h2>
          </div>
          <div class="ui-drawer__header-actions">
            <slot name="header-actions" />
            <IconButton label="关闭" @click="close">
              <svg width="14" height="14" viewBox="0 0 14 14" fill="none" aria-hidden="true">
                <path d="M3 3l8 8M11 3l-8 8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
              </svg>
            </IconButton>
          </div>
        </header>
        <div class="ui-drawer__body">
          <slot />
        </div>
        <footer v-if="$slots.footer" class="ui-drawer__footer">
          <slot name="footer" />
        </footer>
      </aside>
    </Transition>
  </Teleport>
</template>

<script setup>
import { nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import IconButton from './IconButton.vue'
import { isTopOverlay, nextOverlayId, popOverlay, pushOverlay } from './overlayStack'

const props = defineProps({
  modelValue: Boolean,
  title: { type: String, default: '' },
  width: { type: String, default: '480px' },
  side: {
    type: String,
    default: 'right',
    validator: (value) => ['right', 'left'].includes(value)
  },
  closeOnOverlay: { type: Boolean, default: true }
})

const emit = defineEmits(['update:modelValue', 'close'])

const titleId = useId()
const layerId = nextOverlayId()
const panelRef = ref(null)
let previousFocus = null

function close() {
  emit('update:modelValue', false)
  emit('close')
}

function onOverlayClick() {
  if (props.closeOnOverlay) close()
}

const FOCUSABLE = [
  'a[href]',
  'button:not([disabled])',
  'input:not([disabled])',
  'textarea:not([disabled])',
  'select:not([disabled])',
  '[tabindex]:not([tabindex="-1"])'
].join(',')

function focusableElements() {
  const nodes = panelRef.value?.querySelectorAll(FOCUSABLE) || []
  return [...nodes].filter((element) => {
    if (element.getAttribute('aria-hidden') === 'true') return false
    const style = window.getComputedStyle(element)
    return style.display !== 'none' && style.visibility !== 'hidden'
  })
}

function onDocumentKeydown(event) {
  // 多个抽屉叠开时只让最上层响应。
  if (!props.modelValue || !isTopOverlay(layerId)) return

  if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    close()
    return
  }
  if (event.key !== 'Tab') return

  const focusable = focusableElements()
  if (!focusable.length) {
    event.preventDefault()
    panelRef.value?.focus()
    return
  }

  const first = focusable[0]
  const last = focusable[focusable.length - 1]
  const active = document.activeElement
  if (!panelRef.value?.contains(active)) {
    event.preventDefault()
    const target = event.shiftKey ? last : first
    target.focus()
    return
  }
  if (event.shiftKey && active === first) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && active === last) {
    event.preventDefault()
    first.focus()
  }
}

watch(
  () => props.modelValue,
  async (value) => {
    if (value) {
      previousFocus = document.activeElement
      pushOverlay(layerId)
      document.addEventListener('keydown', onDocumentKeydown)
      await nextTick()
      const target = focusableElements()[0] || panelRef.value
      target?.focus()
    } else {
      popOverlay(layerId)
      document.removeEventListener('keydown', onDocumentKeydown)
      previousFocus?.focus?.()
      previousFocus = null
    }
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  popOverlay(layerId)
  document.removeEventListener('keydown', onDocumentKeydown)
  previousFocus?.focus?.()
  previousFocus = null
})
</script>

<style scoped>
.ui-drawer__overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-drawer);
  background: var(--scrim);
}

.ui-drawer {
  position: fixed;
  top: 0;
  bottom: 0;
  z-index: calc(var(--z-drawer) + 1);
  display: flex;
  flex-direction: column;
  width: min(var(--drawer-width), calc(100vw - 24px));
  background: var(--glass-bg-strong);
  border: 1px solid var(--glass-border);
  box-shadow: var(--elevation-3);
  outline: none;
}

@supports (backdrop-filter: blur(1px)) {
  .ui-drawer {
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
    backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
  }
}

.ui-drawer--right {
  right: 0;
  top: var(--shell-gap);
  bottom: var(--shell-gap);
  border-radius: var(--radius-xl) 0 0 var(--radius-xl);
}

.ui-drawer--left {
  left: 0;
  top: var(--shell-gap);
  bottom: var(--shell-gap);
  border-radius: 0 var(--radius-xl) var(--radius-xl) 0;
}

.ui-drawer__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 18px 18px 14px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.ui-drawer__heading {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.ui-drawer__title {
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.ui-drawer__header-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex: none;
}

.ui-drawer__body {
  flex: 1;
  min-height: 0;
  padding: 18px;
  overflow-y: auto;
}

.ui-drawer__footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  padding: 12px 18px;
  border-top: 1px solid var(--stroke-subtle);
}

.ui-overlay-enter-active,
.ui-overlay-leave-active {
  transition: opacity var(--dur-pop) var(--ease-standard);
}

.ui-overlay-enter-from,
.ui-overlay-leave-to {
  opacity: 0;
}

.ui-drawer-right-enter-active,
.ui-drawer-right-leave-active,
.ui-drawer-left-enter-active,
.ui-drawer-left-leave-active {
  transition:
    transform var(--dur-drawer) var(--spring-soft),
    opacity var(--dur-pop) var(--ease-standard);
}

.ui-drawer-right-enter-from,
.ui-drawer-right-leave-to {
  transform: translateX(calc(100% + 24px));
  opacity: 0.6;
}

.ui-drawer-left-enter-from,
.ui-drawer-left-leave-to {
  transform: translateX(calc(-100% - 24px));
  opacity: 0.6;
}

@media (prefers-reduced-motion: reduce) {
  .ui-drawer-right-enter-active,
  .ui-drawer-right-leave-active,
  .ui-drawer-left-enter-active,
  .ui-drawer-left-leave-active {
    transition: none;
  }
}

@media (max-width: 720px) {
  .ui-drawer--right,
  .ui-drawer--left {
    top: 0;
    bottom: 0;
    border-radius: 0;
    width: 100vw;
  }
}
</style>