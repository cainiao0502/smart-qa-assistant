import { describe, expect, it } from 'vitest'
import { sanitizeHtml } from '@/utils/sanitizeHtml'

describe('sanitizeHtml', () => {
  it('保留正常 Markdown 产物', () => {
    const html = '<p>hello <strong>world</strong></p><pre><code class="language-js">x</code></pre>'
    expect(sanitizeHtml(html)).toContain('<strong>world</strong>')
    expect(sanitizeHtml(html)).toContain('language-js')
  })

  it('剥除 script / onerror / javascript: 协议', () => {
    const html = [
      '<script>alert(1)</script>',
      '<img src="x" onerror="alert(1)">',
      '<a href="javascript:alert(1)">click</a>'
    ].join('')
    const sanitized = sanitizeHtml(html)
    expect(sanitized).not.toContain('<script')
    expect(sanitized).not.toContain('onerror')
    expect(sanitized).not.toContain('javascript:')
  })

  it('剥除表单/样式/嵌入类标签，避免钓鱼表单与整页样式覆盖', () => {
    const html = [
      '<style>body{display:none}</style>',
      '<form action="https://evil.example"><input name="password"><button>提交</button></form>',
      '<iframe src="https://evil.example"></iframe>',
      '<section style="position:fixed;inset:0">x</section>'
    ].join('')
    const sanitized = sanitizeHtml(html)
    expect(sanitized).not.toContain('<style')
    expect(sanitized).not.toContain('<form')
    expect(sanitized).not.toContain('<input')
    expect(sanitized).not.toContain('<button')
    expect(sanitized).not.toContain('<iframe')
    expect(sanitized).not.toContain('style=')
  })

  it('空值返回空字符串', () => {
    expect(sanitizeHtml('')).toBe('')
    expect(sanitizeHtml(null)).toBe('')
  })
})