import { onBeforeUnmount, ref } from 'vue'

const REDUCED_MOTION = typeof window !== 'undefined'
  ? window.matchMedia('(prefers-reduced-motion: reduce)')
  : null

/**
 * 消息区粘底滚动：rAF 合并 + 仅在用户停留在底部时跟随。
 * 不做节流计时器，也不对 scrollTop 做逐帧插值——流式更新时一帧最多写一次。
 */
export function useScrollAnchor({ threshold = 80 } = {}) {
  const showScrollToBottom = ref(false)
  const isPinned = ref(true)

  let container = null
  let frame = 0
  let suppressMeasurement = false
  let settleTimer = 0

  function measure() {
    if (!container || suppressMeasurement) return
    const distance = container.scrollHeight - container.scrollTop - container.clientHeight
    isPinned.value = distance <= threshold
    showScrollToBottom.value = !isPinned.value
  }

  function finishProgrammaticScroll() {
    if (!suppressMeasurement) return
    suppressMeasurement = false
    if (settleTimer) {
      window.clearTimeout(settleTimer)
      settleTimer = 0
    }
    measure()
  }

  function bindContainer(el) {
    if (container) {
      container.removeEventListener('scroll', measure)
      container.removeEventListener('wheel', finishProgrammaticScroll)
      container.removeEventListener('touchstart', finishProgrammaticScroll)
      container.removeEventListener('scrollend', finishProgrammaticScroll)
    }
    container = el
    if (container) {
      container.addEventListener('scroll', measure, { passive: true })
      // 程序化平滑滚动期间暂停测量，用户主动滚轮/触摸或滚动结束立即恢复，
      // 避免平滑动画的中间帧把 isPinned 短暂置 false、让“回到底部”闪现。
      container.addEventListener('wheel', finishProgrammaticScroll, { passive: true })
      container.addEventListener('touchstart', finishProgrammaticScroll, { passive: true })
      container.addEventListener('scrollend', finishProgrammaticScroll)
      measure()
    }
  }

  function unbind() {
    if (container) {
      container.removeEventListener('scroll', measure)
      container.removeEventListener('wheel', finishProgrammaticScroll)
      container.removeEventListener('touchstart', finishProgrammaticScroll)
      container.removeEventListener('scrollend', finishProgrammaticScroll)
      container = null
    }
    suppressMeasurement = false
    if (settleTimer) {
      window.clearTimeout(settleTimer)
      settleTimer = 0
    }
    if (frame) {
      cancelAnimationFrame(frame)
      frame = 0
    }
  }

  function onContentUpdated() {
    if (!container || !isPinned.value || frame) {
      return
    }
    frame = requestAnimationFrame(() => {
      frame = 0
      if (container && isPinned.value) {
        container.scrollTop = container.scrollHeight
      }
    })
  }

  function scrollToBottom(smooth = true) {
    if (!container) return
    const target = container.scrollHeight
    isPinned.value = true
    showScrollToBottom.value = false
    const behavior = smooth && !REDUCED_MOTION?.matches ? 'smooth' : 'auto'
    if (behavior === 'smooth') {
      suppressMeasurement = true
      if (settleTimer) window.clearTimeout(settleTimer)
      settleTimer = window.setTimeout(finishProgrammaticScroll, 800)
    } else {
      suppressMeasurement = false
      if (settleTimer) {
        window.clearTimeout(settleTimer)
        settleTimer = 0
      }
    }
    container.scrollTo({ top: target, behavior })
  }

  onBeforeUnmount(unbind)

  return {
    showScrollToBottom,
    isPinned,
    bindContainer,
    unbind,
    onContentUpdated,
    scrollToBottom
  }
}