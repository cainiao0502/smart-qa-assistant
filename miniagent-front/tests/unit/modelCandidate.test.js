import { describe, expect, it } from 'vitest'
import {
  buildCandidatePayload,
  candidateToForm,
  emptyCandidateForm
} from '@/utils/modelCandidate'

const baseForm = {
  ...emptyCandidateForm(),
  provider: ' minimax ',
  baseUrl: ' https://api.example.com/v1 ',
  model: 'm1',
  apiKey: ' sk-123 ',
  priority: 50,
  enabled: true
}

describe('modelCandidate utils', () => {
  it('创建请求包含 apiKey 并 trim 文本字段', () => {
    const payload = buildCandidatePayload(baseForm)
    expect(payload).toMatchObject({
      role: 'primary',
      provider: 'minimax',
      baseUrl: 'https://api.example.com/v1',
      model: 'm1',
      apiKey: 'sk-123',
      priority: 50,
      enabled: true
    })
  })

  it('更新时分清「保留原密钥」与「清除密钥」', () => {
    const keep = buildCandidatePayload({ ...baseForm, apiKey: '' }, { isEdit: true })
    expect(keep).not.toHaveProperty('apiKey')
    expect(keep).not.toHaveProperty('clearApiKey')

    const clear = buildCandidatePayload(
      { ...baseForm, apiKey: '', clearApiKey: true },
      { isEdit: true }
    )
    expect(clear.clearApiKey).toBe(true)
  })

  it('编辑时填写新 key 会覆盖', () => {
    const payload = buildCandidatePayload({ ...baseForm, apiKey: 'sk-new' }, { isEdit: true })
    expect(payload.apiKey).toBe('sk-new')
  })

  it('表单转换不携带原密钥', () => {
    const form = candidateToForm({
      id: 1, role: 'utility', provider: 'p', baseUrl: 'u', model: 'm',
      apiKeyMask: 'sk-****abcd', priority: 10, enabled: false
    })
    expect(form).toMatchObject({ role: 'utility', provider: 'p', apiKey: '', clearApiKey: false })
  })
})