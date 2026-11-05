import { ref } from 'vue'

let seed = 0
const toasts = ref([])
const timers = new Map()

function dismiss(id) {
  const timer = timers.get(id)
  if (timer) {
    window.clearTimeout(timer)
    timers.delete(id)
  }
  toasts.value = toasts.value.filter((item) => item.id !== id)
}

function push(message, options = {}) {
  const { type = 'info', duration = 3200 } = options
  const id = ++seed
  toasts.value = [...toasts.value, { id, message, type }]
  if (duration > 0) {
    timers.set(id, window.setTimeout(() => dismiss(id), duration))
  }
  return id
}

export function useToast() {
  return {
    toasts,
    dismiss,
    toast: push,
    success: (message, options) => push(message, { ...options, type: 'success' }),
    error: (message, options) => push(message, { ...options, type: 'danger' }),
    info: (message, options) => push(message, { ...options, type: 'info' }),
    warning: (message, options) => push(message, { ...options, type: 'warning' })
  }
}