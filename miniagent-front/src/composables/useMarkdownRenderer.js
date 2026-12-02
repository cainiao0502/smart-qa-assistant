import { ref } from 'vue'
import { sanitizeHtml } from '@/utils/sanitizeHtml'

const HIGHLIGHT_LANGUAGE_LOADERS = [
  ['bash', () => import('highlight.js/lib/languages/bash')],
  ['java', () => import('highlight.js/lib/languages/java')],
  ['javascript', () => import('highlight.js/lib/languages/javascript')],
  ['json', () => import('highlight.js/lib/languages/json')],
  ['kotlin', () => import('highlight.js/lib/languages/kotlin')],
  ['markdown', () => import('highlight.js/lib/languages/markdown')],
  ['plaintext', () => import('highlight.js/lib/languages/plaintext')],
  ['python', () => import('highlight.js/lib/languages/python')],
  ['sql', () => import('highlight.js/lib/languages/sql')],
  ['typescript', () => import('highlight.js/lib/languages/typescript')],
  ['xml', () => import('highlight.js/lib/languages/xml')],
  ['yaml', () => import('highlight.js/lib/languages/yaml')]
]

function escapeHtml(value) {
  return String(value)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;')
}

// 模型输出的标题常写成 "##1.先把心态放稳"（# 后无空格），
// 标准 Markdown 不识别，整篇会糊成一堵字墙。这里按行补齐空格做容错。
function normalizeModelMarkdown(content) {
  return String(content).replace(/^(#{1,6})(?=[^\s#])/gm, '$1 ')
}

// 渲染器状态放在模块级：聊天消息与运行检查器必须共享同一次 marked 初始化，
// 否则后挂载的组件会拿到 null 实例，只能回退到纯文本转义。
const markdownRendererVersion = ref(0)
// 缓存按「条目数 + 字符总量」双重上限淘汰：长会话里每条消息的渲染 HTML
// 可能有几十 KB，只按条数限制（旧实现 80 条）仍会驻留数 MB DOM 字符串。
const markdownCache = new Map()
const MARKDOWN_CACHE_MAX_ENTRIES = 80
const MARKDOWN_CACHE_MAX_CHARS = 1_500_000
let markdownCacheChars = 0
let markedInstance = null
let highlightInstance = null
let markdownInitPromise = null

// Stream rendering throttle state
let lastStreamRenderTime = 0
let lastStreamRenderedContent = ''
let lastStreamRenderedHtml = ''
const STREAM_RENDER_THROTTLE_MS = 60
const STREAM_RENDER_THROTTLE_THRESHOLD = 800

function cacheGet(key) {
  if (!markdownCache.has(key)) {
    return undefined
  }
  const value = markdownCache.get(key)
  // 命中后移到末尾，保持 LRU 顺序
  markdownCache.delete(key)
  markdownCache.set(key, value)
  return value
}

function cacheSet(key, html) {
  const existing = markdownCache.get(key)
  if (existing !== undefined) {
    markdownCacheChars -= key.length + existing.length
    markdownCache.delete(key)
  }
  markdownCache.set(key, html)
  markdownCacheChars += key.length + html.length
  while (
    markdownCache.size > 1
    && (markdownCache.size > MARKDOWN_CACHE_MAX_ENTRIES
      || markdownCacheChars > MARKDOWN_CACHE_MAX_CHARS)
  ) {
    const oldestKey = markdownCache.keys().next().value
    const oldestValue = markdownCache.get(oldestKey) || ''
    markdownCache.delete(oldestKey)
    markdownCacheChars -= oldestKey.length + oldestValue.length
  }
  if (markdownCacheChars < 0) {
    markdownCacheChars = 0
  }
}

function clearMarkdownCache() {
  markdownCache.clear()
  markdownCacheChars = 0
}

export function useMarkdownRenderer() {
  async function initializeMarkdownRenderer() {
    if (markdownInitPromise) {
      return markdownInitPromise
    }

    markdownInitPromise = Promise.all([
      import('marked'),
      import('highlight.js/lib/core'),
      ...HIGHLIGHT_LANGUAGE_LOADERS.map(([, loader]) => loader()),
      import('highlight.js/styles/github.css')
    ])
      .then(([markedModule, hljsModule, ...loadedModules]) => {
        markedInstance = markedModule.marked
        highlightInstance = hljsModule.default
        HIGHLIGHT_LANGUAGE_LOADERS.forEach(([name], index) => {
          highlightInstance.registerLanguage(name, loadedModules[index].default)
        })
        markedInstance.setOptions({ breaks: true })
        // marked 18 已移除 highlight 选项：必须通过自定义 renderer 才能高亮代码块，
        // 否则语言包与 CSS 全部加载了却没有任何效果。
        markedInstance.use({
          renderer: {
            code(token) {
              const text = typeof token === 'string' ? token : token?.text ?? ''
              const rawLang = typeof token === 'string' ? '' : token?.lang ?? ''
              const language = String(rawLang).trim().split(/\s+/)[0]
              const safeLanguage = /^[a-zA-Z0-9+#._-]+$/.test(language) ? language : ''
              let highlighted = ''
              try {
                if (safeLanguage && highlightInstance?.getLanguage(safeLanguage)) {
                  highlighted = highlightInstance.highlight(text, { language: safeLanguage }).value
                } else if (highlightInstance) {
                  highlighted = highlightInstance.highlightAuto(text).value
                }
              } catch {
                highlighted = ''
              }
              const className = safeLanguage
                ? `hljs language-${safeLanguage}`
                : 'hljs'
              return `<pre><code class="${className}">${highlighted || escapeHtml(text)}</code></pre>\n`
            }
          }
        })
        clearMarkdownCache()
        markdownRendererVersion.value += 1
      })
      .catch((error) => {
        markdownInitPromise = null
        throw error
      })

    return markdownInitPromise
  }

  function renderMarkdownWithCache(content) {
    if (!content) {
      return ''
    }
    const normalized = normalizeModelMarkdown(content)
    const cacheKey = `${markdownRendererVersion.value}:${normalized}`
    const cached = cacheGet(cacheKey)
    if (cached !== undefined) {
      return cached
    }
    // marked 不做 XSS 消毒：输出可能复述文档/工具内容，必须过 DOMPurify 再进 v-html；
    // 先把表格包裹在横向滚动容器内，再交给 DOMPurify 清洗并校验闭合结构
    const rawHtml = markedInstance
      ? markedInstance
          .parse(normalized)
          .replace(/<table>/g, '<div class="md-table-wrap"><table>')
          .replace(/<\/table>/g, '</table></div>')
      : null
    const html = rawHtml !== null
      ? sanitizeHtml(rawHtml)
      : escapeHtml(normalized).replace(/\n/g, '<br>')
    cacheSet(cacheKey, html)
    return html
  }

  function renderMarkdown(content) {
    return renderMarkdownWithCache(content)
  }

  function renderStreamMarkdown(content) {
    if (!content) return ''

    const now = performance.now()
    const elapsed = now - lastStreamRenderTime
    const contentGrowth = content.length - lastStreamRenderedContent.length

    // Throttle: skip re-parse if rendered recently AND content growth is small
    // This prevents O(n²) re-parsing on every frame during streaming
    if (
      lastStreamRenderedHtml
      && elapsed < STREAM_RENDER_THROTTLE_MS
      && contentGrowth < STREAM_RENDER_THROTTLE_THRESHOLD
      && content.startsWith(lastStreamRenderedContent)
    ) {
      // Reuse previous HTML, only escape the new tail
      const tail = content.slice(lastStreamRenderedContent.length)
      const escapedTail = escapeHtml(tail).replace(/\n/g, '<br>')
      return lastStreamRenderedHtml + escapedTail + '<span class="stream-cursor"></span>'
    }

    const html = renderMarkdownWithCache(content)
    lastStreamRenderTime = now
    lastStreamRenderedContent = content
    lastStreamRenderedHtml = html
    return html + '<span class="stream-cursor"></span>'
  }

  function resetStreamCache() {
    lastStreamRenderTime = 0
    lastStreamRenderedContent = ''
    lastStreamRenderedHtml = ''
  }

  return {
    initializeMarkdownRenderer,
    renderMarkdown,
    renderStreamMarkdown,
    resetStreamCache
  }
}
