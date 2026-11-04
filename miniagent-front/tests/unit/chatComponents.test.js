import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ChatEmptyState from '@/components/chat/ChatEmptyState.vue'
import ChatLoadingMessage from '@/components/chat/ChatLoadingMessage.vue'
import SteeringBar from '@/components/chat/SteeringBar.vue'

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

describe('SteeringBar', () => {
  it('输入触发 update:modelValue，按钮在空值/发送中禁用', async () => {
    const wrapper = mount(SteeringBar, {
      props: { visible: true, modelValue: '', sending: false }
    })

    expect(wrapper.find('.steering-bar-btn').attributes('disabled')).toBeDefined()
    await wrapper.find('.steering-bar-input').setValue('只查 2026 年')
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual(['只查 2026 年'])
    // 受控组件：父层回填 modelValue 后按钮才可用
    await wrapper.setProps({ modelValue: '只查 2026 年' })
    expect(wrapper.find('.steering-bar-btn').attributes('disabled')).toBeUndefined()

    await wrapper.find('.steering-bar-btn').trigger('click')
    expect(wrapper.emitted('send')).toHaveLength(1)
  })

  it('发送中禁用输入与按钮', () => {
    const wrapper = mount(SteeringBar, {
      props: { visible: true, modelValue: '约束', sending: true }
    })
    expect(wrapper.find('.steering-bar-input').attributes('disabled')).toBeDefined()
    expect(wrapper.find('.steering-bar-btn').attributes('disabled')).toBeDefined()
  })
})