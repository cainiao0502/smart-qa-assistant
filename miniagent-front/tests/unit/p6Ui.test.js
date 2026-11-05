import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, describe, expect, it, vi } from 'vitest'
import CommandPalette from '@/ui/CommandPalette.vue'
import Drawer from '@/ui/Drawer.vue'
import Segmented from '@/ui/Segmented.vue'
import SelectMenu from '@/ui/SelectMenu.vue'

function keydown(target, key, options = {}) {
  const event = new KeyboardEvent('keydown', {
    key,
    bubbles: true,
    cancelable: true,
    ...options
  })
  target.dispatchEvent(event)
  return event
}

afterEach(() => {
  document.body.innerHTML = ''
})

describe('Drawer', () => {
  it('打开后聚焦第一个控件，Tab 在面板内循环，Esc 关闭并归还焦点', async () => {
    const trigger = document.createElement('button')
    trigger.textContent = '打开'
    document.body.appendChild(trigger)
    trigger.focus()

    const wrapper = mount(Drawer, {
      props: { modelValue: true, title: '测试抽屉' },
      slots: { default: '<button id="inside">内部按钮</button>' },
      attachTo: document.body
    })
    await nextTick()
    await nextTick()

    const closeButton = document.querySelector('.ui-drawer [aria-label="关闭"]')
    expect(document.activeElement).toBe(closeButton)

    const inside = document.getElementById('inside')
    inside.focus()
    keydown(inside, 'Tab')
    expect(document.activeElement).toBe(closeButton)

    keydown(document.activeElement, 'Escape')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])

    await wrapper.setProps({ modelValue: false })
    await nextTick()
    expect(document.activeElement).toBe(trigger)

    wrapper.unmount()
  })

  it('多抽屉叠开时只有最上层响应 Esc', async () => {
    const first = mount(Drawer, {
      props: { modelValue: true, title: '第一层' },
      attachTo: document.body
    })
    await nextTick()
    const second = mount(Drawer, {
      props: { modelValue: true, title: '第二层' },
      attachTo: document.body
    })
    await nextTick()

    keydown(document.activeElement, 'Escape')

    expect(second.emitted('update:modelValue')?.at(-1)).toEqual([false])
    expect(first.emitted('update:modelValue')).toBeUndefined()

    first.unmount()
    second.unmount()
  })
})

describe('CommandPalette', () => {
  it('过滤后重置激活项、Enter 执行当前项，Esc 不外泄', async () => {
    const commands = [
      { id: 'a', label: 'Alpha', run: vi.fn() },
      { id: 'b', label: 'Beta', run: vi.fn() }
    ]
    const wrapper = mount(CommandPalette, {
      props: { modelValue: true, commands },
      attachTo: document.body
    })
    await nextTick()

    const input = document.querySelector('.ui-palette__input')
    expect(document.activeElement).toBe(input)
    expect(input.getAttribute('aria-activedescendant')).toContain('option-0')

    input.value = 'beta'
    input.dispatchEvent(new Event('input'))
    await nextTick()
    expect(input.getAttribute('aria-activedescendant')).toContain('option-0')

    keydown(input, 'Enter')
    expect(commands[1].run).toHaveBeenCalledTimes(1)
    expect(commands[0].run).not.toHaveBeenCalled()
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])

    await wrapper.setProps({ modelValue: true })
    await nextTick()
    const reopenedInput = document.querySelector('.ui-palette__input')
    const bubbleSpy = vi.fn()
    document.addEventListener('keydown', bubbleSpy)
    keydown(reopenedInput, 'Escape')
    expect(bubbleSpy).not.toHaveBeenCalled()
    document.removeEventListener('keydown', bubbleSpy)

    wrapper.unmount()
  })

  it('Tab 把焦点固定在搜索框', async () => {
    const wrapper = mount(CommandPalette, {
      props: { modelValue: true, commands: [{ id: 'a', label: 'Alpha' }] },
      attachTo: document.body
    })
    await nextTick()

    const input = document.querySelector('.ui-palette__input')
    const event = keydown(input, 'Tab')
    expect(event.defaultPrevented).toBe(true)
    expect(document.activeElement).toBe(input)

    wrapper.unmount()
  })
})

describe('SelectMenu', () => {
  it('箭头跳过禁用项，Tab 关闭并把焦点还给触发器', async () => {
    const wrapper = mount(SelectMenu, {
      props: {
        modelValue: '',
        label: '测试选择',
        options: [
          { value: 'a', label: 'A', disabled: true },
          { value: 'b', label: 'B' },
          { value: 'c', label: 'C' }
        ]
      },
      attachTo: document.body
    })
    const trigger = wrapper.find('.ui-select__trigger')
    await trigger.trigger('click')
    await nextTick()
    await nextTick()

    expect(trigger.attributes('aria-expanded')).toBe('true')
    const panel = document.querySelector('.ui-select__panel')
    expect(panel.getAttribute('id')).toBe(trigger.attributes('aria-controls'))
    expect(panel.querySelector('.ui-select__option.is-active').textContent).toContain('B')

    keydown(panel.querySelector('.ui-select__option.is-active'), 'ArrowDown')
    await nextTick()
    expect(panel.querySelector('.ui-select__option.is-active').textContent).toContain('C')

    keydown(panel.querySelector('.ui-select__option.is-active'), 'Tab')
    await nextTick()
    expect(trigger.attributes('aria-expanded')).toBe('false')
    expect(document.activeElement).toBe(trigger.element)

    wrapper.unmount()
  })
})

describe('Segmented', () => {
  it('roving tabindex 与方向键切换', async () => {
    const wrapper = mount(Segmented, {
      props: {
        modelValue: 'a',
        options: [
          { value: 'a', label: 'A' },
          { value: 'b', label: 'B' }
        ]
      },
      attachTo: document.body
    })

    const tabs = wrapper.findAll('[role="tab"]')
    expect(tabs[0].attributes('tabindex')).toBe('0')
    expect(tabs[1].attributes('tabindex')).toBe('-1')

    await tabs[0].trigger('keydown', { key: 'ArrowRight' })
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual(['b'])
    await nextTick()
    expect(document.activeElement).toBe(tabs[1].element)

    wrapper.unmount()
  })
})