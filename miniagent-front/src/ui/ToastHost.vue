<template>
  <Teleport to="body">
    <div class="ui-toast-host" aria-live="polite" aria-atomic="false" aria-relevant="additions">
      <TransitionGroup name="ui-toast">
        <div
          v-for="item in toasts"
          :key="item.id"
          class="ui-toast"
          :class="`ui-toast--${item.type}`"
        >
          <span class="ui-toast__dot" aria-hidden="true"></span>
          <span class="ui-toast__message">{{ item.message }}</span>
          <button type="button" class="ui-toast__close" aria-label="关闭提示" @click="dismiss(item.id)">
            ×
          </button>
        </div>
      </TransitionGroup>
    </div>
  </Teleport>
</template>

<script setup>
import { useToast } from '@/composables/useToast'

const { toasts, dismiss } = useToast()
</script>

<style scoped>
.ui-toast-host {
  position: fixed;
  right: 20px;
  top: 64px;
  z-index: var(--z-toast);
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-width: min(360px, calc(100vw - 32px));
  pointer-events: none;
}

.ui-toast {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 10px 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--glass-bg-strong);
  box-shadow: var(--elevation-3);
  pointer-events: auto;
}

@supports (backdrop-filter: blur(1px)) {
  .ui-toast {
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
    backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
  }
}

.ui-toast__dot {
  width: 7px;
  height: 7px;
  flex: none;
  border-radius: 50%;
  background: var(--status-info);
}

.ui-toast--success .ui-toast__dot {
  background: var(--status-success);
}

.ui-toast--danger .ui-toast__dot {
  background: var(--status-danger);
}

.ui-toast--warning .ui-toast__dot {
  background: var(--status-warning);
}

.ui-toast__message {
  flex: 1;
  font-size: var(--text-base);
  line-height: 1.5;
  color: var(--content-primary);
}

.ui-toast__close {
  flex: none;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 0;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-body);
  line-height: 1;
  cursor: pointer;
}

.ui-toast__close:hover {
  background: var(--surface-sunken);
  color: var(--content-primary);
}

.ui-toast-enter-active,
.ui-toast-leave-active {
  transition:
    opacity var(--dur-pop) var(--ease-standard),
    transform var(--dur-pop) var(--ease-standard);
}

.ui-toast-enter-from,
.ui-toast-leave-to {
  opacity: 0;
  transform: translateY(-6px) scale(0.98);
}
</style>