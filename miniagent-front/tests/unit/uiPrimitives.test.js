import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, describe, expect, it } from 'vitest'
import Button from '@/ui/Button.vue'
import Icon from '@/ui/Icon.vue'
import Composer from '@/components/chat/Composer.vue'
import { useTheme } from '@/composables/useTheme'
import { useMarkdownRenderer } from '@/composables/useMarkdownRenderer'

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

describe('Icon & Markdown table wrapper', () => {
  it('warning 与 info 图标包含完整感叹号与圆点路径', () => {
    const warning = mount(Icon, { props: { name: 'warning' } })
    expect(warning.findAll('path')).toHaveLength(3)

    const info = mount(Icon, { props: { name: 'info' } })
    expect(info.findAll('path')).toHaveLength(3)
  })

  it('Markdown 渲染表格外层包裹 md-table-wrap 以支持宽表横向滚动', async () => {
    const { initializeMarkdownRenderer, renderMarkdown } = useMarkdownRenderer()
    await initializeMarkdownRenderer()
    const html = renderMarkdown('| col1 | col2 |\n| --- | --- |\n| v1 | v2 |')
    expect(html).toContain('<div class="md-table-wrap"><table>')
    expect(html).toContain('</table></div>')
  })
})