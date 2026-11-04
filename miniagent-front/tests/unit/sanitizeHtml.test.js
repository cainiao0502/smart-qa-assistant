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

  it('空值返回空字符串', () => {
    expect(sanitizeHtml('')).toBe('')
    expect(sanitizeHtml(null)).toBe('')
  })
})