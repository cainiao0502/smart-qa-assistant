import { describe, expect, it } from 'vitest'
import {
  buildFormState,
  buildInheritState,
  buildRetrievalPayload,
  formatConfigValue
} from '@/utils/retrievalConfig'

const fields = [
  { key: 'topK', type: 'number' },
  { key: 'vectorEnabled', type: 'boolean' },
  { key: 'rerankEnabled', type: 'boolean' }
]

describe('retrievalConfig utils', () => {
  it('null/undefined 覆盖视为继承，非空视为自定义', () => {
    const inherit = buildInheritState(fields, {
      topK: 8,
      vectorEnabled: null,
      rerankEnabled: false
    })
    expect(inherit).toEqual({ topK: false, vectorEnabled: true, rerankEnabled: false })
  })

  it('表单值优先取 KB 覆盖，其次全局默认', () => {
    const form = buildFormState(
      fields,
      { topK: 8, vectorEnabled: null, rerankEnabled: true },
      { topK: 4, vectorEnabled: true, rerankEnabled: false }
    )
    expect(form).toEqual({ topK: 8, vectorEnabled: true, rerankEnabled: true })
  })

  it('继承字段提交 null，自定义字段提交表单值', () => {
    const payload = buildRetrievalPayload(
      fields,
      { topK: 8, vectorEnabled: true, rerankEnabled: false },
      { topK: false, vectorEnabled: true, rerankEnabled: false }
    )
    expect(payload).toEqual({ topK: 8, vectorEnabled: null, rerankEnabled: false })
  })

  it('格式化全局值与 null', () => {
    expect(formatConfigValue(null)).toBe('继承')
    expect(formatConfigValue(true)).toBe('开')
    expect(formatConfigValue(0.4)).toBe('0.4')
  })
})