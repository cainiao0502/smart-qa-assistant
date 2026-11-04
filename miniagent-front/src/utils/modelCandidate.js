export function emptyCandidateForm() {
  return {
    role: 'primary',
    provider: '',
    baseUrl: '',
    model: '',
    apiKey: '',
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
    priority: row?.priority ?? 100,
    enabled: row?.enabled !== false,
    clearApiKey: false
  }
}

/**
 * 构造创建/更新请求体。
 * - 创建：必须带 apiKey。
 * - 更新：apiKey 为空表示保留原密钥；clearApiKey=true 表示清除。
 */
export function buildCandidatePayload(form, { isEdit = false } = {}) {
  const payload = {
    role: form.role,
    provider: (form.provider || '').trim(),
    baseUrl: (form.baseUrl || '').trim(),
    model: (form.model || '').trim(),
    priority: Number(form.priority) || 100,
    enabled: Boolean(form.enabled)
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