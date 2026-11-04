#!/usr/bin/env node
/**
 * 无 k6 环境下的最小压测：对 /v1/chat/completions 发起 N 次非流式请求，
 * 输出成功数、错误数与 p50/p95 延迟。用于本地 stub 冒烟，不替代 k6 场景。
 */
const BASE_URL = process.env.BASE_URL || 'http://127.0.0.1:8080'
const API_KEY = process.env.API_KEY || ''
const TOTAL = Number(process.env.REQUESTS || 20)
const CONCURRENCY = Number(process.env.CONCURRENCY || 4)
const MODEL = process.env.MODEL || 'ragent'

if (!API_KEY) {
  console.error('API_KEY is required')
  process.exit(1)
}

const latencies = []
let errors = 0

async function one(index) {
  const started = performance.now()
  try {
    const response = await fetch(`${BASE_URL}/v1/chat/completions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${API_KEY}`
      },
      body: JSON.stringify({
        model: MODEL,
        messages: [{ role: 'user', content: `smoke ${index}` }],
        stream: false,
        ragent: { session_id: `node-smoke-${index % CONCURRENCY}` }
      })
    })
    if (!response.ok) {
      errors += 1
      return
    }
    const body = await response.json()
    if (!body?.choices?.length) {
      errors += 1
    }
  } catch {
    errors += 1
  } finally {
    latencies.push(performance.now() - started)
  }
}

async function worker(workerId) {
  for (let index = workerId; index < TOTAL; index += CONCURRENCY) {
    await one(index)
  }
}

function percentile(values, p) {
  if (!values.length) return 0
  const sorted = [...values].sort((a, b) => a - b)
  const position = Math.min(sorted.length - 1, Math.floor((p / 100) * sorted.length))
  return sorted[position]
}

const start = performance.now()
await Promise.all(Array.from({ length: CONCURRENCY }, (_, id) => worker(id)))
const elapsed = performance.now() - start

console.log(JSON.stringify({
  total: TOTAL,
  errors,
  errorRate: TOTAL === 0 ? 0 : errors / TOTAL,
  elapsedMs: Math.round(elapsed),
  rps: Number((TOTAL / (elapsed / 1000)).toFixed(2)),
  p50Ms: Number(percentile(latencies, 50).toFixed(1)),
  p95Ms: Number(percentile(latencies, 95).toFixed(1))
}, null, 2))