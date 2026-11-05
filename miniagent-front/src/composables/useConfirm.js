import { reactive } from 'vue'

const state = reactive({
  visible: false,
  title: '确认操作',
  message: '',
  confirmText: '确认',
  cancelText: '取消',
  tone: 'default'
})

let resolver = null

/**
 * 单例确认框服务：返回 Promise<boolean>。
 * 并发调用时，前一个请求会立即以 false 结束，避免两个弹窗叠在一起。
 */
export function confirm(options = {}) {
  if (resolver) {
    resolver(false)
    resolver = null
  }

  Object.assign(state, {
    visible: true,
    title: '确认操作',
    message: '',
    confirmText: '确认',
    cancelText: '取消',
    tone: 'default',
    ...options
  })

  return new Promise((resolve) => {
    resolver = resolve
  })
}

export function resolveConfirm(value) {
  const current = resolver
  resolver = null
  state.visible = false
  current?.(Boolean(value))
}

export function useConfirmState() {
  return state
}