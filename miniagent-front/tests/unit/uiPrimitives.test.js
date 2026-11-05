import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, describe, expect, it } from 'vitest'
import Button from '@/ui/Button.vue'
import Composer from '@/components/chat/Composer.vue'
import { useTheme } from '@/composables/useTheme'

describe('Button', () => {
  it('按 variant/size 输出类名，loading 时禁用并显示 spinner', async () => {
    const wrapper = mount(Button, {
      props: { variant: 'primary', size: 'sm' },
      slots: { default: '发送' }
    })

    expect(wrapper.classes()).toContain('ui-btn--primary')
    expect(wrapper.classes()).toContain('ui-btn--sm')
    expect(wrapper.text()).toContain('发送')

    await wrapper.setProps({ loading: true })
    expect(wrapper.attributes('disabled')).toBeDefined()
    expect(wrapper.find('.ui-spinner').exists()).toBe(true)
  })
})

describe('Composer', () => {
  it('Enter 发送、Shift+Enter 换行、输入法组合中不发送、空值与生成中不发送', async () => {
    const wrapper = mount(Composer, {
      props: { question: '你好', isLoading: false }
    })
    const textarea = wrapper.find('textarea')

    await textarea.trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('send')).toHaveLength(1)

    await textarea.trigger('keydown', { key: 'Enter', shiftKey: true })
    expect(wrapper.emitted('send')).toHaveLength(1)

    await textarea.trigger('keydown', { key: 'Enter', isComposing: true })
    expect(wrapper.emitted('send')).toHaveLength(1)

    await wrapper.setProps({ question: '   ' })
    await textarea.trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('send')).toHaveLength(1)

    await wrapper.setProps({ question: '继续', isLoading: true })
    await textarea.trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('send')).toHaveLength(1)
  })

  it('空输入时发送按钮禁用', () => {
    const wrapper = mount(Composer, {
      props: { question: '', isLoading: false }
    })
    expect(wrapper.find('.send-btn').attributes('disabled')).toBeDefined()
  })
})

describe('useTheme', () => {
  afterEach(() => {
    const { setTheme } = useTheme()
    setTheme('auto')
  })

  it('显式亮/暗写入 data-theme，auto 解析为具体主题', async () => {
    const { setTheme } = useTheme()

    setTheme('dark')
    await nextTick()
    expect(document.documentElement.dataset.theme).toBe('dark')

    setTheme('light')
    await nextTick()
    expect(document.documentElement.dataset.theme).toBe('light')

    // jsdom 的 matchMedia 固定返回 false → auto 应解析为 light
    setTheme('auto')
    await nextTick()
    expect(document.documentElement.dataset.theme).toBe('light')
  })
})