#!/usr/bin/env node
/**
 * RAGent 压测用 OpenAI 兼容 stub。
 *
 * 只用于本地/CI 压测与混沌实验，不参与生产部署。
 * 端点：
 *   GET  /health
 *   POST /control        { mode, latencyMs, chunkDelayMs, timeoutMs, failEvery }
 *   GET  /v1/models
 *   POST /v1/chat/completions   流式/非流式
 *   POST /v1/embeddings         确定性 1024 维向量
 *   POST /rerank                简单重叠打分
 *
 * 失败注入模式（X-Stub-Mode 或 /control 的 mode）：
 *   ok | 429 | 500 | timeout | reset | half-stream | malformed
 */
import http from 'node:http'
import { randomUUID } from 'node:crypto'

const PORT = Number(process.env.STUB_PORT || 19090)
const EMBEDDING_DIM = 1024

const state = {
  mode: process.env.STUB_MODE || 'ok',
  latencyMs: Number(process.env.STUB_LATENCY_MS || 30),
  chunkDelayMs: Number(process.env.STUB_CHUNK_DELAY_MS || 15),
  timeoutMs: Number(process.env.STUB_TIMEOUT_MS || 2000),
  failEvery: Number(process.env.STUB_FAIL_EVERY || 0),
  requestCount: 0
}

function json(res, status, body) {
  const payload = JSON.stringify(body)
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(payload)
  })
  res.end(payload)
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = []
    req.on('data', (chunk) => chunks.push(chunk))
    req.on('end', () => {
      try {
        const raw = Buffer.concat(chunks).toString('utf8')
        resolve(raw ? JSON.parse(raw) : {})
      } catch (error) {
        reject(error)
      }
    })
    req.on('error', reject)
  })
}

function lastUserText(messages = []) {
  for (let i = messages.length - 1; i >= 0; i -= 1) {
    const message = messages[i]
    if (message?.role === 'user') {
      if (typeof message.content === 'string') {
        return message.content
      }
      if (Array.isArray(message.content)) {
        return message.content
          .filter((part) => part?.type === 'text')
          .map((part) => part.text || '')
          .join(' ')
      }
    }
  }
  return ''
}

function failureMode(req) {
  const header = req.headers['x-stub-mode']
  if (header) {
    return String(header)
  }
  if (state.failEvery > 0 && state.requestCount % state.failEvery === 0) {
    return state.mode === 'ok' ? '500' : state.mode
  }
  return state.mode
}

function failure(res, mode) {
  if (mode === '429') {
    json(res, 429, {
      error: {
        message: 'stub rate limit',
        type: 'rate_limit_error',
        param: null,
        code: 'rate_limit_exceeded'
      }
    })
    return true
  }
  if (mode === '500') {
    json(res, 500, { error: { message: 'stub provider failure', type: 'server_error' } })
    return true
  }
  if (mode === 'timeout') {
    setTimeout(() => {
      if (!res.writableEnded) {
        json(res, 504, { error: { message: 'stub timeout', type: 'timeout_error' } })
      }
    }, Math.min(state.timeoutMs, 5000))
    return true
  }
  if (mode === 'reset') {
    res.destroy()
    return true
  }
  return false
}

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, Math.max(0, ms)))
}

function sse(res, payload) {
  res.write(`data: ${JSON.stringify(payload)}\n\n`)
}

async function chatCompletions(req, res, body) {
  const mode = failureMode(req)
  state.requestCount += 1
  console.log(`[stub] chat stream=${Boolean(body.stream)} messages=${(body.messages || []).length} tools=${(body.tools || []).length}`)
  if (failure(res, mode)) {
    return
  }
  const effectiveLatency = Number(req.headers['x-stub-delay-ms'] ?? state.latencyMs)
  await delay(effectiveLatency)
  const model = body.model || 'stub-model'
  const answer = `stub answer: ${lastUserText(body.messages).slice(0, 120) || 'ok'}`
  const id = `chatcmpl-stub-${randomUUID()}`
  const created = Math.floor(Date.now() / 1000)

  if (!body.stream) {
    json(res, 200, {
      id,
      object: 'chat.completion',
      created,
      model,
      choices: [{
        index: 0,
        message: { role: 'assistant', content: answer },
        finish_reason: 'stop'
      }],
      usage: {
        prompt_tokens: 12,
        completion_tokens: 8,
        total_tokens: 20
      }
    })
    return
  }

  res.writeHead(200, {
    'Content-Type': 'text/event-stream; charset=utf-8',
    'Cache-Control': 'no-cache',
    Connection: 'keep-alive'
  })
  const base = { id, object: 'chat.completion.chunk', created, model }
  sse(res, { ...base, choices: [{ index: 0, delta: { role: 'assistant' }, finish_reason: null }] })
  await delay(state.chunkDelayMs)
  const pieces = answer.match(/.{1,8}/gu) || [answer]
  for (let index = 0; index < pieces.length; index += 1) {
    if (mode === 'half-stream' && index === 0) {
      sse(res, { ...base, choices: [{ index: 0, delta: { content: pieces[index] }, finish_reason: null }] })
      res.destroy()
      return
    }
    if (mode === 'malformed' && index === 0) {
      res.write('data: {not-json}\n\n')
      await delay(state.chunkDelayMs)
      continue
    }
    sse(res, { ...base, choices: [{ index: 0, delta: { content: pieces[index] }, finish_reason: null }] })
    await delay(state.chunkDelayMs)
  }
  sse(res, { ...base, choices: [{ index: 0, delta: {}, finish_reason: 'stop' }] })
  if (body.stream_options?.include_usage) {
    sse(res, {
      ...base,
      choices: [],
      usage: { prompt_tokens: 12, completion_tokens: 8, total_tokens: 20 }
    })
  }
  res.write('data: [DONE]\n\n')
  res.end()
}

function deterministicEmbedding(text) {
  let hash = 2166136261
  for (let i = 0; i < text.length; i += 1) {
    hash ^= text.charCodeAt(i)
    hash = Math.imul(hash, 16777619) >>> 0
  }
  const vector = new Array(EMBEDDING_DIM)
  for (let i = 0; i < EMBEDDING_DIM; i += 1) {
    const seed = (hash + Math.imul(i + 1, 2654435761)) >>> 0
    vector[i] = Math.sin(seed / 100000) * 0.1
  }
  return vector
}

async function embeddings(req, res, body) {
  const mode = failureMode(req)
  state.requestCount += 1
  if (failure(res, mode)) {
    return
  }
  const inputs = Array.isArray(body.input) ? body.input : [body.input ?? '']
  const data = inputs.map((text, index) => ({
    object: 'embedding',
    index,
    embedding: deterministicEmbedding(String(text))
  }))
  json(res, 200, {
    object: 'list',
    data,
    model: body.model || 'stub-embedding',
    usage: { prompt_tokens: inputs.length * 8, total_tokens: inputs.length * 8 }
  })
}

function tokens(text) {
  return new Set(String(text || '').toLowerCase().match(/[\p{Script=Han}]|[a-z0-9]+/gu) || [])
}

async function rerank(req, res, body) {
  const mode = failureMode(req)
  state.requestCount += 1
  if (failure(res, mode)) {
    return
  }
  const queryTokens = tokens(body.query)
  const results = (body.documents || []).map((document, index) => {
    const documentTokens = tokens(document)
    let overlap = 0
    for (const token of queryTokens) {
      if (documentTokens.has(token)) {
        overlap += 1
      }
    }
    const score = queryTokens.size === 0 ? 0.5 : overlap / queryTokens.size
    return { index, relevance_score: Number(score.toFixed(4)) }
  })
  results.sort((left, right) => right.relevance_score - left.relevance_score)
  const topN = Number(body.top_n ?? results.length)
  json(res, 200, { results: results.slice(0, Math.max(0, topN)) })
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`)
  console.log(`[stub] ${req.method} ${url.pathname}`)

  if (req.method === 'GET' && url.pathname === '/health') {
    json(res, 200, { status: 'ok', state })
    return
  }
  if (req.method === 'POST' && url.pathname === '/control') {
    try {
      const body = await readBody(req)
      if (body.mode !== undefined) state.mode = String(body.mode)
      if (body.latencyMs !== undefined) state.latencyMs = Number(body.latencyMs)
      if (body.chunkDelayMs !== undefined) state.chunkDelayMs = Number(body.chunkDelayMs)
      if (body.timeoutMs !== undefined) state.timeoutMs = Number(body.timeoutMs)
      if (body.failEvery !== undefined) state.failEvery = Number(body.failEvery)
      if (body.resetCount) state.requestCount = 0
      json(res, 200, { status: 'ok', state })
    } catch {
      json(res, 400, { error: { message: 'invalid control payload' } })
    }
    return
  }
  if (req.method === 'GET' && url.pathname === '/v1/models') {
    json(res, 200, {
      object: 'list',
      data: [
        { id: 'stub-model', object: 'model', owned_by: 'ragent-stub' },
        { id: 'stub-embedding', object: 'model', owned_by: 'ragent-stub' }
      ]
    })
    return
  }
  if (req.method === 'POST' && url.pathname === '/v1/chat/completions') {
    try {
      await chatCompletions(req, res, await readBody(req))
    } catch {
      json(res, 400, { error: { message: 'invalid chat payload' } })
    }
    return
  }
  if (req.method === 'POST' && url.pathname === '/v1/embeddings') {
    try {
      await embeddings(req, res, await readBody(req))
    } catch {
      json(res, 400, { error: { message: 'invalid embedding payload' } })
    }
    return
  }
  if (req.method === 'POST' && (url.pathname === '/rerank' || url.pathname === '/v1/rerank')) {
    try {
      await rerank(req, res, await readBody(req))
    } catch {
      json(res, 400, { error: { message: 'invalid rerank payload' } })
    }
    return
  }

  json(res, 404, { error: { message: `not found: ${req.method} ${url.pathname}` } })
})

server.listen(PORT, '127.0.0.1', () => {
  console.log(`[stub] listening on http://127.0.0.1:${PORT}`)
  console.log(`[stub] mode=${state.mode} latency=${state.latencyMs}ms`)
})