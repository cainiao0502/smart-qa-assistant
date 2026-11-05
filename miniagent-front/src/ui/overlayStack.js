/**
 * 浮层层级栈：只让最上层响应 Esc / Tab。
 * 不依赖 Vue 实例，Drawer、CommandPalette 等弹层可共用。
 */
let seed = 0
const stack = []

export function nextOverlayId() {
  seed += 1
  return `ui-layer-${seed}`
}

export function pushOverlay(id) {
  const index = stack.indexOf(id)
  if (index >= 0) {
    stack.splice(index, 1)
  }
  stack.push(id)
}

export function popOverlay(id) {
  const index = stack.indexOf(id)
  if (index >= 0) {
    stack.splice(index, 1)
  }
}

export function isTopOverlay(id) {
  return stack.length > 0 && stack[stack.length - 1] === id
}