import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ChatEmptyState from '@/components/chat/ChatEmptyState.vue'
import ChatLoadingMessage from '@/components/chat/ChatLoadingMessage.vue'
import Composer from '@/components/chat/Composer.vue'

describe('ChatEmptyState', () => {
  it('渲染示例问题并在点击时 emit select', async () => {
    const wrapper = mount(ChatEmptyState, {
      props: { prompts: [{ title: 't', text: '帮我总结文档' }] }
    })

    expect(wrapper.text()).toContain('今天我能帮你完成什么？')
    await wrapper.find('.prompt-chip').trigger('click')
    expect(wrapper.emitted('select')?.[0]).toEqual(['帮我总结文档'])
  })
})

describe('ChatLoadingMessage', () => {
  it('渲染三点加载气泡', () => {
    const wrapper = mount(ChatLoadingMessage)
    expect(wrapper.find('.loading-bubble').exists()).toBe(true)
    expect(wrapper.findAll('.loading-bubble span')).toHaveLength(3)
  })
})

describe('Composer steering', () => {
  it('输入触发 update:steering，空值时按钮禁用，回填后可发送', async () => {
    const wrapper = mount(Composer, {
      props: { question: '', steeringVisible: true, steering: '', steeringSending: false }
    })

    expect(wrapper.find('.steering-submit').attributes('disabled')).toBeDefined()
    await wrapper.find('.steering-input').setValue('只查 2026 年')
    expect(wrapper.emitted('update:steering')?.[0]).toEqual(['只查 2026 年'])

    await wrapper.setProps({ steering: '只查 2026 年' })
    expect(wrapper.find('.steering-submit').attributes('disabled')).toBeUndefined()
    await wrapper.find('.steering-submit').trigger('click')
    expect(wrapper.emitted('send-steering')).toHaveLength(1)
  })

  it('Enter 发送，输入法组合中不发送', async () => {
    const wrapper = mount(Composer, {
      props: { question: '', steeringVisible: true, steering: '约束' }
    })

    await wrapper.find('.steering-input').trigger('keydown', { key: 'Enter', isComposing: true })
    expect(wrapper.emitted('send-steering')).toBeUndefined()

    await wrapper.find('.steering-input').trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('send-steering')).toHaveLength(1)
  })

  it('发送中禁用插话输入与按钮', () => {
    const wrapper = mount(Composer, {
      props: { question: '', steeringVisible: true, steering: '约束', steeringSending: true }
    })
    expect(wrapper.find('.steering-input').attributes('disabled')).toBeDefined()
    expect(wrapper.find('.steering-submit').attributes('disabled')).toBeDefined()
  })

  it('会话历史加载中禁用发送按钮', () => {
    const wrapper = mount(Composer, {
      props: { question: '继续', isLoading: false, isSessionLoading: true }
    })
    expect(wrapper.find('.send-btn').attributes('disabled')).toBeDefined()
  })
})