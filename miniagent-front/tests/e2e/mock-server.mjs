import http from 'node:http'

const PORT = Number(process.env.MOCK_PORT || 18090)
const sessions = new Map()
const feedback = new Map()
const featureFlags = { agentEnabled: false, skillsEnabled: false, mcpEnabled: false, mcpConfigured: false }

let nextKbId = 10
let nextDocId = 100
let nextApiKeyId = 1

const apiKeys = [
  {
    id: 1,
    name: '默认测试密钥',
    keyPrefix: 'rg_live_e2e1',
    scopes: 'chat,retrieval',
    lastUsedAt: '2026-10-20T09:00:00',
    expiresAt: '2027-10-20T09:00:00',
    revokedAt: null,
    createdAt: '2026-10-01T08:00:00'
  }
]

const userMemories = [
  {
    id: 1,
    memoryType: 'preference',
    content: '回答请尽量给出具体参数与文件位置。',
    confidence: 0.92,
    createdAt: '2026-10-15T10:00:00',
    updatedAt: '2026-10-18T11:30:00',
    lastUsedAt: '2026-10-20T09:00:00'
  }
]

const auditLogs = [
  {
    id: 101,
    actorUserId: 1,
    action: 'prompt.publish',
    resourceType: 'prompt_template',
    resourceId: 'rag.answer',
    resultStatus: 'SUCCESS',
    traceId: 'trace-e2e-001',
    detailJson: '{"version":2}',
    createdAt: '2026-10-20T08:00:00'
  }
]

const adminUsers = [
  {
    id: 1,
    username: 'e2e',
    role: 'user',
    enabled: true,
    locked: false,
    failedLoginAttempts: 0,
    lockedUntil: null,
    createdAt: '2026-10-01T08:00:00Z',
    updatedAt: '2026-10-01T08:00:00Z'
  },
  {
    id: 2,
    username: 'e2e_admin',
    role: 'admin',
    enabled: true,
    locked: false,
    failedLoginAttempts: 0,
    lockedUntil: null,
    createdAt: '2026-10-01T08:00:00Z',
    updatedAt: '2026-10-01T08:00:00Z'
  },
  {
    id: 3,
    username: 'alice',
    role: 'user',
    enabled: true,
    locked: false,
    failedLoginAttempts: 0,
    lockedUntil: null,
    createdAt: '2026-10-02T08:00:00Z',
    updatedAt: '2026-10-02T08:00:00Z'
  },
  {
    id: 4,
    username: 'bob_locked',
    role: 'user',
    enabled: true,
    locked: true,
    failedLoginAttempts: 5,
    lockedUntil: '2027-01-01T00:00:00Z',
    createdAt: '2026-10-03T08:00:00Z',
    updatedAt: '2026-10-03T08:00:00Z'
  },
  {
    id: 5,
    username: 'carol_disabled',
    role: 'user',
    enabled: false,
    locked: false,
    failedLoginAttempts: 0,
    lockedUntil: null,
    createdAt: '2026-10-04T08:00:00Z',
    updatedAt: '2026-10-04T08:00:00Z'
  }
]

const knowledgeBases = [
  {
    id: 1,
    name: 'E2E 知识库',
    description: '用于端到端测试的知识库',
    role: 'OWNER',
    userRetrievable: false,
    createdAt: '2026-10-01T08:00:00Z'
  },
  {
    id: 2,
    name: '共享知识库',
    description: '只读共享的知识库',
    role: 'VIEWER',
    userRetrievable: true,
    createdAt: '2026-10-02T08:00:00Z'
  }
]

const documentsByKb = new Map([
  ['1', [
    {
      id: 11,
      name: '部署手册.pdf',
      fileType: 'pdf',
      status: 'INDEXED',
      chunkCount: 12,
      createdAt: '2026-10-03T08:00:00Z'
    },
    {
      id: 12,
      name: 'FAQ.md',
      fileType: 'md',
      status: 'INDEXED',
      chunkCount: 0,
      createdAt: '2026-10-04T08:00:00Z'
    },
    {
      id: 13,
      name: '旧版说明.txt',
      fileType: 'txt',
      status: 'FAILED',
      chunkCount: 0,
      createdAt: '2026-10-05T08:00:00Z'
    }
  ]],
  ['2', []]
])

const membersByKb = new Map([
  ['1', [
    { userId: 1, username: 'e2e', role: 'OWNER', owner: true },
    { userId: 2, username: 'reader', role: 'VIEWER', owner: false }
  ]]
])

const tasks = new Map()
const retrievalOverrides = new Map()

const mcpServers = [
  {
    serverId: 'web-search',
    custom: false,
    transportType: 'stdio',
    status: 'AVAILABLE',
    enabled: true,
    configured: true,
    available: true,
    command: 'npx',
    args: ['-y', '@modelcontextprotocol/server-web-search'],
    toolNamePrefix: 'web',
    hasApiKey: false,
    headerCount: 0,
    allowedTools: [],
    processStatus: {
      running: true,
      launchConfigured: true,
      pid: 4821,
      exitCode: null,
      workingDirectory: 'D:/tools/mcp',
      launchCommand: ['npx', '-y', '@modelcontextprotocol/server-web-search'],
      recentLogs: ['[info] MCP server started', '[info] 3 tools registered', '[info] ready']
    },
    toolCount: 2,
    errorMessage: '',
    tools: [
      { exposedName: 'web_search', remoteName: 'search', description: '搜索网页并返回摘要与链接。' },
      { exposedName: 'web_fetch', remoteName: 'fetch', description: '抓取指定 URL 的正文内容。' }
    ]
  },
  {
    serverId: 'finance-api',
    custom: true,
    transportType: 'streamable-http',
    status: 'UNAVAILABLE',
    enabled: true,
    configured: false,
    available: false,
    baseUrl: 'http://localhost:3001/mcp',
    hasApiKey: true,
    headerCount: 1,
    allowedTools: ['quote_lookup'],
    processStatus: { running: false, launchConfigured: false, pid: null, exitCode: null },
    toolCount: 0,
    errorMessage: '连接失败：目标服务未启动。',
    tools: []
  }
]

const skillSummaries = [
  {
    name: 'codeagent',
    title: 'Code Agent',
    description: '按语言与严格模式生成代码审查建议。',
    toolName: 'code_review',
    executable: true
  },
  {
    name: 'writer',
    title: '文案助手',
    description: '把要点扩写成结构清晰的中文文案。',
    toolName: '',
    executable: false
  }
]

const skillDetails = {
  codeagent: {
    ...skillSummaries[0],
    sourcePath: 'skills/codeagent/SKILL.md',
    executorType: 'llm_transform',
    content: '# Code Agent\n\n你是一名资深代码审查员。请先识别风险，再给出可执行的修改建议。\n\n## 输出要求\n\n- 先结论，后理由\n- 指出风险等级\n- 给出最小修改方案',
    debugQuestion: '审查这段 Spring Boot 控制器。',
    debugArgumentsJson: '{\n  "language": "java",\n  "strict": true\n}',
    debugArgumentsSchemaJson: JSON.stringify({
      type: 'object',
      properties: {
        language: { type: 'string', title: '语言', enum: ['java', 'python', 'go'] },
        strict: { type: 'boolean', title: '严格模式' },
        maxIssues: { type: 'integer', title: '最多问题数', minimum: 1, maximum: 20 }
      },
      required: ['language']
    })
  },
  writer: {
    ...skillSummaries[1],
    sourcePath: 'skills/writer/SKILL.md',
    executorType: '',
    content: '# 文案助手\n\n把用户给出的要点扩写成三段式文案。',
    debugQuestion: '',
    debugArgumentsJson: '',
    debugArgumentsSchemaJson: ''
  }
}

const promptSummaries = [
  {
    key: 'rag.answer',
    label: 'RAG 回答',
    activeVersion: 2,
    customized: true,
    updatedAt: '2026-10-20T08:00:00Z',
    requiredVariables: ['question', 'context'],
    allowedVariables: ['question', 'context', 'history']
  },
  {
    key: 'query.rewrite',
    label: '查询改写',
    activeVersion: 1,
    customized: false,
    updatedAt: null,
    requiredVariables: ['question'],
    allowedVariables: ['question', 'history']
  }
]

const promptDetails = {
  'rag.answer': {
    ...promptSummaries[0],
    content: '你是知识库助手。基于以下上下文回答问题。\n\n上下文：\n{{context}}\n\n问题：{{question}}',
    defaultContent: '你是知识库助手。基于以下上下文回答问题。\n\n上下文：\n{{context}}\n\n问题：{{question}}',
    versions: [
      { version: 2, status: 'ACTIVE', note: '补充引用格式', createdAt: '2026-10-20T08:00:00Z' },
      { version: 1, status: 'ARCHIVED', note: '初始版本', createdAt: '2026-10-18T08:00:00Z' }
    ]
  },
  'query.rewrite': {
    ...promptSummaries[1],
    content: '把用户问题改写为更利于检索的查询：{{question}}',
    defaultContent: '把用户问题改写为更利于检索的查询：{{question}}',
    versions: []
  }
}

const modelCandidates = [
  {
    id: 1,
    role: 'primary',
    provider: 'minimax',
    model: 'MiniMax-M2.7',
    baseUrl: 'https://api.minimax.example/v1',
    apiKeyMask: 'sk-****9f2a',
    priority: 100,
    enabled: true
  },
  {
    id: 2,
    role: 'utility',
    provider: 'deepseek',
    model: 'deepseek-chat',
    baseUrl: 'https://api.deepseek.example/v1',
    apiKeyMask: '',
    priority: 200,
    enabled: false
  }
]

const modelHealth = {
  source: 'mock',
  items: [
    { id: 1, role: 'primary', provider: 'minimax', model: 'MiniMax-M2.7', enabled: true, circuitState: 'CLOSED' },
    { id: 2, role: 'utility', provider: 'deepseek', model: 'deepseek-chat', enabled: false, circuitState: 'OPEN' }
  ]
}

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

function readRawBody(req) {
  return new Promise((resolve) => {
    const chunks = []
    req.on('data', (chunk) => chunks.push(chunk))
    req.on('end', () => resolve(Buffer.concat(chunks)))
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

function findDocument(docId) {
  for (const list of documentsByKb.values()) {
    const found = list.find((doc) => String(doc.id) === String(docId))
    if (found) return found
  }
  return null
}

function removeDocument(docId) {
  for (const [kbId, list] of documentsByKb.entries()) {
    documentsByKb.set(kbId, list.filter((doc) => String(doc.id) !== String(docId)))
  }
}

async function streamChat(req, res) {
  const body = await readBody(req)
  const sessionId = body.sessionId || 'sess_e2e'
  const primaryKbId = body.kbId ?? (Array.isArray(body.kbIds) && body.kbIds.length ? body.kbIds[0] : null)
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
    { role: 'user', content: question, kbId: primaryKbId, createdAt: new Date().toISOString() },
    {
      role: 'assistant',
      content: answer,
      kbId: primaryKbId,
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

  sseEvent(res, 'start', { sessionId, kbId: primaryKbId, kbIds: body.kbIds || [] })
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

  // ---------- auth ----------
  if (req.method === 'POST' && (path === '/api/auth/login' || path === '/api/auth/register')) {
    const body = await readBody(req)
    const isAdminUser = body.username === 'e2e_admin'
    ok(res, {
      token: isAdminUser ? 'e2e-admin-token' : 'e2e-token',
      userId: isAdminUser ? 2 : 1,
      username: body.username || 'e2e',
      role: isAdminUser ? 'admin' : 'user'
    })
    return
  }
  if (path === '/api/auth/me') {
    const authorization = req.headers.authorization || ''
    if (authorization.includes('e2e-admin-token')) {
      ok(res, { userId: 2, username: 'e2e_admin', role: 'admin' })
    } else {
      ok(res, { userId: 1, username: 'e2e', role: 'user' })
    }
    return
  }
  if (path === '/api/auth/logout' && req.method === 'POST') {
    ok(res, {})
    return
  }

  if (path === '/api/features' && req.method === 'GET') {
    ok(res, featureFlags)
    return
  }
  if (path === '/api/admin/features') {
    if (!(req.headers.authorization || '').includes('e2e-admin-token')) {
      json(res, 403, { code: 'FORBIDDEN', message: '需要管理员权限' })
      return
    }
    if (req.method === 'PUT') {
      const body = await readBody(req)
      featureFlags.agentEnabled = body.agentEnabled === true
      featureFlags.skillsEnabled = featureFlags.agentEnabled && body.skillsEnabled === true
      featureFlags.mcpEnabled = featureFlags.agentEnabled && featureFlags.mcpConfigured && body.mcpEnabled === true
    }
    ok(res, featureFlags)
    return
  }

  // ---------- knowledge bases ----------
  if (path === '/api/kb' && req.method === 'GET') {
    ok(res, knowledgeBases)
    return
  }
  if (path === '/api/kb' && req.method === 'POST') {
    const body = await readBody(req)
    const kb = {
      id: nextKbId++,
      name: body.name || '未命名知识库',
      description: body.description || '',
      role: 'OWNER',
      userRetrievable: false,
      createdAt: new Date().toISOString()
    }
    knowledgeBases.push(kb)
    documentsByKb.set(String(kb.id), [])
    ok(res, kb)
    return
  }

  const kbMemberMatch = path.match(/^\/api\/kb\/([^/]+)\/members(?:\/([^/]+))?$/)
  if (kbMemberMatch) {
    const kbId = kbMemberMatch[1]
    if (req.method === 'GET' && !kbMemberMatch[2]) {
      ok(res, membersByKb.get(kbId) || [])
      return
    }
    if (req.method === 'POST' && !kbMemberMatch[2]) {
      const body = await readBody(req)
      const list = membersByKb.get(kbId) || []
      const member = {
        userId: Date.now(),
        username: body.username,
        role: body.role || 'VIEWER',
        owner: false
      }
      list.push(member)
      membersByKb.set(kbId, list)
      ok(res, member)
      return
    }
    if (req.method === 'DELETE' && kbMemberMatch[2]) {
      const list = membersByKb.get(kbId) || []
      membersByKb.set(kbId, list.filter((member) => String(member.userId) !== String(kbMemberMatch[2])))
      ok(res, {})
      return
    }
  }

  const kbDocsMatch = path.match(/^\/api\/kb\/([^/]+)\/documents$/)
  if (kbDocsMatch && req.method === 'GET') {
    ok(res, documentsByKb.get(kbDocsMatch[1]) || [])
    return
  }

  const kbVisibilityMatch = path.match(/^\/api\/kb\/([^/]+)\/visibility$/)
  if (kbVisibilityMatch && req.method === 'PUT') {
    const body = await readBody(req)
    const kb = knowledgeBases.find((item) => String(item.id) === String(kbVisibilityMatch[1]))
    if (kb) kb.userRetrievable = Boolean(body.userRetrievable)
    ok(res, {})
    return
  }

  const kbMatch = path.match(/^\/api\/kb\/([^/]+)$/)
  if (kbMatch && req.method === 'DELETE') {
    const index = knowledgeBases.findIndex((kb) => String(kb.id) === String(kbMatch[1]))
    if (index >= 0) knowledgeBases.splice(index, 1)
    documentsByKb.delete(kbMatch[1])
    membersByKb.delete(kbMatch[1])
    ok(res, {})
    return
  }

  // ---------- documents ----------
  const uploadMatch = path.match(/^\/api\/kb\/([^/]+)\/documents\/upload$/)
  if (uploadMatch && req.method === 'POST') {
    const raw = await readRawBody(req)
    const text = raw.toString('latin1')
    const nameMatch = text.match(/filename="([^"]+)"/)
    const doc = {
      id: nextDocId++,
      name: nameMatch?.[1] || '上传文档.txt',
      fileType: (nameMatch?.[1] || 'txt').split('.').pop().toLowerCase(),
      status: 'UPLOADED',
      chunkCount: 0,
      createdAt: new Date().toISOString()
    }
    const list = documentsByKb.get(uploadMatch[1]) || []
    list.unshift(doc)
    documentsByKb.set(uploadMatch[1], list)
    ok(res, doc)
    return
  }

  const docIndexMatch = path.match(/^\/api\/documents\/([^/]+)\/index$/)
  if (docIndexMatch && req.method === 'POST') {
    const doc = findDocument(docIndexMatch[1])
    if (!doc) {
      json(res, 404, { code: 'NOT_FOUND', message: 'document not found' })
      return
    }
    const taskId = `task-${doc.id}`
    tasks.set(taskId, {
      status: 'SUCCESS',
      progress: 'INDEXING',
      documentId: doc.id
    })
    doc.status = 'INDEXED'
    doc.chunkCount = doc.chunkCount > 0 ? doc.chunkCount : 3
    ok(res, { id: taskId, status: 'PENDING', progress: 'PENDING' })
    return
  }

  const taskMatch = path.match(/^\/api\/tasks\/([^/]+)$/)
  if (taskMatch && req.method === 'GET') {
    ok(res, tasks.get(taskMatch[1]) || { status: 'FAILED', errorMessage: 'task not found' })
    return
  }

  const docMatch = path.match(/^\/api\/documents\/([^/]+)$/)
  if (docMatch && req.method === 'GET') {
    const doc = findDocument(docMatch[1])
    if (!doc) {
      json(res, 404, { code: 'NOT_FOUND', message: 'document not found' })
      return
    }
    ok(res, {
      ...doc,
      content: doc.fileType === 'pdf'
        ? '这是 PDF 的模拟原文内容。\n\n第二段用于验证换行与滚动。'
        : '这是文档的模拟原文内容。',
      chunks: doc.chunkCount > 0
        ? [
            {
              chunkIndex: 0,
              page: doc.fileType === 'pdf' ? 1 : null,
              section: '第一章',
              paragraphIndex: 1,
              tokenEstimate: 42,
              chunkText: '这是第一段切片，用于验证切片页签。'
            },
            {
              chunkIndex: 1,
              page: doc.fileType === 'pdf' ? 2 : null,
              section: '第二章',
              paragraphIndex: 2,
              tokenEstimate: 36,
              chunkText: '这是第二段切片。'
            }
          ]
        : []
    })
    return
  }

  if (docMatch && req.method === 'DELETE') {
    removeDocument(docMatch[1])
    ok(res, {})
    return
  }

  const docFileMatch = path.match(/^\/api\/documents\/([^/]+)\/file$/)
  if (docFileMatch && req.method === 'GET') {
    json(res, 404, { code: 'NOT_FOUND', message: 'mock pdf file not available' })
    return
  }

  // ---------- chat ----------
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

  // ---------- admin ----------
  if (path === '/api/mcp/servers' && req.method === 'GET') {
    ok(res, {
      enabled: true,
      requestTimeoutMs: 15000,
      toolCacheSeconds: 30,
      serverCount: mcpServers.length,
      enabledServerCount: mcpServers.filter((server) => server.enabled).length,
      availableServerCount: mcpServers.filter((server) => server.available).length,
      totalToolCount: mcpServers.reduce((sum, server) => sum + (server.toolCount || 0), 0),
      servers: mcpServers
    })
    return
  }
  const mcpActionMatch = path.match(/^\/api\/mcp\/servers\/([^/]+)\/(start|stop)$/)
  if (mcpActionMatch && req.method === 'POST') {
    const serverId = decodeURIComponent(mcpActionMatch[1])
    const server = mcpServers.find((item) => item.serverId === serverId)
    if (!server) {
      json(res, 404, { code: 'NOT_FOUND', message: 'server not found' })
      return
    }
    const running = mcpActionMatch[2] === 'start'
    server.processStatus = { ...server.processStatus, running }
    server.status = running ? 'AVAILABLE' : 'STOPPED'
    ok(res, server)
    return
  }
  const mcpServerMatch = path.match(/^\/api\/mcp\/servers\/([^/]+)$/)
  if (mcpServerMatch && (req.method === 'PUT' || req.method === 'DELETE')) {
    const serverId = decodeURIComponent(mcpServerMatch[1])
    const index = mcpServers.findIndex((item) => item.serverId === serverId)
    if (index < 0) {
      json(res, 404, { code: 'NOT_FOUND', message: 'server not found' })
      return
    }
    if (req.method === 'DELETE') {
      mcpServers.splice(index, 1)
      ok(res, {})
      return
    }
    const body = await readBody(req)
    mcpServers[index] = { ...mcpServers[index], ...body, serverId }
    ok(res, mcpServers[index])
    return
  }
  if (path === '/api/mcp/servers' && req.method === 'POST') {
    const body = await readBody(req)
    const server = {
      serverId: body.serverId || `custom-${mcpServers.length + 1}`,
      custom: true,
      transportType: body.transportType || 'stdio',
      status: 'STOPPED',
      enabled: body.enabled !== false,
      configured: true,
      available: false,
      allowedTools: [],
      processStatus: { running: false, launchConfigured: true, recentLogs: [] },
      toolCount: 0,
      tools: [],
      ...body
    }
    mcpServers.push(server)
    ok(res, server)
    return
  }
  if (path === '/api/skills' && req.method === 'GET') {
    ok(res, skillSummaries)
    return
  }
  const skillExecuteMatch = path.match(/^\/api\/skills\/([^/]+)\/execute$/)
  if (skillExecuteMatch && req.method === 'POST') {
    await readBody(req)
    ok(res, {
      summary: 'mock 调试完成',
      output: '这是 E2E 调试输出。',
      trace: [{ step: 'mock', status: 'SUCCESS' }]
    })
    return
  }
  const skillMatch = path.match(/^\/api\/skills\/([^/]+)$/)
  if (skillMatch && req.method === 'GET' && skillMatch[1] !== 'available') {
    const name = decodeURIComponent(skillMatch[1])
    const detail = skillDetails[name]
    if (!detail) {
      json(res, 404, { code: 'NOT_FOUND', message: 'skill not found' })
      return
    }
    ok(res, detail)
    return
  }
  if (path === '/api/admin/prompts' && req.method === 'GET') {
    ok(res, promptSummaries)
    return
  }
  const promptMatch = path.match(/^\/api\/admin\/prompts\/([^/]+)$/)
  if (promptMatch && req.method === 'GET') {
    const key = decodeURIComponent(promptMatch[1])
    if (!promptDetails[key]) {
      json(res, 404, { code: 'NOT_FOUND', message: 'prompt not found' })
      return
    }
    ok(res, promptDetails[key])
    return
  }
  const promptPreviewMatch = path.match(/^\/api\/admin\/prompts\/([^/]+)\/preview$/)
  if (promptPreviewMatch && req.method === 'POST') {
    const body = await readBody(req)
    const content = body.content || ''
    const variables = body.variables || {}
    let rendered = content
    Object.entries(variables).forEach(([key, value]) => {
      rendered = rendered.split(`{{${key}}}`).join(String(value))
    })
    ok(res, { rendered, missingVariables: [] })
    return
  }
  const promptPublishMatch = path.match(/^\/api\/admin\/prompts\/([^/]+)\/versions$/)
  if (promptPublishMatch && req.method === 'POST') {
    const key = decodeURIComponent(promptPublishMatch[1])
    const detail = promptDetails[key]
    if (!detail) {
      json(res, 404, { code: 'NOT_FOUND', message: 'prompt not found' })
      return
    }
    const body = await readBody(req)
    const version = (detail.activeVersion || 0) + 1
    detail.content = body.content || detail.content
    detail.activeVersion = version
    detail.customized = true
    const summary = promptSummaries.find((item) => item.key === key)
    if (summary) {
      summary.activeVersion = version
      summary.customized = true
      summary.updatedAt = new Date().toISOString()
    }
    ok(res, { version })
    return
  }
  if (path === '/api/admin/models/candidates' && req.method === 'GET') {
    ok(res, modelCandidates)
    return
  }
  if (path === '/api/admin/models/candidates' && req.method === 'POST') {
    const body = await readBody(req)
    const candidate = {
      id: Math.max(0, ...modelCandidates.map((item) => item.id)) + 1,
      role: body.role || 'primary',
      provider: body.provider || '',
      model: body.model || '',
      baseUrl: body.baseUrl || '',
      apiKeyMask: body.apiKey ? `sk-****${String(body.apiKey).slice(-4)}` : '',
      priority: Number(body.priority) || 100,
      enabled: body.enabled !== false
    }
    modelCandidates.push(candidate)
    modelHealth.items.push({
      id: candidate.id,
      role: candidate.role,
      provider: candidate.provider,
      model: candidate.model,
      enabled: candidate.enabled,
      circuitState: 'CLOSED'
    })
    ok(res, candidate)
    return
  }
  const modelCandidateMatch = path.match(/^\/api\/admin\/models\/candidates\/([^/]+)$/)
  if (modelCandidateMatch && (req.method === 'PUT' || req.method === 'DELETE')) {
    const id = Number(modelCandidateMatch[1])
    const index = modelCandidates.findIndex((item) => item.id === id)
    if (index < 0) {
      json(res, 404, { code: 'NOT_FOUND', message: 'candidate not found' })
      return
    }
    if (req.method === 'DELETE') {
      modelCandidates.splice(index, 1)
      modelHealth.items = modelHealth.items.filter((item) => item.id !== id)
      ok(res, {})
      return
    }
    const body = await readBody(req)
    const next = {
      ...modelCandidates[index],
      ...body,
      id,
      apiKeyMask: body.apiKey
        ? `sk-****${String(body.apiKey).slice(-4)}`
        : modelCandidates[index].apiKeyMask
    }
    delete next.apiKey
    modelCandidates[index] = next
    ok(res, next)
    return
  }
  if (path === '/api/admin/models/health' && req.method === 'GET') {
    ok(res, modelHealth)
    return
  }
  if (path === '/api/admin/models/reload' && req.method === 'POST') {
    ok(res, {
      source: 'mock',
      primaryCount: modelCandidates.filter((item) => item.role === 'primary').length,
      roleCounts: {
        primary: modelCandidates.filter((item) => item.role === 'primary').length,
        utility: modelCandidates.filter((item) => item.role === 'utility').length,
        judge: modelCandidates.filter((item) => item.role === 'judge').length
      },
      warnings: []
    })
    return
  }
  const pad2 = (value) => String(value).padStart(2, '0')
  const localIso = (date) => `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}T00:00:00`

  if (path === '/api/admin/metrics/overview' && req.method === 'GET') {
    ok(res, {
      runs: 42,
      completed: 38,
      failed: 4,
      successRate: 0.9048,
      inputTokens: 52000,
      outputTokens: 31000,
      costUsd: 0.42,
      avgDurationMs: 840,
      p95DurationMs: 2100,
      positiveFeedback: 30,
      negativeFeedback: 5,
      positiveRate: 0.8571,
      from: url.searchParams.get('from') || '',
      to: url.searchParams.get('to') || ''
    })
    return
  }
  if (path === '/api/admin/metrics/timeseries' && req.method === 'GET') {
    const from = new Date(url.searchParams.get('from') || Date.now())
    const to = new Date(url.searchParams.get('to') || Date.now())
    const cursor = new Date(from)
    cursor.setHours(0, 0, 0, 0)
    const end = new Date(to)
    end.setHours(0, 0, 0, 0)
    const points = []
    let index = 0
    while (cursor <= end && points.length < 120) {
      // 故意缺一天，验证前端按自然日补零
      if (index !== 3) {
        points.push({ bucket: localIso(cursor), value: (index % 7) + 1 })
      }
      cursor.setDate(cursor.getDate() + 1)
      index += 1
    }
    ok(res, points)
    return
  }
  if (path === '/api/me/usage' && req.method === 'GET') {
    ok(res, {
      runs: 12,
      inputTokens: 1200,
      outputTokens: 800,
      costUsd: 0.042,
      avgDurationMs: 850,
      p95DurationMs: 2100,
      from: url.searchParams.get('from') || '',
      to: url.searchParams.get('to') || ''
    })
    return
  }
  if (path === '/api/admin/metrics/negative-feedback' && req.method === 'GET') {
    ok(res, [
      {
        runId: 'run-neg-1',
        rating: -1,
        reasonCodesJson: '["incomplete"]',
        comment: '缺少页码信息',
        question: '生产部署要开放哪些端口？',
        answer: '请检查配置文件。',
        kbId: 1,
        createdAt: '2026-10-20T10:00:00'
      }
    ])
    return
  }
  if (path === '/api/api-keys' && req.method === 'GET') {
    ok(res, apiKeys)
    return
  }
  if (path === '/api/api-keys' && req.method === 'POST') {
    const body = await readBody(req)
    nextApiKeyId += 1
    const rawKey = `rg_live_mock_${nextApiKeyId}_secret`
    const created = {
      id: nextApiKeyId,
      name: body.name || '未命名密钥',
      keyPrefix: rawKey.slice(0, 12),
      scopes: 'chat,retrieval',
      expiresAt: body.expiresAt || null,
      revokedAt: null,
      createdAt: new Date().toISOString(),
      apiKey: rawKey
    }
    apiKeys.unshift({ ...created, lastUsedAt: null })
    ok(res, created)
    return
  }
  const apiKeyMatch = path.match(/^\/api\/api-keys\/([^/]+)$/)
  if (apiKeyMatch && req.method === 'DELETE') {
    const id = Number(apiKeyMatch[1])
    const item = apiKeys.find((entry) => entry.id === id)
    if (!item || item.revokedAt) {
      json(res, 404, { code: 'NOT_FOUND', message: 'api key not found' })
      return
    }
    item.revokedAt = new Date().toISOString()
    ok(res, null)
    return
  }
  if (path === '/api/memory' && req.method === 'GET') {
    ok(res, userMemories)
    return
  }
  const memoryMatch = path.match(/^\/api\/memory\/([^/]+)$/)
  if (memoryMatch && req.method === 'DELETE') {
    const id = Number(memoryMatch[1])
    const idx = userMemories.findIndex((entry) => entry.id === id)
    if (idx < 0) {
      json(res, 404, { code: 'NOT_FOUND', message: 'memory not found' })
      return
    }
    userMemories.splice(idx, 1)
    ok(res, null)
    return
  }
  if (path === '/api/admin/audit' && req.method === 'GET') {
    ok(res, auditLogs)
    return
  }
  if (path === '/api/admin/users' && req.method === 'GET') {
    const query = (url.searchParams.get('query') || '').trim().toLowerCase()
    const limit = Math.max(1, Math.min(Number(url.searchParams.get('limit')) || 50, 200))
    const offset = Math.max(0, Number(url.searchParams.get('offset')) || 0)
    const matched = query
      ? adminUsers.filter((user) => user.username.toLowerCase().includes(query))
      : adminUsers
    ok(res, {
      items: matched.slice(offset, offset + limit),
      total: matched.length,
      limit,
      offset
    })
    return
  }
  const adminUserRoleMatch = path.match(/^\/api\/admin\/users\/(\d+)\/role$/)
  if (adminUserRoleMatch && req.method === 'PATCH') {
    const target = adminUsers.find((user) => user.id === Number(adminUserRoleMatch[1]))
    if (!target) {
      json(res, 404, { code: 'NOT_FOUND', message: '用户不存在' })
      return
    }
    const body = await readBody(req)
    target.role = String(body.role || '').toLowerCase() === 'admin' ? 'admin' : 'user'
    ok(res, target)
    return
  }
  const adminUserStatusMatch = path.match(/^\/api\/admin\/users\/(\d+)\/status$/)
  if (adminUserStatusMatch && req.method === 'PATCH') {
    const target = adminUsers.find((user) => user.id === Number(adminUserStatusMatch[1]))
    if (!target) {
      json(res, 404, { code: 'NOT_FOUND', message: '用户不存在' })
      return
    }
    const body = await readBody(req)
    target.enabled = Boolean(body.enabled)
    ok(res, target)
    return
  }
  const adminUserUnlockMatch = path.match(/^\/api\/admin\/users\/(\d+)\/unlock$/)
  if (adminUserUnlockMatch && req.method === 'POST') {
    const target = adminUsers.find((user) => user.id === Number(adminUserUnlockMatch[1]))
    if (!target) {
      json(res, 404, { code: 'NOT_FOUND', message: '用户不存在' })
      return
    }
    target.locked = false
    target.failedLoginAttempts = 0
    target.lockedUntil = null
    ok(res, target)
    return
  }
  if (path === '/api/retrieval/debug/search' && req.method === 'POST') {
    const body = await readBody(req)
    ok(res, {
      originalQuery: body.question || '',
      effectiveQuery: body.question || '',
      queryRewritten: false,
      reranked: true,
      chunks: [
        {
          docId: 11,
          documentName: '部署手册.pdf',
          chunkIndex: 2,
          score: 0.912,
          rerankScore: 0.945,
          hitReason: '向量高相似 + 关键词命中',
          preview: '生产环境需要开放 8080 与 5432 端口，并配置健康检查。'
        }
      ]
    })
    return
  }

  const retrievalMatch = path.match(/^\/api\/admin\/kb\/([^/]+)\/retrieval-config$/)
  if (retrievalMatch) {
    const kbId = retrievalMatch[1]
    if (req.method === 'GET') {
      ok(res, {
        kbId,
        global: { topK: 4, scoreThreshold: 0.6 },
        overrides: retrievalOverrides.get(kbId) || {}
      })
      return
    }
    if (req.method === 'PUT') {
      const body = await readBody(req)
      const overrides = Object.fromEntries(
        Object.entries(body).filter(([, value]) => value !== null)
      )
      retrievalOverrides.set(kbId, overrides)
      ok(res, { kbId, overrides })
      return
    }
    if (req.method === 'DELETE') {
      retrievalOverrides.delete(kbId)
      ok(res, { kbId, overrides: {} })
      return
    }
  }

  json(res, 404, { code: 'NOT_FOUND', message: `mock route not found: ${req.method} ${path}` })
})

server.listen(PORT, '127.0.0.1', () => {
  console.log(`[e2e mock] listening on http://127.0.0.1:${PORT}`)
})
