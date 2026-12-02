const CITE_HREF_PREFIX = '#ragent-cite-'

function escapeRegExp(text) {
  return String(text).replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

function escapeHtmlText(text) {
  return String(text)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

function escapeHtmlFull(text) {
  return escapeHtmlText(text)
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function escapeAttr(text) {
  return String(text)
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

function unescapeBasicEntities(text) {
  return String(text)
    .replace(/&amp;/gi, '&')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
}

function buildReferenceLookup(references) {
  const byDocAndChunk = new Map()
  const byDoc = new Map()
  const docNameCandidates = new Set()

  references.forEach((ref, index) => {
    const rawName = String(ref?.documentName || '').trim()
    if (!rawName) return
    const key = rawName.toLowerCase()
    if (!byDoc.has(key)) {
      byDoc.set(key, index)
    }
    if (ref.chunkIndex !== null && ref.chunkIndex !== undefined) {
      const chunkKey = `${key}::${Number(ref.chunkIndex)}`
      if (!byDocAndChunk.has(chunkKey)) {
        byDocAndChunk.set(chunkKey, index)
      }
    }
    docNameCandidates.add(rawName)
    docNameCandidates.add(escapeHtmlText(rawName))
    docNameCandidates.add(escapeHtmlFull(rawName))
  })

  if (!docNameCandidates.size) return null

  const sortedNames = [...docNameCandidates].sort((a, b) => b.length - a.length)
  const docPattern = sortedNames.map(escapeRegExp).join('|')
  const chunkTail = '(?:[,，\\s]+片段\\s*[#＃]\\s*(\\d+)(?:\\s*[,，]\\s*段落\\s*[#＃]\\s*\\d+)?)?'
  // 匹配三种常见引用样式：
  // 1. 括号/方括号包裹（支持可选「来源：」与片段号）
  // 2. 显式「来源：文档名...」
  // 3. 「文档名, 片段#N」
  const pattern = new RegExp(
    `(?:[（(\\[])\\s*(?:来源\\s*[:：]\\s*)?(${docPattern})${chunkTail}\\s*[）)\\]]`
      + `|来源\\s*[:：]\\s*(${docPattern})${chunkTail}`
      + `|(${docPattern})\\s*[,，\\s]+片段\\s*[#＃]\\s*(\\d+)(?:\\s*[,，]\\s*段落\\s*[#＃]\\s*\\d+)?`,
    'g'
  )

  return { references, byDocAndChunk, byDoc, pattern }
}

function resolveIndex(lookup, rawMatchedDoc, rawChunkNum) {
  if (!rawMatchedDoc) return -1
  const normDoc = unescapeBasicEntities(rawMatchedDoc).trim().toLowerCase()
  if (rawChunkNum !== undefined && rawChunkNum !== '') {
    const byChunk = lookup.byDocAndChunk.get(`${normDoc}::${Number(rawChunkNum)}`)
    if (byChunk !== undefined) return byChunk
  }
  const byDocOnly = lookup.byDoc.get(normDoc)
  return byDocOnly !== undefined ? byDocOnly : -1
}

function linkifyTextSegment(text, lookup) {
  lookup.pattern.lastIndex = 0
  return text.replace(lookup.pattern, (full, doc1, chunk1, doc2, chunk2, doc3, chunk3) => {
    const doc = doc1 || doc2 || doc3
    const chunk = chunk1 ?? chunk2 ?? chunk3
    const refIndex = resolveIndex(lookup, doc, chunk)
    if (refIndex < 0) return full

    const ref = lookup.references[refIndex]
    const docLabel = ref?.documentName || unescapeBasicEntities(doc)
    const hasPage = Number(ref?.page) > 0
    const title = hasPage
      ? `打开 ${docLabel} 第 ${Number(ref.page)} 页`
      : `查看 ${docLabel} 引用片段`
    const pageTag = hasPage ? `<span class="md-cite-page">P${Number(ref.page)}</span>` : ''
    return `<a href="${CITE_HREF_PREFIX}${refIndex}" class="md-cite-link" title="${escapeAttr(title)}">${full}${pageTag}</a>`
  })
}

export function linkifyCitationsHtml(html, references) {
  if (!html || !Array.isArray(references) || !references.length) {
    return html || ''
  }
  const lookup = buildReferenceLookup(references)
  if (!lookup) return html

  const tokens = html.match(/<[^>]*>|[^<]+/g)
  if (!tokens) return html

  const skipStack = []
  return tokens
    .map((token) => {
      if (token.startsWith('<')) {
        const openMatch = token.match(/^<\s*(pre|code|a)(?=[\s>/])/i)
        if (openMatch && !/\/>$/.test(token)) {
          skipStack.push(openMatch[1].toLowerCase())
          return token
        }
        const closeMatch = token.match(/^<\s*\/\s*(pre|code|a)\s*>/i)
        if (closeMatch) {
          const target = closeMatch[1].toLowerCase()
          const idx = skipStack.lastIndexOf(target)
          if (idx >= 0) skipStack.splice(idx, 1)
        }
        return token
      }
      if (skipStack.length > 0) {
        return token
      }
      return linkifyTextSegment(token, lookup)
    })
    .join('')
}

export function parseCitationHref(href) {
  if (typeof href !== 'string' || !href.startsWith(CITE_HREF_PREFIX)) {
    return -1
  }
  const index = Number(href.slice(CITE_HREF_PREFIX.length))
  return Number.isInteger(index) && index >= 0 ? index : -1
}
