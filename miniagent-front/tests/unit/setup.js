import { vi } from 'vitest'

// jsdom 缺失的浏览器 API：组件测试只关心逻辑，不关心真实渲染尺寸
globalThis.ResizeObserver = class {
  observe() {
  }

  unobserve() {
  }

  disconnect() {
  }
}

if (!window.requestAnimationFrame) {
  window.requestAnimationFrame = (callback) => window.setTimeout(() => callback(performance.now()), 16)
  window.cancelAnimationFrame = (id) => window.clearTimeout(id)
}

if (!window.matchMedia) {
  window.matchMedia = () => ({
    matches: false,
    addEventListener: () => {
    },
    removeEventListener: () => {
    }
  })
}

if (!navigator.clipboard) {
  Object.defineProperty(navigator, 'clipboard', {
    value: { writeText: vi.fn().mockResolvedValue(undefined) },
    configurable: true
  })
}