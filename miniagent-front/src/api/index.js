import axios from 'axios'
import { tokenStore } from '@/utils/auth'

const api = axios.create({
  baseURL: '/api',
  timeout: 60000,
})

// Request interceptor: inject Bearer token
api.interceptors.request.use(config => {
  const token = tokenStore.getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

const UNAUTHORIZED_CODES = Object.freeze(['UNAUTHORIZED'])
// 并发请求同时 401 时只跳转一次；否则每次都会打断当前页面
let redirectingToLogin = false

function redirectToLogin() {
  tokenStore.clear()
  if (redirectingToLogin || window.location.pathname === '/login') {
    return
  }
  redirectingToLogin = true
  // 带上当前地址，登录后可回到原页面（含 ?session= 等参数）
  const current = `${window.location.pathname}${window.location.search}`
  window.location.href = `/login?redirect=${encodeURIComponent(current)}`
}

// Response interceptor
api.interceptors.response.use(
  response => {
    const payload = response.data

    if (payload && typeof payload === 'object' && 'code' in payload) {
      if (UNAUTHORIZED_CODES.includes(payload.code)) {
        redirectToLogin()
        return Promise.reject(new Error('未登录，请重新登录'))
      }
      if (payload.code !== 'SUCCESS') {
        return Promise.reject(new Error(payload.message || 'Request failed'))
      }
    }

    return payload
  },
  error => {
    const status = error.response?.status
    const payloadCode = error.response?.data?.code
    if (status === 401 || UNAUTHORIZED_CODES.includes(payloadCode)) {
      redirectToLogin()
    }
    const message = error.response?.data?.message || error.message || 'Request failed'
    return Promise.reject(new Error(message))
  }
)

// Auth APIs
export const authApi = {
  register: (data) => api.post('/auth/register', data),
  login: (data) => api.post('/auth/login', data),
  logout: () => api.post('/auth/logout'),
  me: () => api.get('/auth/me'),
}

export const featureApi = {
  get: () => api.get('/features'),
}

// Knowledge Base APIs
export const kbApi = {
  list: () => api.get('/kb'),
  create: (data) => api.post('/kb', data),
  delete: (kbId) => api.delete(`/kb/${kbId}`),
  // 管理员开关：普通用户是否可以检索该知识库
  updateVisibility: (kbId, userRetrievable) =>
    api.put(`/kb/${kbId}/visibility`, { userRetrievable }),
  // 知识库共享：owner 管理成员，读权限即可查看成员列表
  listMembers: (kbId) => api.get(`/kb/${kbId}/members`),
  addMember: (kbId, data) => api.post(`/kb/${kbId}/members`, data),
  removeMember: (kbId, userId) => api.delete(`/kb/${kbId}/members/${userId}`),
}

export const skillApi = {
  list: () => api.get('/skills'),
  // 对话页用的技能目录：与管理端 list 返回同一份元数据，但服务端对普通用户开放
  // （/api/skills/** 默认 admin-only，/api/skills/available 在白名单里）
  listAvailable: () => api.get('/skills/available'),
  getDetail: (name) => api.get(`/skills/${name}`),
  create: (data) => api.post('/skills', data),
  update: (name, data) => api.put(`/skills/${name}`, data),
  delete: (name) => api.delete(`/skills/${name}`),
  // 技能执行可包含多次 LLM 调用，60s 默认超时不适用
  execute: (name, data) => api.post(`/skills/${name}/execute`, data, { timeout: 600000 }),
  importFile: ({ file, name = '', overwrite = false }) => {
    const formData = new FormData()
    formData.append('file', file)
    if (name) {
      formData.append('name', name)
    }
    formData.append('overwrite', String(overwrite))
    return api.post('/skills/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  },
  reload: () => api.post('/skills/reload'),
}

// Document APIs
export const docApi = {
  list: (kbId) => api.get(`/kb/${kbId}/documents`),
  upload: (kbId, file, config = {}) => {
    const formData = new FormData()
    formData.append('file', file)
    return api.post(`/kb/${kbId}/documents/upload`, formData, {
      ...config,
      // 大文件上传不应被 60s 默认超时打断
      timeout: config.timeout ?? 0,
      headers: {
        'Content-Type': 'multipart/form-data',
        ...(config.headers || {})
      }
    })
  },
  // 查询文档详情，包含原文内容和切片列表
  getDetail: (docId) => api.get(`/documents/${docId}`),
  // 触发文档异步入库，立即返回 { id: taskId, status, progress, ... }
  index: (docId, forceReindex = false) => api.post(`/documents/${docId}/index?forceReindex=${forceReindex}`),
  delete: (docId) => api.delete(`/documents/${docId}`),
}

// 异步入库任务查询 API，前端轮询获取任务状态和进度
export const taskApi = {
  // 按任务 ID 查询状态，返回 { status, progress, errorMessage, ... }
  get: (taskId) => api.get(`/tasks/${taskId}`),
}

// Chat APIs
export const chatApi = {
  chat: (data) => api.post('/chat', data),
  stream: (data, options = {}) => {
    const token = tokenStore.getToken()
    const headers = {
      'Content-Type': 'application/json',
      'Accept': 'text/event-stream'
    }
    if (token) {
      headers['Authorization'] = `Bearer ${token}`
    }
    return fetch('/api/chat/stream', {
      method: 'POST',
      headers,
      body: JSON.stringify(data),
      signal: options.signal
    }).then(res => {
      if (res.status === 401) {
        redirectToLogin()
        throw new Error('未登录，请重新登录')
      }
      return res
    })
  },
  getMessages: (sessionId) => api.get(`/chat/sessions/${sessionId}/messages`),
  getRunDetail: (runId) => api.get(`/chat/runs/${runId}`),
  // 从 checkpoint 继续被中断的运行（仅 run 所有者；返回恢复后的完整回答）
  // 从 checkpoint 继续被中断的运行（同步接口：返回时最终回答已落库）。
  // 一次恢复可能跑满整个 Agent 循环，必须覆盖默认 60s 超时。
  resumeRun: (runId) => api.post(`/chat/runs/${runId}/resume`, null, { timeout: 600000 }),
  // 运行中插话：消息在下一轮 Planner 决策前进入轨迹
  steerRun: (runId, message) => api.post(`/chat/runs/${runId}/steer`, { message }),
  listSessions: () => api.get('/chat/sessions'),
  deleteSession: (sessionId) => api.delete(`/chat/sessions/${sessionId}`),
  // 提交工具审批决定。SSE 是单向的，所以结论必须走独立请求送回服务端。
  decideApproval: (approvalId, approved) => api.post(`/chat/approvals/${approvalId}`, { approved }),
  // 回答反馈（赞/踩 + 原因），按 runId 落库
  submitFeedback: (runId, data) => api.post(`/chat/runs/${runId}/feedback`, data),
  getFeedback: (runId) => api.get(`/chat/runs/${runId}/feedback`),
}

export const metricsApi = {
  // 管理员看板（/api/admin/** 由服务端 admin 校验）
  overview: (params) => api.get('/admin/metrics/overview', { params }),
  timeseries: (params) => api.get('/admin/metrics/timeseries', { params }),
  negativeFeedback: (params) => api.get('/admin/metrics/negative-feedback', { params }),
  // 普通用户自己的用量
  myUsage: (params) => api.get('/me/usage', { params }),
}

export const apiKeyApi = {
  list: () => api.get('/api-keys'),
  create: (data) => api.post('/api-keys', data),
  revoke: (id) => api.delete(`/api-keys/${id}`),
}

export const memoryApi = {
  list: () => api.get('/memory'),
  delete: (memoryId) => api.delete(`/memory/${memoryId}`),
}

export const retrievalDebugApi = {
  search: (data) => api.post('/retrieval/debug/search', data),
}

export const auditApi = {
  recent: (params) => api.get('/admin/audit', { params }),
}

export const userAdminApi = {
  list: (params) => api.get('/admin/users', { params }),
  updateRole: (id, role) => api.patch(`/admin/users/${id}/role`, { role }),
  updateStatus: (id, enabled) => api.patch(`/admin/users/${id}/status`, { enabled }),
  unlock: (id) => api.post(`/admin/users/${id}/unlock`),
}

export const modelAdminApi = {
  list: () => api.get('/admin/models/candidates'),
  create: (data) => api.post('/admin/models/candidates', data),
  update: (id, data) => api.put(`/admin/models/candidates/${id}`, data),
  delete: (id) => api.delete(`/admin/models/candidates/${id}`),
  reload: () => api.post('/admin/models/reload'),
  health: () => api.get('/admin/models/health'),
}

export const kbRetrievalApi = {
  get: (kbId) => api.get(`/admin/kb/${kbId}/retrieval-config`),
  update: (kbId, data) => api.put(`/admin/kb/${kbId}/retrieval-config`, data),
  reset: (kbId) => api.delete(`/admin/kb/${kbId}/retrieval-config`),
}

export const featureAdminApi = {
  get: () => api.get('/admin/features'),
  update: (data) => api.put('/admin/features', data),
}

export const promptAdminApi = {
  list: () => api.get('/admin/prompts'),
  get: (key) => api.get(`/admin/prompts/${encodeURIComponent(key)}`),
  publish: (key, data) => api.post(`/admin/prompts/${encodeURIComponent(key)}/versions`, data),
  activate: (key, version) =>
    api.post(`/admin/prompts/${encodeURIComponent(key)}/versions/${version}/activate`),
  reset: (key) => api.post(`/admin/prompts/${encodeURIComponent(key)}/reset`),
  preview: (key, data) => api.post(`/admin/prompts/${encodeURIComponent(key)}/preview`, data),
}

export const mcpApi = {
  overview: () => api.get('/mcp/servers'),
  create: (data) => api.post('/mcp/servers', data),
  update: (serverId, data) => api.put(`/mcp/servers/${serverId}`, data),
  delete: (serverId) => api.delete(`/mcp/servers/${serverId}`),
  start: (serverId) => api.post(`/mcp/servers/${serverId}/start`),
  stop: (serverId) => api.post(`/mcp/servers/${serverId}/stop`),
}

export default api
