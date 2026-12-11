const DEFAULT_EMBEDDING_DIM = 1024

export function emptyCandidateForm() {
  return {
    role: 'primary',
    provider: '',
    baseUrl: '',
    model: '',
    apiKey: '',
    protocol: 'OPENAI',
    capability: 'CHAT',
    dimension: DEFAULT_EMBEDDING_DIM,
    priority: 100,
    enabled: true,
    clearApiKey: false
  }
}

export function candidateToForm(row) {
  return {
    role: row?.role || 'primary',
    provider: row?.provider || '',
    baseUrl: row?.baseUrl || '',
    model: row?.model || '',
    apiKey: '',
    protocol: row?.protocol || 'OPENAI',
    capability: row?.capability || 'CHAT',
    dimension: row?.dimension ?? DEFAULT_EMBEDDING_DIM,
    priority: row?.priority ?? 100,
    enabled: row?.enabled !== false,
    clearApiKey: false
  }
}

/**
 * 构造创建/更新请求体。
 * - 创建：必须带 apiKey。
 * - 更新：apiKey 为空表示保留原密钥；clearApiKey=true 表示清除。
 * - 向量模型：协议固定 OPENAI，维度必须与 pgvector 列一致。
 */
export function buildCandidatePayload(form, { isEdit = false } = {}) {
  const capability = form.capability === 'EMBEDDING' ? 'EMBEDDING' : 'CHAT'
  const payload = {
    role: capability === 'EMBEDDING' ? 'embedding' : form.role,
    provider: (form.provider || '').trim(),
    baseUrl: (form.baseUrl || '').trim(),
    model: (form.model || '').trim(),
    protocol: capability === 'EMBEDDING' ? 'OPENAI' : (form.protocol || 'OPENAI'),
    capability,
    priority: Number(form.priority) || 100,
    enabled: Boolean(form.enabled)
  }
  if (capability === 'EMBEDDING') {
    payload.dimension = Number(form.dimension) || DEFAULT_EMBEDDING_DIM
  }
  const apiKey = (form.apiKey || '').trim()
  if (!isEdit) {
    payload.apiKey = apiKey
    return payload
  }
  if (apiKey) {
    payload.apiKey = apiKey
  }
  if (form.clearApiKey) {
    payload.clearApiKey = true
  }
  return payload
}
