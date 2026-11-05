import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, describe, expect, it } from 'vitest'
import ConfirmDialog from '@/ui/ConfirmDialog.vue'
import KebabMenu from '@/ui/KebabMenu.vue'
import DataTable from '@/ui/DataTable.vue'
import ProgressBar from '@/ui/ProgressBar.vue'
import { confirm, resolveConfirm, useConfirmState } from '@/composables/useConfirm'

afterEach(() => {
  resolveConfirm(false)
  document.body.innerHTML = ''
})

describe('ConfirmDialog', () => {
  it('确认返回 true，取消/关闭返回 false', async () => {
    const wrapper = mount(ConfirmDialog, { attachTo: document.body })
    const result = confirm({
      title: '删除知识库',
      message: '此操作不可撤销',
      confirmText: '删除',
      tone: 'danger'
    })

    await nextTick()
    expect(useConfirmState().visible).toBe(true)
    const buttons = document.querySelectorAll('.ui-confirm__actions button')
    expect(buttons).toHaveLength(2)
    buttons[1].click()
    await expect(result).resolves.toBe(true)
    await nextTick()
    expect(useConfirmState().visible).toBe(false)
    wrapper.unmount()
  })

  it('并发调用先结束旧请求，Esc 返回 false', async () => {
    const wrapper = mount(ConfirmDialog, { attachTo: document.body })

    const first = confirm({ title: 'A' })
    const second = confirm({ title: 'B' })
    await expect(first).resolves.toBe(false)
    await nextTick()

    document
      .querySelector('.ui-confirm__dialog')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))

    await expect(second).resolves.toBe(false)
    wrapper.unmount()
  })
})

describe('KebabMenu', () => {
  it('打开后渲染菜单项并回传 key', async () => {
    const wrapper = mount(KebabMenu, {
      attachTo: document.body,
      props: {
        items: [
          { key: 'view', label: '查看' },
          { key: 'delete', label: '删除', danger: true }
        ]
      }
    })

    await wrapper.find('button').trigger('click')
    await nextTick()
    const items = document.querySelectorAll('.ui-kebab__item')
    expect(items).toHaveLength(2)

    items[0].click()
    await nextTick()
    expect(wrapper.emitted('select')?.[0]).toEqual(['view'])
    wrapper.unmount()
  })
})

describe('DataTable', () => {
  it('渲染行、回传 row-click，并在空数据时展示空态', async () => {
    const row = { id: 1, name: '部署手册.pdf', chunks: 12 }
    const wrapper = mount(DataTable, {
      props: {
        columns: [
          { key: 'name', label: '文档' },
          { key: 'chunks', label: '切片', mono: true }
        ],
        rows: [row],
        rowKey: 'id',
        clickable: true
      }
    })

    const rows = wrapper.findAll('tbody tr')
    expect(rows).toHaveLength(1)
    expect(rows[0].text()).toContain('部署手册.pdf')
    expect(rows[0].text()).toContain('12')

    await rows[0].trigger('click')
    expect(wrapper.emitted('row-click')?.[0]?.[0]).toEqual(row)

    await wrapper.setProps({ rows: [] })
    expect(wrapper.text()).toContain('暂无数据')
  })

  it('loading 时渲染骨架行而不是空态', () => {
    const wrapper = mount(DataTable, {
      props: {
        columns: [{ key: 'name', label: '文档' }],
        rows: [],
        loading: true,
        skeletonRows: 3
      }
    })
    expect(wrapper.findAll('tbody tr')).toHaveLength(3)
    expect(wrapper.text()).not.toContain('暂无数据')
  })
})

describe('ProgressBar', () => {
  it('暴露 progressbar 语义与百分比', () => {
    const wrapper = mount(ProgressBar, {
      props: { value: 42, showValue: true, label: '上传中' }
    })
    const bar = wrapper.find('[role="progressbar"]')
    expect(bar.attributes('aria-valuenow')).toBe('42')
    expect(wrapper.text()).toContain('42%')
    expect(wrapper.find('.ui-progress__fill').attributes('style')).toContain('width: 42%')
  })
})