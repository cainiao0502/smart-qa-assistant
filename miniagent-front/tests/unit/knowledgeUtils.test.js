import { describe, expect, it } from 'vitest'
import {
  canReindex,
  documentStatusMeta,
  isIndexAnomaly,
  roleLabel,
  summarizeDocuments
} from '@/utils/knowledge'
import { formatDate, formatNumber } from '@/utils/format'

describe('knowledge utils', () => {
  it('识别已索引但零切片的异常', () => {
    expect(isIndexAnomaly({ status: 'INDEXED', chunkCount: 0 })).toBe(true)
    expect(isIndexAnomaly({ status: 'INDEXED', chunkCount: 3 })).toBe(false)
    expect(isIndexAnomaly({ status: 'FAILED', chunkCount: 0 })).toBe(false)
  })

  it('重建索引规则：索引中与正常已索引不可重跑，异常可强制重建', () => {
    expect(canReindex({ status: 'INDEXING', chunkCount: 0 })).toBe(false)
    expect(canReindex({ status: 'INDEXED', chunkCount: 4 })).toBe(false)
    expect(canReindex({ status: 'INDEXED', chunkCount: 0 })).toBe(true)
    expect(canReindex({ status: 'FAILED', chunkCount: 0 })).toBe(true)
  })

  it('汇总文档规模并优先显示索引异常状态', () => {
    const docs = [
      { status: 'INDEXED', chunkCount: 3 },
      { status: 'INDEXED', chunkCount: 0 },
      { status: 'FAILED', chunkCount: 0 }
    ]
    expect(summarizeDocuments(docs)).toEqual({
      documentCount: 3,
      chunkCount: 3,
      zeroChunkDocumentCount: 1,
      hasIndexAnomaly: true
    })
    expect(documentStatusMeta(docs[1])).toEqual({ label: '索引异常', tone: 'warning' })
    expect(documentStatusMeta(docs[2])).toEqual({ label: '失败', tone: 'danger' })
  })

  it('角色与数字/日期格式化', () => {
    expect(roleLabel('OWNER')).toBe('所有者')
    expect(roleLabel('EDITOR')).toBe('可编辑')
    expect(roleLabel('VIEWER')).toBe('只读')
    expect(formatNumber(1234)).toBe('1,234')
    expect(formatDate('')).toBe('—')
    expect(formatDate('2026-10-01T08:00:00Z')).toContain('2026')
  })
})