import { describe, expect, it } from 'vitest'
import {
  applyAgentPlan,
  approvalStatusText,
  createAssistantMessage,
  extractSessionPreview,
  extractSessionTitle,
  formatApprovalArgs,
  formatDateTime,
  groupMessagesForRender,
  hasAgentSteps,
  hasApprovalArgs,
  hasReferenceSource,
  hasToolCalls,
  isStreamingMessage,
  normalizeMessage,
  shouldRenderMessage,
  upsertAgentStep
} from '@/utils/chatMessage'

describe('normalizeMessage', () => {
  it('解析 JSON 字符串字段并补默认值', () => {
    const normalized = normalizeMessage({
      role: 'ASSISTANT',
      referencesJson: '[{"docId":1}]',
      toolCallsJson: '[{"toolName":"kb_lookup"}]',
      completedTaskKeys: ['a', '', null, 'b']
    })

    expect(normalized.role).toBe('assistant')
    expect(normalized.content).toBe('')
    expect(normalized.references).toEqual([{ docId: 1 }])
    expect(normalized.toolCalls).toEqual([{ toolName: 'kb_lookup' }])
    expect(normalized.completedTaskKeys).toEqual(['a', 'b'])
    expect(normalized.agentPlan).toEqual([])
    expect(normalized.runStatus).toBe('')
  })

  it('非法 JSON / null 字符串降级为空数组', () => {
    const normalized = normalizeMessage({
      role: 'assistant',
      referencesJson: 'not-json',
      toolCallsJson: 'null'
    })
    expect(normalized.references).toEqual([])
    expect(normalized.toolCalls).toEqual([])
  })

  it('已存在的数组字段优先于 JSON 字符串', () => {
    const normalized = normalizeMessage({
      references: [{ docId: 2 }],
      referencesJson: '[{"docId":1}]'
    })
    expect(normalized.references).toEqual([{ docId: 2 }])
  })
})

describe('message predicates', () => {
  it('hasReferenceSource / hasToolCalls / hasAgentSteps', () => {
    expect(hasReferenceSource({ references: [{}] })).toBe(true)
    expect(hasReferenceSource({ references: [] })).toBe(false)
    expect(hasToolCalls({ toolCalls: [{}] })).toBe(true)
    expect(hasAgentSteps({ agentSteps: [{}] })).toBe(true)
  })
})

describe('applyAgentPlan', () => {
  it('分别更新 tasks/currentActionKey/completed/skipped/unresolved', () => {
    const message = { agentPlan: [], completedTaskKeys: [] }
    applyAgentPlan(message, {
      runId: 'r1',
      tasks: [{ key: 't1' }],
      currentActionKey: 't1',
      completedTaskKeys: ['t1', ''],
      skippedTaskKeys: [{ key: 't2' }, null],
      unresolvedTaskKeys: ['t3', null]
    })

    expect(message.runId).toBe('r1')
    expect(message.agentPlan).toEqual([{ key: 't1' }])
    expect(message.currentActionKey).toBe('t1')
    expect(message.completedTaskKeys).toEqual(['t1'])
    expect(message.skippedTaskKeys).toEqual([{ key: 't2' }])
    expect(message.unresolvedTaskKeys).toEqual(['t3'])
  })

  it('非对象负载直接忽略', () => {
    const message = { agentPlan: [] }
    applyAgentPlan(message, null)
    expect(message.agentPlan).toEqual([])
  })
})

describe('approval helpers', () => {
  it('状态文案与参数判断', () => {
    expect(approvalStatusText('PENDING')).toBe('等待你确认')
    expect(approvalStatusText('UNKNOWN')).toBe('')
    expect(hasApprovalArgs({ a: 1 })).toBe(true)
    expect(hasApprovalArgs({})).toBe(false)
    expect(formatApprovalArgs({ a: 1 })).toContain('"a": 1')
  })
})

describe('session helpers', () => {
  it('标题取首条 user 消息前 22 字，预览取最后一条', () => {
    const messages = [
      { role: 'user', content: '这是一个很长很长很长很长很长很长很长很长很长的问题' },
      { role: 'assistant', content: '回答内容' }
    ]
    expect(extractSessionTitle(messages)).toHaveLength(22)
    expect(extractSessionPreview(messages)).toBe('回答内容')
    expect(extractSessionTitle([])).toBe('未命名会话')
  })

  it('createAssistantMessage 绑定 kbId 与初始状态', () => {
    const message = createAssistantMessage(9)
    expect(message.kbId).toBe(9)
    expect(message.role).toBe('assistant')
    expect(message.runStatus).toBe('RUNNING')
    expect(message.references).toEqual([])
  })
})

describe('渲染判定与时间格式', () => {
  it('assistant 空消息在流式占位时不渲染，非流式时渲染', () => {
    const streaming = { role: 'assistant', content: '' }
    expect(shouldRenderMessage(streaming, streaming)).toBe(false)
    expect(shouldRenderMessage(streaming, null)).toBe(true)
    expect(shouldRenderMessage({ role: 'user', content: '' }, null)).toBe(true)
    expect(isStreamingMessage(streaming, streaming)).toBe(true)
    expect(isStreamingMessage(streaming, null)).toBe(false)
  })

  it('formatDateTime 输出月/日/时/分', () => {
    const formatted = formatDateTime('2026-11-04T08:05:00')
    expect(formatted).toMatch(/11/)
    expect(formatted).toMatch(/08:05|8:05/)
  })
})

describe('groupMessagesForRender', () => {
  it('合并同一 run 的相邻助手消息，并合并内容/来源/工具', () => {
    const messages = [
      { role: 'user', content: '问题' },
      {
        role: 'assistant',
        runId: 'r1',
        content: '第一段',
        references: [{ docId: 1 }],
        toolCalls: [{ toolName: 'a' }],
        createdAt: '2026-11-05T00:00:00Z'
      },
      {
        role: 'assistant',
        runId: 'r1',
        content: '第二段',
        references: [{ docId: 2 }],
        toolCalls: [{ toolName: 'b' }],
        createdAt: '2026-11-05T00:00:01Z'
      }
    ]

    const groups = groupMessagesForRender(messages)

    expect(groups).toHaveLength(2)
    expect(groups[1].indices).toEqual([1, 2])
    expect(groups[1].message.content).toBe('第一段\n\n第二段')
    expect(groups[1].message.references).toEqual([{ docId: 1 }, { docId: 2 }])
    expect(groups[1].message.toolCalls).toEqual([{ toolName: 'a' }, { toolName: 'b' }])
  })

  it('不同 run、含审批/澄清或正在流式的消息不合并', () => {
    const streaming = { role: 'assistant', runId: 'r1', content: '流式中' }
    const messages = [
      { role: 'assistant', runId: 'r1', content: 'A' },
      streaming,
      { role: 'assistant', runId: 'r2', content: 'B' },
      { role: 'assistant', runId: 'r2', content: 'C', approval: { approvalId: 'a1' } },
      { role: 'assistant', runId: 'r3', content: 'D', answerMode: 'clarify' },
      { role: 'assistant', runId: 'r3', content: 'E' }
    ]

    const groups = groupMessagesForRender(messages, streaming)

    expect(groups).toHaveLength(6)
    expect(groups[1].message).toBe(streaming)
    expect(groups[3].message.approval).toBeTruthy()
    expect(groups[4].message.answerMode).toBe('clarify')
  })
})

describe('upsertAgentStep', () => {
  it('按 stepIndex 合并同一步骤，排序函数由调用方注入', () => {
    const message = { agentSteps: [{ stepIndex: 1, status: 'RUNNING' }] }
    const sort = (steps) => [...steps].sort((a, b) => a.stepIndex - b.stepIndex)

    upsertAgentStep(message, { stepIndex: 1, status: 'SUCCESS' }, sort)
    expect(message.agentSteps).toEqual([{ stepIndex: 1, status: 'SUCCESS' }])

    upsertAgentStep(message, { status: 'SUCCESS' }, sort)
    expect(message.agentSteps).toHaveLength(2)
    expect(message.agentSteps[1].stepIndex).toBe(2)
  })
})