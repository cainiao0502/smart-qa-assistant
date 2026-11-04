import http from 'node:http'

const PORT = Number(process.env.MOCK_PORT || 18090)
const sessions = new Map()
const feedback = new Map()

function readBody(req) {
  return new Promise((resolve) => {
    let body = ''
    req.on('data', (chunk) => {
      body += chunk
    })
    req.on('end', () => {
      try {
        resolve(body ? JSON.parse(body) : {})
      } catch {
        resolve({})
      }
    })
  })
}

function json(res, status, payload) {
  res.writeHead(status, { 'Content-Type': 'application/json;charset=UTF-8' })
  res.end(JSON.stringify(payload))
}

function ok(res, data) {
  json(res, 200, { code: 'SUCCESS', data })
}

function sseEvent(res, name, data) {
  res.write(`event: ${name}\ndata: ${JSON.stringify(data)}\n\n`)
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

async function streamChat(req, res) {
  const body = await readBody(req)
  const sessionId = body.sessionId || 'sess_e2e'
  const question = body.question || ''
  const answer = '这是 E2E 模拟答案。'
  const references = [{
    docId: 1,
    documentName: 'e2e.md',
    fileType: 'md',
    chunkIndex: 0,
    chunkText: 'E2E 知识库片段',
    score: 0.93
  }]

  sessions.set(sessionId, [
    { role: 'user', content: question, kbId: body.kbId ?? null, createdAt: new Date().toISOString() },
    {
      role: 'assistant',
      content: answer,
      kbId: body.kbId ?? null,
      runId: 'run-e2e',
      runStatus: 'SUCCESS',
      references,
      toolCalls: [],
      agentSteps: [],
      agentPlan: [],
      createdAt: new Date().toISOString()
    }
  ])

  res.writeHead(200, {
    'Content-Type': 'text/event-stream;charset=UTF-8',
    'Cache-Control': 'no-cache',
    Connection: 'keep-alive'
  })

  sseEvent(res, 'start', { sessionId, kbId: body.kbId ?? null })
  await sleep(30)
  sseEvent(res, 'thinking', { delta: '分析问题中…' })
  await sleep(30)
  sseEvent(res, 'message', { delta: '这是 ' })
  await sleep(30)
  sseEvent(res, 'message', { delta: 'E2E 模拟答案。' })
  await sleep(30)
  sseEvent(res, 'references', references)
  await sleep(30)
  sseEvent(res, 'done', {
    answer,
    answerMode: 'chat',
    runId: 'run-e2e',
    runStatus: 'SUCCESS',
    references,
    toolCalls: [],
    agentSteps: [],
    agentPlan: [],
    usage: { llmCalls: 1, inputTokens: 10, outputTokens: 5, loopDurationMs: 120 }
  })
  res.end()
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://${req.headers.host}`)
  const path = url.pathname

  if (req.method === 'POST' && (path === '/api/auth/login' || path === '/api/auth/register')) {
    ok(res, { token: 'e2e-token', userId: 1, username: 'e2e', role: 'user' })
    return
  }
  if (path === '/api/auth/me') {
    ok(res, { userId: 1, username: 'e2e', role: 'user' })
    return
  }
  if (path === '/api/kb' && req.method === 'GET') {
    ok(res, [{ id: 1, name: 'E2E 知识库', description: 'mock', role: 'OWNER' }])
    return
  }
  if (path === '/api/kb/1/documents' && req.method === 'GET') {
    ok(res, [])
    return
  }
  if (path === '/api/skills/available' && req.method === 'GET') {
    ok(res, [])
    return
  }
  if (path === '/api/chat/sessions' && req.method === 'GET') {
    ok(res, [...sessions.keys()].map((id) => ({ sessionId: id, title: 'E2E 会话', messageCount: 2 })))
    return
  }
  if (req.method === 'GET' && path.startsWith('/api/chat/sessions/') && path.endsWith('/messages')) {
    const sessionId = decodeURIComponent(path.slice('/api/chat/sessions/'.length, -'/messages'.length))
    ok(res, sessions.get(sessionId) || [])
    return
  }
  if (req.method === 'POST' && path === '/api/chat/stream') {
    await streamChat(req, res)
    return
  }
  if (path === '/api/chat/runs/run-e2e' && req.method === 'GET') {
    ok(res, {
      runId: 'run-e2e',
      sessionId: 'sess_e2e',
      status: 'SUCCESS',
      userGoal: '你好',
      finalAnswer: '这是 E2E 模拟答案。',
      steps: [],
      references: [],
      toolCalls: [],
      usage: { llmCalls: 1, inputTokens: 10, outputTokens: 5, loopDurationMs: 120 }
    })
    return
  }
  if (path === '/api/chat/runs/run-e2e/feedback') {
    if (req.method === 'POST') {
      const body = await readBody(req)
      feedback.set('run-e2e', body.rating)
      ok(res, { runId: 'run-e2e', rating: body.rating })
      return
    }
    if (req.method === 'GET') {
      const rating = feedback.get('run-e2e')
      ok(res, rating ? { runId: 'run-e2e', rating } : null)
      return
    }
  }

  json(res, 404, { code: 'NOT_FOUND', message: `mock route not found: ${req.method} ${path}` })
})

server.listen(PORT, '127.0.0.1', () => {
  console.log(`[e2e mock] listening on http://127.0.0.1:${PORT}`)
})