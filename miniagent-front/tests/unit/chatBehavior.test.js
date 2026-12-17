import { mount } from '@vue/test-utils'
import { defineComponent, h, ref } from 'vue'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ApprovalCard from '@/components/chat/ApprovalCard.vue'
import ContextDrawer from '@/components/chat/ContextDrawer.vue'
import { useChatFeedback } from '@/composables/useChatFeedback'
import { useChatSession } from '@/composables/useChatSession'
import { useChatStream } from '@/composables/useChatStream'
import { useThinkingTransition } from '@/composables/useThinkingTransition'

const apiMocks = vi.hoisted(() => ({
  chatApi: {
    stream: vi.fn(),
    getMessages: vi.fn(),
    submitFeedback: vi.fn(),
    getFeedback: vi.fn(),
    steerRun: vi.fn(),
    decideApproval: vi.fn()
  },
  kbApi: { list: vi.fn() },
  docApi: { list: vi.fn() },
  skillApi: { listAvailable: vi.fn() }
}))

vi.mock('@/api', () => ({
  chatApi: apiMocks.chatApi,
  kbApi: apiMocks.kbApi,
  docApi: apiMocks.docApi,
  skillApi: apiMocks.skillApi
}))

vi.mock('@/api/sse', () => ({
  consumeStreamResponse: vi.fn(),
  extractResponseError: vi.fn()
}))

afterEach(() => {
  vi.clearAllMocks()
  vi.useRealTimers()
})

function mountThinking() {
  let api = null
  const wrapper = mount(defineComponent({
    setup() {
      api = useThinkingTransition()
      return () => h('div')
    }
  }))
  return { wrapper, api }
}

describe('useThinkingTransition', () => {
  it('reset 取消 200ms 过渡定时器，下一次流可以重新进入 thinking', () => {
    vi.useFakeTimers()
    const { wrapper, api } = mountThinking()

    api.startThinking()
    api.transitionToAnswer()
    api.reset()
    vi.advanceTimersByTime(250)
    expect(api.phase.value).toBe('idle')

    api.startThinking()
    expect(api.phase.value).toBe('thinking')
    api.reset()
    wrapper.unmount()
  })
})

describe('ApprovalCard 倒计时', () => {
  function mountCard(approval) {
    return mount(ApprovalCard, {
      props: { message: { role: 'assistant', approval } }
    })
  }

  it('按 timeoutSeconds 倒计时，归零后按钮禁用', async () => {
    vi.useFakeTimers()
    const wrapper = mountCard({
      approvalId: 'a1',
      status: 'PENDING',
      timeoutSeconds: 2,
      displayName: '写文件'
    })

    expect(wrapper.text()).toContain('剩余 2 秒')
    await vi.advanceTimersByTimeAsync(2500)
    expect(wrapper.text()).toContain('已超时')
    const buttons = wrapper.findAll('button')
    expect(buttons).toHaveLength(2)
    expect(buttons[0].attributes('disabled')).toBeDefined()
    expect(buttons[1].attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })

  it('替换审批时重新计时；FAILED 状态不显示倒计时且按钮可重试', async () => {
    vi.useFakeTimers()
    const wrapper = mountCard({
      approvalId: 'a1',
      status: 'PENDING',
      timeoutSeconds: 1,
      displayName: '写文件'
    })
    await vi.advanceTimersByTimeAsync(1500)
    expect(wrapper.text()).toContain('已超时')

    await wrapper.setProps({
      message: {
        role: 'assistant',
        approval: {
          approvalId: 'a2',
          status: 'PENDING',
          timeoutSeconds: 5,
          displayName: '读文件'
        }
      }
    })
    expect(wrapper.text()).toContain('剩余 5 秒')

    await wrapper.setProps({
      message: {
        role: 'assistant',
        approval: {
          approvalId: 'a2',
          status: 'FAILED',
          timeoutSeconds: 5,
          displayName: '读文件'
        }
      }
    })
    expect(wrapper.text()).not.toContain('剩余 5 秒')
    expect(wrapper.findAll('button')[0].attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })
})

describe('useChatFeedback', () => {
  it('同一 run 在飞期间忽略重复点击', async () => {
    let resolveRequest
    apiMocks.chatApi.submitFeedback.mockReturnValue(new Promise((resolve) => {
      resolveRequest = resolve
    }))

    const feedback = useChatFeedback()
    const message = { runId: 'run-1' }
    const first = feedback.submitFeedback(message, 1)
    const second = feedback.submitFeedback(message, -1)

    expect(apiMocks.chatApi.submitFeedback).toHaveBeenCalledTimes(1)
    resolveRequest({ data: {} })
    await Promise.all([first, second])
    expect(feedback.feedbackByRunId.value['run-1']).toBe(1)
  })
})

describe('useChatSession 历史加载', () => {
  it('invalidate 后慢返回的历史不会覆盖新状态', async () => {
    let resolveHistory
    apiMocks.chatApi.getMessages.mockReturnValue(new Promise((resolve) => {
      resolveHistory = resolve
    }))

    let sessionApi = null
    const wrapper = mount(defineComponent({
      setup() {
        sessionApi = useChatSession({
          route: { query: { session: 's1' } },
          router: {},
          scrollToBottom: async () => {},
          feedback: {
            resetFeedback: vi.fn(),
            loadFeedbackForMessages: vi.fn()
          }
        })
        return () => h('div')
      }
    }))

    const loading = sessionApi.loadSessionMessages('s1')
    sessionApi.invalidateSessionLoad()
    resolveHistory({ data: [{ role: 'user', content: '旧会话' }] })
    await loading

    expect(sessionApi.messages.value).toEqual([])
    expect(sessionApi.isSessionLoading.value).toBe(false)
    wrapper.unmount()
  })
})

describe('useChatStream 发送防重', () => {
  it('连续两次发送只启动一条流', async () => {
    let rejectStream
    apiMocks.chatApi.stream.mockReturnValue(new Promise((resolve, reject) => {
      rejectStream = reject
    }))

    const question = ref('第一问')
    const isLoading = ref(false)
    const messages = ref([])
    const streamingMessage = ref(null)
    const sessionId = ref('s1')
    const streamingEngine = {
      displayedContent: ref(''),
      isStreaming: ref(false),
      appendChunk: vi.fn(),
      flush: vi.fn(),
      reset: vi.fn(),
      start: vi.fn()
    }
    const thinkingTransition = {
      phase: ref('idle'),
      thinkingContent: ref(''),
      showEllipsis: ref(false),
      isTransitioning: ref(false),
      startThinking: vi.fn(),
      appendThinkingChunk: vi.fn(),
      transitionToAnswer: vi.fn(),
      reset: vi.fn()
    }

    const { sendMessage } = useChatStream({
      route: { query: {} },
      router: { replace: vi.fn() },
      question,
      isLoading,
      selectedKbId: ref(null),
      messages,
      sessionId,
      isSendingFirstMessage: ref(false),
      streamingMessage,
      activeRunId: ref(''),
      steeringDraft: ref(''),
      streamingEngine,
      thinkingTransition,
      resetStreamCache: vi.fn(),
      scrollToBottom: async () => {},
      syncSessionSummary: vi.fn(),
      buildChatPayload: () => ({}),
      sortAgentSteps: (steps) => steps
    })

    const first = sendMessage()
    await vi.waitFor(() => {
      expect(apiMocks.chatApi.stream).toHaveBeenCalledTimes(1)
      expect(messages.value).toHaveLength(2)
    })

    question.value = '第二问'
    await sendMessage()
    expect(apiMocks.chatApi.stream).toHaveBeenCalledTimes(1)
    expect(messages.value).toHaveLength(2)

    rejectStream(new DOMException('user-stop', 'AbortError'))
    await first
    expect(isLoading.value).toBe(false)
  })
})

describe('useChatSession & ContextDrawer 多知识库支持', () => {
  it('选择多个知识库时合并加载文档并生成包含 kbIds 的请求体', async () => {
    apiMocks.kbApi.list.mockResolvedValue({
      data: [
        { id: 1, name: '技术手册' },
        { id: 2, name: '运维规范' }
      ]
    })
    apiMocks.docApi.list.mockImplementation(async (kbId) => ({
      data: [{ id: kbId * 100, name: `doc-${kbId}.md`, fileType: 'md' }]
    }))

    let sessionApi = null
    const wrapper = mount(defineComponent({
      setup() {
        sessionApi = useChatSession({
          route: { query: {} },
          router: {},
          scrollToBottom: async () => {},
          feedback: {
            resetFeedback: vi.fn(),
            loadFeedbackForMessages: vi.fn()
          }
        })
        return () => h('div')
      }
    }))

    await sessionApi.fetchKnowledgeBases()
    sessionApi.selectedKbIds.value = [1, 2]
    await vi.waitFor(() => {
      expect(apiMocks.docApi.list).toHaveBeenCalledWith(1)
      expect(apiMocks.docApi.list).toHaveBeenCalledWith(2)
      expect(sessionApi.availableDocuments.value).toHaveLength(2)
    })

    expect(sessionApi.currentKnowledgeBaseName.value).toBe('技术手册 等 2 个库')
    const payload = sessionApi.buildChatPayload('怎么配置？')
    expect(payload.kbId).toBe(1)
    expect(payload.kbIds).toEqual([1, 2])

    // 新文档列表还未返回时，也不能把已移除知识库的文档 ID 带到请求里。
    sessionApi.retrievalOptions.value.documentIds = [100, 200]
    sessionApi.selectedKbIds.value = [2]
    expect(sessionApi.buildChatPayload('继续').documentIds).toEqual([200])
    wrapper.unmount()
  })

  it('ContextDrawer 选择多库时只 emit update:selectedKbIds（不再发单值事件）', async () => {
    const wrapper = mount(ContextDrawer, {
      props: {
        modelValue: true,
        knowledgeBases: [
          { id: 1, name: '库A', role: 'OWNER' },
          { id: 2, name: '库B', role: 'VIEWER' }
        ],
        selectedKbIds: [1],
        retrievalOptions: {
          topK: 4,
          scoreThreshold: 0.6,
          documentIds: [],
          fileTypes: [],
          documentNameKeyword: ''
        },
        availableDocuments: [],
        availableSkills: [],
        selectedSkillNames: [],
        isKnowledgeBaseMode: true
      },
      global: {
        stubs: {
          Drawer: { template: '<div><slot /></div>' },
          SelectMenu: {
            props: ['modelValue', 'label'],
            emits: ['update:modelValue'],
            template: '<button class="mock-select" :data-label="label" @click="$emit(\'update:modelValue\', [1, 2])" />'
          }
        }
      }
    })

    await wrapper.find('.mock-select[data-label="知识库范围"]').trigger('click')
    expect(wrapper.emitted('update:selectedKbIds')?.[0]).toEqual([[1, 2]])
    // 单值事件会把父组件的多选数组改写成 [第一个库]：必须不再发出
    expect(wrapper.emitted('update:selectedKbId')).toBeUndefined()
    wrapper.unmount()
  })
})
