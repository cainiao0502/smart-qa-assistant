import { describe, expect, it } from 'vitest'
import {
  formatCost,
  formatMs,
  formatTokens,
  percent,
  zeroFillSeries
} from '@/utils/metricsFormat'

describe('metricsFormat', () => {
  it('格式化百分比、token、成本与耗时', () => {
    expect(percent(0.9048)).toBe('90.5%')
    expect(percent(0)).toBe('0%')
    expect(formatTokens(999)).toBe('999')
    expect(formatTokens(1200)).toBe('1.2K')
    expect(formatTokens(1250000)).toBe('1.25M')
    expect(formatCost(0)).toBe('0.00')
    expect(formatCost(0.0042)).toBe('0.0042')
    expect(formatCost(1.234)).toBe('1.23')
    expect(formatMs(0)).toBe('-')
    expect(formatMs(320)).toBe('320ms')
    expect(formatMs(2100)).toBe('2.1s')
  })

  it('按本地自然日补零、丢弃窗口外点并合并同日值', () => {
    const end = new Date(2026, 10, 5)
    const points = [
      { bucket: '2026-11-03T00:00:00', value: 2 },
      { bucket: '2026-11-04T00:00:00', value: 1 },
      { bucket: '2026-11-04T00:00:00', value: 3 },
      { bucket: '2026-10-01T00:00:00', value: 99 }
    ]

    const series = zeroFillSeries(points, 3, end)
    expect(series).toEqual([
      { bucket: '2026-11-03', value: 2 },
      { bucket: '2026-11-04', value: 4 },
      { bucket: '2026-11-05', value: 0 }
    ])
  })

  it('7/30/90 天都返回精确天数', () => {
    const end = new Date(2026, 10, 5)
    expect(zeroFillSeries([], 7, end)).toHaveLength(7)
    expect(zeroFillSeries([], 30, end)).toHaveLength(30)
    expect(zeroFillSeries([], 90, end)).toHaveLength(90)
  })
})