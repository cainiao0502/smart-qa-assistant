/**
 * 聊天消息的纯数据变换：后端历史/SSE 负载 → 前端消息模型。
 *
 * <p>不依赖 Vue/组件实例，便于单测；ChatView 只负责把结果放进响应式状态。</p>
 */

export function normalizeReferences(message) {
  if (Array.isArray(message.references)) {
    return message.references
  }

  if (typeof message.referencesJson === 'string' && message.referencesJson !== 'null') {
    try {
      const parsed = JSON.parse(message.referencesJson)
      return Array.isArray(parsed) ? parsed : []
    } catch {
      return []
    }
  }

  return []
}

export function normalizeToolCalls(message) {
  if (Array.isArray(message.toolCalls)) {
    return message.toolCalls
  }

  if (typeof message.toolCallsJson === 'string' && message.toolCallsJson !== 'null') {
    try {
      const parsed = JSON.parse(message.toolCallsJson)
      return Array.isArray(parsed) ? parsed : []
    } catch {
      return []
    }
  }

  return []
}

export function normalizeAgentSteps(message) {
  return Array.isArray(message.agentSteps) ? message.agentSteps : []
}

export function normalizeAgentPlan(message) {
  return Array.isArray(message.agentPlan) ? message.agentPlan : []
}

export function normalizeCompletedTaskKeys(message) {
  if (Array.isArray(message.completedTaskKeys)) {
    return message.completedTaskKeys.filter((item) => typeof item === 'string' && item)
  }
  return []
}

export function normalizeMessage(message) {
  return {
    kbId: message.kbId ?? null,
    runId: message.runId || '',
    role: String(message.role || '').toLowerCase(),
    content: message.content || '',
    createdAt: message.createdAt || '',
    retrievalConfig: message.retrievalConfig || null,
    references: normalizeReferences(message),
    toolCalls: normalizeToolCalls(message),
    agentPlan: normalizeAgentPlan(message),
    currentActionKey: message.currentActionKey || '',
    completedTaskKeys: normalizeCompletedTaskKeys(message),
    agentSteps: normalizeAgentSteps(message),
    runStatus: message.runStatus || ''
  }
}

export function hasReferenceSource(message) {
  return Array.isArray(message.references) && message.references.length > 0
}

export function hasToolCalls(message) {
  return Array.isArray(message.toolCalls) && message.toolCalls.length > 0
}

export function hasAgentSteps(message) {
  return Array.isArray(message.agentSteps) && message.agentSteps.length > 0
}

export const APPROVAL_STATUS_TEXT = {
  PENDING: '等待你确认',
  SUBMITTING: '正在提交…',
  APPROVED: '已允许执行',
  REJECTED: '已拒绝执行',
  FAILED: '提交失败，可重新点击'
}

export function approvalStatusText(status) {
  return APPROVAL_STATUS_TEXT[status] || ''
}

export function hasApprovalArgs(args) {
  return Boolean(args) && typeof args === 'object' && Object.keys(args).length > 0
}

export function formatApprovalArgs(args) {
  try {
    return JSON.stringify(args || {}, null, 2)
  } catch {
    return String(args || '')
  }
}

export function extractSessionTitle(messageList) {
  const firstUserMessage = messageList.find((item) => item.role === 'user')
  return firstUserMessage?.content?.slice(0, 22) || '未命名会话'
}

export function extractSessionPreview(messageList) {
  const lastMessage = messageList.at(-1)
  return lastMessage?.content?.slice(0, 40) || ''
}

export function createAssistantMessage(kbId) {
  return {
    kbId: kbId ?? null,
    role: 'assistant',
    content: '',
    answerMode: '',
    clarification: null,
    retrievalConfig: null,
    references: [],
    toolCalls: [],
    agentPlan: [],
    currentActionKey: '',
    completedTaskKeys: [],
    agentSteps: [],
    runId: '',
    runStatus: 'RUNNING',
    createdAt: new Date().toISOString(),
    _isNew: true
  }
}

export function shouldRenderMessage(message, streamingMessage) {
  if (!message || !message.role) {
    return false
  }
  if (message.role !== 'assistant') {
    return true
  }
  return Boolean(
    message.content
    || hasReferenceSource(message)
    || hasToolCalls(message)
    || (Array.isArray(message.agentPlan) && message.agentPlan.length > 0)
    || hasAgentSteps(message)
    || message !== streamingMessage
  )
}

export function isStreamingMessage(message, streamingMessage) {
  return Boolean(streamingMessage && message === streamingMessage)
}

function uniqueStrings(list) {
  return [...new Set((list || []).filter((item) => typeof item === 'string' && item))]
}

function uniqueSkippedTasks(list) {
  const seen = new Set()
  return (list || []).filter((item) => {
    if (!item || typeof item !== 'object' || !item.key || seen.has(item.key)) {
      return false
    }
    seen.add(item.key)
    return true
  })
}

function mergeAgentSteps(first, second) {
  const merged = Array.isArray(first) ? [...first] : []
  for (const step of Array.isArray(second) ? second : []) {
    const index = step?.stepIndex === undefined
      ? -1
      : merged.findIndex((item) => item?.stepIndex === step.stepIndex)
    if (index >= 0) {
      merged[index] = { ...merged[index], ...step }
    } else {
      merged.push(step)
    }
  }
  return merged
}

/** 合并同一 run 的相邻助手消息，仅供渲染层使用，不改写原始消息数组。 */
export function mergeAssistantMessages(first, second) {
  const content = [first?.content, second?.content]
    .filter((item) => typeof item === 'string' && item)
    .join('\n\n')

  return {
    ...first,
    ...second,
    kbId: first?.kbId ?? second?.kbId,
    runId: second?.runId || first?.runId || '',
    role: 'assistant',
    content,
    createdAt: first?.createdAt || second?.createdAt || '',
    answerMode: second?.answerMode || first?.answerMode || '',
    clarification: second?.clarification ?? first?.clarification ?? null,
    retrievalConfig: second?.retrievalConfig || first?.retrievalConfig || null,
    references: [...(first?.references || []), ...(second?.references || [])],
    toolCalls: [...(first?.toolCalls || []), ...(second?.toolCalls || [])],
    agentPlan: (second?.agentPlan?.length ? second.agentPlan : first?.agentPlan) || [],
    currentActionKey: second?.currentActionKey || first?.currentActionKey || '',
    completedTaskKeys: uniqueStrings([
      ...(first?.completedTaskKeys || []),
      ...(second?.completedTaskKeys || [])
    ]),
    skippedTaskKeys: uniqueSkippedTasks([
      ...(first?.skippedTaskKeys || []),
      ...(second?.skippedTaskKeys || [])
    ]),
    unresolvedTaskKeys: uniqueStrings([
      ...(first?.unresolvedTaskKeys || []),
      ...(second?.unresolvedTaskKeys || [])
    ]),
    agentSteps: mergeAgentSteps(first?.agentSteps, second?.agentSteps),
    usage: second?.usage || first?.usage || null,
    runStatus: second?.runStatus || first?.runStatus || '',
    _isNew: Boolean(first?._isNew)
  }
}

export function groupMessagesForRender(messageList = [], streamingMessage = null) {
  const groups = []

  messageList.forEach((message, index) => {
    const last = groups[groups.length - 1]
    const canMerge = Boolean(
      message?.role === 'assistant'
      && last?.message?.role === 'assistant'
      && message.runId
      && message.runId === last.message.runId
      && !message.approval
      && !last.message.approval
      && message.answerMode !== 'clarify'
      && last.message.answerMode !== 'clarify'
      && !last.sourceMessages.includes(streamingMessage)
      && message !== streamingMessage
    )

    if (canMerge) {
      last.message = mergeAssistantMessages(last.message, message)
      last.indices.push(index)
      last.sourceMessages.push(message)
      return
    }

    groups.push({
      message,
      indices: [index],
      sourceMessages: [message]
    })
  })

  return groups
}

export function formatDateTime(value) {
  return new Date(value).toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

/** 按 stepIndex upsert agent step；排序策略由调用方注入（依赖 useExecutionTasks）。 */
export function upsertAgentStep(message, stepPayload, sortAgentSteps) {
  if (!message || !stepPayload || typeof stepPayload !== 'object') {
    return
  }

  const normalizedStep = {
    ...stepPayload,
    stepIndex: stepPayload.stepIndex ?? ((message.agentSteps?.length || 0) + 1)
  }
  const nextSteps = Array.isArray(message.agentSteps) ? [...message.agentSteps] : []
  const existingIndex = nextSteps.findIndex((item) => (item?.stepIndex ?? -1) === normalizedStep.stepIndex)

  if (existingIndex >= 0) {
    nextSteps[existingIndex] = {
      ...nextSteps[existingIndex],
      ...normalizedStep
    }
  } else {
    nextSteps.push(normalizedStep)
  }

  message.agentSteps = sortAgentSteps(nextSteps)
}

/** Agent 计划更新：tasks/currentActionKey/completed/skipped/unresolved 分别覆盖，避免互相污染。 */
export function applyAgentPlan(message, payload) {
  if (!message || !payload || typeof payload !== 'object') {
    return
  }
  if (payload.runId) {
    message.runId = payload.runId
  }
  if (Array.isArray(payload.tasks)) {
    message.agentPlan = payload.tasks
  }
  if (typeof payload.currentActionKey === 'string') {
    message.currentActionKey = payload.currentActionKey
  }
  if (Array.isArray(payload.completedTaskKeys)) {
    message.completedTaskKeys = payload.completedTaskKeys.filter((item) => typeof item === 'string' && item)
  }
  // 跳过 / 未解决分开存：前者是模型的正当取舍（不应显示为未完成），后者才是真欠账
  if (Array.isArray(payload.skippedTaskKeys)) {
    message.skippedTaskKeys = payload.skippedTaskKeys.filter((item) => item && typeof item === 'object' && item.key)
  }
  if (Array.isArray(payload.unresolvedTaskKeys)) {
    message.unresolvedTaskKeys = payload.unresolvedTaskKeys.filter((item) => typeof item === 'string' && item)
  }
}