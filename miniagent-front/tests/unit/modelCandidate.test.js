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

  it('文本模型默认 OpenAI / CHAT，payload 带协议与能力', () => {
    const payload = buildCandidatePayload(baseForm)
    expect(payload.protocol).toBe('OPENAI')
    expect(payload.capability).toBe('CHAT')
    expect(payload).not.toHaveProperty('dimension')
  })

  it('Anthropic 文本模型保留协议', () => {
    const payload = buildCandidatePayload({ ...baseForm, protocol: 'ANTHROPIC' })
    expect(payload.protocol).toBe('ANTHROPIC')
    expect(payload.capability).toBe('CHAT')
  })

  it('向量模型固定 embedding + OpenAI + 维度，忽略表单里的 role/protocol', () => {
    const payload = buildCandidatePayload({
      ...baseForm,
      capability: 'EMBEDDING',
      role: 'primary',
      protocol: 'ANTHROPIC',
      dimension: 1024
    })
    expect(payload).toMatchObject({
      role: 'embedding',
      protocol: 'OPENAI',
      capability: 'EMBEDDING',
      dimension: 1024
    })
  })

  it('编辑向量模型时可回填协议 / 能力 / 维度', () => {
    const form = candidateToForm({
      id: 2, role: 'embedding', provider: 'p', baseUrl: 'u', model: 'e',
      protocol: 'OPENAI', capability: 'EMBEDDING', dimension: 1024, enabled: true
    })
    expect(form).toMatchObject({
      role: 'embedding',
      protocol: 'OPENAI',
      capability: 'EMBEDDING',
      dimension: 1024
    })
  })
})