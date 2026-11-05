import DOMPurify from 'dompurify'

/**
 * Markdown 渲染输出的统一消毒入口。
 *
 * <p>marked 官方明确不做 XSS 消毒（https://marked.js.org/#usage —— "marked does
 * not sanitize the output HTML"）。模型输出的 HTML 会经 v-html 直接插入 DOM，
 * 而输出内容可能复述知识库文档原文或 MCP 工具返回的外部内容——恶意文档可以
 * 借此注入 <img onerror>、<a href="javascript:"> 等载荷，属于 OWASP LLM01 的
 * 下游利用面。所有 marked 输出必须经过本函数再进 v-html。</p>
 *
 * <p>除脚本/事件处理器外，还显式禁止表单类与样式类标签：DOMPurify 的 html
 * 配置默认允许 form/input/button/style，模型或文档内容可借此渲染钓鱼表单，
 * 或用整页样式覆盖可信 UI（点击劫持）。</p>
 */
export function sanitizeHtml(html) {
  if (!html) {
    return html ?? ''
  }
  return DOMPurify.sanitize(html, {
    // 保留 highlight.js 的 class 与表格/链接等正常 Markdown 产物
    USE_PROFILES: { html: true },
    FORBID_TAGS: [
      'style', 'form', 'input', 'button', 'textarea', 'select', 'option',
      'template', 'iframe', 'frame', 'object', 'embed', 'link', 'meta', 'base'
    ],
    FORBID_ATTR: ['style', 'formaction', 'action', 'method', 'ping']
  })
}
