export function percent(value) {
  return `${Math.round((Number(value) || 0) * 1000) / 10}%`
}

export function formatTokens(value) {
  const number = Number(value) || 0
  if (number >= 1_000_000) return `${(number / 1_000_000).toFixed(2)}M`
  if (number >= 1_000) return `${(number / 1_000).toFixed(1)}K`
  return String(number)
}

export function formatCost(value) {
  const number = Number(value)
  if (!Number.isFinite(number) || number <= 0) return '0.00'
  return number < 0.01 ? number.toFixed(4) : number.toFixed(2)
}

export function formatMs(value) {
  const number = Number(value) || 0
  if (number <= 0) return '-'
  return number >= 1000 ? `${(number / 1000).toFixed(1)}s` : `${Math.round(number)}ms`
}

export function shortBucket(bucket) {
  const text = String(bucket || '')
  return text.length >= 10 ? text.slice(5, 10) : text
}

export function formatBucket(bucket) {
  return String(bucket || '').replace('T', ' ').slice(0, 16)
}

export function localDateKey(date) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

/**
 * 把后端稀疏的日桶补成连续 N 个本地自然日，保证 7/30/90 天图可比。
 * 窗口外的点会被丢弃；同一天多个点会求和。
 */
export function zeroFillSeries(points = [], days = 7, endDate = new Date()) {
  const valueByDay = new Map()
  for (const point of points) {
    const key = String(point?.bucket || '').slice(0, 10)
    if (!key) continue
    valueByDay.set(key, (valueByDay.get(key) || 0) + (Number(point?.value) || 0))
  }

  const totalDays = Math.max(1, Math.min(90, Number(days) || 7))
  const series = []
  const cursor = new Date(endDate)
  cursor.setHours(0, 0, 0, 0)

  for (let offset = totalDays - 1; offset >= 0; offset -= 1) {
    const date = new Date(cursor)
    date.setDate(cursor.getDate() - offset)
    const key = localDateKey(date)
    series.push({
      bucket: key,
      value: valueByDay.get(key) || 0
    })
  }

  return series
}