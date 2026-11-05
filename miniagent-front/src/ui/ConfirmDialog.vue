<template>
  <Teleport to="body">
    <Transition name="ui-confirm">
      <div v-if="state.visible" class="ui-confirm" role="presentation" @keydown="onKeydown">
        <div class="ui-confirm__overlay" @click="cancel"></div>
        <div
          ref="dialogRef"
          class="ui-confirm__dialog"
          role="alertdialog"
          aria-modal="true"
          :aria-labelledby="titleId"
          :aria-describedby="messageId"
        >
          <h2 :id="titleId" class="ui-confirm__title">{{ state.title }}</h2>
          <p v-if="state.message" :id="messageId" class="ui-confirm__message">{{ state.message }}</p>
          <div class="ui-confirm__actions">
            <Button variant="ghost" size="sm" @click="cancel">{{ state.cancelText }}</Button>
            <Button
              :variant="state.tone === 'danger' ? 'danger' : 'primary'"
              size="sm"
              @click="accept"
            >
              {{ state.confirmText }}
            </Button>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup>
import { nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import { resolveConfirm, useConfirmState } from '@/composables/useConfirm'
import Button from './Button.vue'

const state = useConfirmState()
const dialogRef = ref(null)
const titleId = useId()
const messageId = useId()
let previousFocus = null

function cancel() {
  resolveConfirm(false)
}

function accept() {
  resolveConfirm(true)
}

function onKeydown(event) {
  if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    cancel()
    return
  }

  if (event.key !== 'Tab') return
  const focusables = dialogRef.value?.querySelectorAll('button:not([disabled])')
  if (!focusables?.length) return
  const first = focusables[0]
  const last = focusables[focusables.length - 1]

  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first.focus()
  }
}

watch(
  () => state.visible,
  async (visible) => {
    if (visible) {
      previousFocus = document.activeElement
      await nextTick()
      dialogRef.value?.querySelector('button')?.focus()
    } else {
      previousFocus?.focus?.()
      previousFocus = null
    }
  }
)

onBeforeUnmount(() => {
  previousFocus?.focus?.()
})
</script>

<style scoped>
.ui-confirm {
  position: fixed;
  inset: 0;
  z-index: var(--z-modal);
  display: grid;
  place-items: center;
  padding: 20px;
}

.ui-confirm__overlay {
  position: absolute;
  inset: 0;
  background: var(--scrim-strong);
}

.ui-confirm__dialog {
  position: relative;
  width: min(400px, 100%);
  padding: 20px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-3);
  box-shadow: var(--elevation-3);
}

.ui-confirm__title {
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.ui-confirm__message {
  margin-top: 8px;
  font-size: var(--text-base);
  line-height: 1.65;
  color: var(--content-secondary);
}

.ui-confirm__actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 20px;
}

.ui-confirm-enter-active,
.ui-confirm-leave-active {
  transition: opacity var(--dur-pop) var(--ease-standard);
}

.ui-confirm-enter-active .ui-confirm__dialog,
.ui-confirm-leave-active .ui-confirm__dialog {
  transition: transform var(--dur-pop) var(--ease-standard);
}

.ui-confirm-enter-from,
.ui-confirm-leave-to {
  opacity: 0;
}

.ui-confirm-enter-from .ui-confirm__dialog,
.ui-confirm-leave-to .ui-confirm__dialog {
  transform: scale(0.96);
}

@media (prefers-reduced-motion: reduce) {
  .ui-confirm-enter-active .ui-confirm__dialog,
  .ui-confirm-leave-active .ui-confirm__dialog {
    transition: none;
  }
}
</style>