import { describe, expect, it } from 'vitest'
import { extractPlaceholders, missingPlaceholders, unknownPlaceholders } from '@/utils/promptTemplate'

describe('promptTemplate utils', () => {
  it('提取占位符并去重、保留出现顺序', () => {
    expect(extractPlaceholders('{{question}} {{history}} {{question}}')).toEqual([
      'question',
      'history'
    ])
  })

  it('忽略空内容与非占位符文本', () => {
    expect(extractPlaceholders('')).toEqual([])
    expect(extractPlaceholders('plain text {{ }}')).toEqual([])
  })

  it('返回缺失的必需占位符', () => {
    expect(missingPlaceholders('Q={{question}}', ['question', 'history'])).toEqual(['history'])
    expect(missingPlaceholders('Q={{question}} H={{history}}', ['question', 'history'])).toEqual([])
  })

  it('返回不在允许清单内的占位符', () => {
    expect(unknownPlaceholders('Q={{question}} X={{questoin}}', ['question'])).toEqual(['questoin'])
  })
})