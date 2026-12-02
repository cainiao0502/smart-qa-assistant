import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import MarkdownContent from '@/components/chat/MarkdownContent.vue'
import ReferencePanel from '@/components/ReferencePanel.vue'
import { linkifyCitationsHtml, parseCitationHref } from '@/utils/citations'
import { sanitizeHtml } from '@/utils/sanitizeHtml'

describe('citations utility', () => {
  const references = [
    { docId: 11, documentName: '部署手册.pdf', fileType: 'pdf', chunkIndex: 3, page: 5, chunkText: '内容 A' },
    { docId: 12, documentName: 'Q&A.md', fileType: 'md', chunkIndex: 1, chunkText: '内容 B' }
  ]

  it('将正文引用转为带页码的安全锚点并经 DOMPurify 保留', () => {
    const input = sanitizeHtml('<p>请检查环境变量 [来源: 部署手册.pdf, 片段#3] 与 (来源：Q&amp;A.md，片段#1)。</p>')
    const linked = linkifyCitationsHtml(input, references)
    const afterSanitize = sanitizeHtml(linked)

    expect(afterSanitize).toContain('href="#ragent-cite-0"')
    expect(afterSanitize).toContain('class="md-cite-link"')
    expect(afterSanitize).toContain('P5')
    expect(afterSanitize).toContain('href="#ragent-cite-1"')
  })

  it('不会误改代码块、行内代码与既有链接内部的文本', () => {
    const input = '<p>示例 <code>[来源: 部署手册.pdf, 片段#3]</code> 和普通文本 部署手册.pdf。</p><pre><code>[来源: 部署手册.pdf, 片段#3]</code></pre>'
    const linked = linkifyCitationsHtml(input, references)
    expect(linked).not.toContain('ragent-cite-')
  })

  it('documentName 含引号或特殊字符时不会破坏属性边界', () => {
    const trickyRefs = [
      { docId: 99, documentName: 'bad" onclick="alert(1).pdf', fileType: 'pdf', chunkIndex: 0, page: 2 }
    ]
    const linked = sanitizeHtml(linkifyCitationsHtml('<p>[来源: bad&quot; onclick=&quot;alert(1).pdf, 片段#0]</p>', trickyRefs))
    const container = document.createElement('div')
    container.innerHTML = linked
    const anchor = container.querySelector('a.md-cite-link')
    expect(anchor).not.toBeNull()
    expect(anchor?.getAttribute('href')).toBe('#ragent-cite-0')
    expect(anchor?.getAttribute('onclick')).toBeNull()
    expect(anchor?.getAttribute('title')).toContain('第 2 页')
  })

  it('parseCitationHref 校验合法索引', () => {
    expect(parseCitationHref('#ragent-cite-0')).toBe(0)
    expect(parseCitationHref('#ragent-cite-12')).toBe(12)
    expect(parseCitationHref('#ragent-cite--1')).toBe(-1)
    expect(parseCitationHref('javascript:alert(1)')).toBe(-1)
  })
})

describe('MarkdownContent & ReferencePanel source jump', () => {
  it('点击 MarkdownContent 中的引用角标时 emit open-reference', async () => {
    const ref = { docId: 11, documentName: '部署手册.pdf', fileType: 'pdf', chunkIndex: 3, page: 5 }
    const wrapper = mount(MarkdownContent, {
      props: {
        content: '部署说明（来源：部署手册.pdf，片段#3）。',
        references: [ref],
        renderMarkdown: (text) => `<p>${text}</p>`,
        renderStreamMarkdown: (text) => `<p>${text}</p>`
      }
    })

    const link = wrapper.find('a.md-cite-link')
    expect(link.exists()).toBe(true)
    await link.trigger('click')
    expect(wrapper.emitted('open-reference')?.[0]).toEqual([ref])
  })

  it('点击 ReferencePanel 的跳转按钮时 emit open-source', async () => {
    const ref = { docId: 11, documentName: '部署手册.pdf', fileType: 'pdf', chunkIndex: 3, page: 5, chunkText: '片段原文' }
    const wrapper = mount(ReferencePanel, {
      props: {
        message: { role: 'assistant', references: [ref] }
      }
    })

    const jumpBtn = wrapper.find('.item-jump-btn')
    expect(jumpBtn.exists()).toBe(true)
    expect(jumpBtn.text()).toContain('第 5 页')
    await jumpBtn.trigger('click')
    expect(wrapper.emitted('open-source')?.[0]).toEqual([ref])
  })
})
