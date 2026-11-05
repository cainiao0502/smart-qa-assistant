import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { useUsageRange } from '@/composables/useUsageRange'

function mountRange(loader) {
  let api
  const wrapper = mount(defineComponent({
    setup() {
      api = useUsageRange(loader, { errorMessage: '测试错误' })
      return () => h('div')
    }
  }))
  return { wrapper, api }
}

describe('useUsageRange', () => {
  it('装载即请求，参数为本地时间，重复范围不重复请求', async () => {
    const calls = []
    const { wrapper, api } = mountRange(async (params) => {
      calls.push(params)
      return { runs: calls.length, ...params }
    })

    await flushPromises()
    expect(calls).toHaveLength(1)
    expect(api.rangeDays.value).toBe(7)
    expect(api.data.value.runs).toBe(1)
    expect(calls[0].from).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/)
    expect(calls[0].to).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/)

    api.setRange(7)
    await flushPromises()
    expect(calls).toHaveLength(1)

    api.setRange(30)
    await flushPromises()
    expect(calls).toHaveLength(2)
    expect(api.rangeDays.value).toBe(30)
    expect(api.data.value.runs).toBe(2)

    wrapper.unmount()
  })

  it('快速切换范围时丢弃过期响应', async () => {
    let api
    let resolveFirst
    let resolveSecond
    let callCount = 0

    const wrapper = mount(defineComponent({
      setup() {
        api = useUsageRange(async () => {
          callCount += 1
          return new Promise((resolve) => {
            if (callCount === 1) resolveFirst = resolve
            else resolveSecond = resolve
          })
        })
        return () => h('div')
      }
    }))

    await flushPromises()
    expect(callCount).toBe(1)

    api.setRange(30)
    expect(callCount).toBe(2)

    resolveSecond({ runs: 2 })
    await flushPromises()
    expect(api.data.value.runs).toBe(2)

    resolveFirst({ runs: 1 })
    await flushPromises()
    expect(api.data.value.runs).toBe(2)

    wrapper.unmount()
  })

  it('请求失败保留旧数据并记录错误', async () => {
    let callCount = 0
    const { wrapper, api } = mountRange(async () => {
      callCount += 1
      if (callCount === 1) return { runs: 1 }
      throw new Error('boom')
    })

    await flushPromises()
    expect(api.data.value.runs).toBe(1)

    api.setRange(30)
    await flushPromises()
    expect(api.error.value).toBe('boom')
    expect(api.data.value.runs).toBe(1)
    expect(api.loading.value).toBe(false)

    wrapper.unmount()
  })
})