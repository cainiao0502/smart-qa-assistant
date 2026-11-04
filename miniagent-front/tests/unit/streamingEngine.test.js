import { createApp } from 'vue'
import { describe, expect, it } from 'vitest'
import { useStreamingEngine } from '@/composables/useStreamingEngine'

function withSetup(composable) {
  let result
  const app = createApp({
    setup() {
      result = composable()
      return () => null
    }
  })
  const container = document.createElement('div')
  app.mount(container)
  return { result, unmount: () => app.unmount() }
}

describe('useStreamingEngine', () => {
  it('appendChunk 只入缓冲，flush 后一次性落到 displayedContent', () => {
    const { result, unmount } = withSetup(() => useStreamingEngine())

    result.appendChunk('hello')
    result.appendChunk(' world')
    expect(result.bufferedCount.value).toBe(11)
    expect(result.displayedContent.value).toBe('')

    result.flush()
    expect(result.displayedContent.value).toBe('hello world')
    expect(result.bufferedCount.value).toBe(0)
    expect(result.isStreaming.value).toBe(false)
    unmount()
  })

  it('reset 清空缓冲与已展示内容', () => {
    const { result, unmount } = withSetup(() => useStreamingEngine())
    result.appendChunk('abc')
    result.flush()
    result.appendChunk('def')

    result.reset()
    expect(result.displayedContent.value).toBe('')
    expect(result.bufferedCount.value).toBe(0)
    unmount()
  })

  it('start 标记 streaming，空 chunk 不影响缓冲', () => {
    const { result, unmount } = withSetup(() => useStreamingEngine())
    result.start()
    expect(result.isStreaming.value).toBe(true)
    result.appendChunk('')
    expect(result.bufferedCount.value).toBe(0)
    result.reset()
    unmount()
  })
})