export const DOCUMENT_STATUS_META = Object.freeze({
  UPLOADED: { label: '已上传', tone: 'info' },
  PARSED: { label: '已解析', tone: 'accent' },
  INDEXING: { label: '索引中', tone: 'warning' },
  INDEXED: { label: '已索引', tone: 'success' },
  FAILED: { label: '失败', tone: 'danger' }
})

export const TASK_PROGRESS_META = Object.freeze({
  PENDING: { label: '等待中', percent: 10 },
  PARSING: { label: '解析文档', percent: 25 },
  CHUNKING: { label: '切分文本', percent: 45 },
  EMBEDDING: { label: '生成向量', percent: 70 },
  INDEXING: { label: '写入索引', percent: 90 }
})

export function isIndexAnomaly(doc) {
  return String(doc?.status || '').toUpperCase() === 'INDEXED' && Number(doc?.chunkCount || 0) <= 0
}

export function isKeywordOnlyIndex(doc) {
  const chunkCount = Number(doc?.chunkCount || 0)
  const vectorChunkCount = Number(doc?.vectorChunkCount ?? chunkCount)
  return String(doc?.status || '').toUpperCase() === 'INDEXED'
    && chunkCount > 0
    && vectorChunkCount < chunkCount
}

export function canReindex(doc) {
  const status = String(doc?.status || '').toUpperCase()
  if (status === 'INDEXING') return false
  if (isKeywordOnlyIndex(doc)) return true
  if (status === 'INDEXED' && Number(doc?.chunkCount || 0) > 0) return false
  return true
}

export function documentStatusMeta(doc) {
  if (isIndexAnomaly(doc)) return { label: '索引异常', tone: 'warning' }
  if (isKeywordOnlyIndex(doc)) return { label: '关键词模式', tone: 'warning' }
  const key = String(doc?.status || '').toUpperCase()
  return DOCUMENT_STATUS_META[key] || { label: key || '未知', tone: 'neutral' }
}

export function summarizeDocuments(docs = []) {
  const zeroChunkDocumentCount = docs.filter((doc) => isIndexAnomaly(doc)).length
  return {
    documentCount: docs.length,
    chunkCount: docs.reduce((sum, doc) => sum + Number(doc?.chunkCount || 0), 0),
    zeroChunkDocumentCount,
    hasIndexAnomaly: zeroChunkDocumentCount > 0
  }
}

export function roleLabel(role) {
  if (role === 'OWNER') return '所有者'
  if (role === 'EDITOR') return '可编辑'
  if (role === 'VIEWER') return '只读'
  return role || '未知'
}

export function roleTone(role) {
  if (role === 'OWNER') return 'accent'
  if (role === 'EDITOR') return 'success'
  if (role === 'VIEWER') return 'info'
  return 'neutral'
}

export function fileTypeTone(fileType) {
  const type = String(fileType || '').toLowerCase()
  if (type === 'pdf') return 'danger'
  if (type === 'md' || type === 'txt') return 'accent'
  if (type === 'doc' || type === 'docx') return 'info'
  return 'neutral'
}
