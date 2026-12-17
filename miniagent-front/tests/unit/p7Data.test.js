import { mount } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import { afterEach, describe, expect, it, vi } from 'vitest'
import UsageChart from '@/components/admin/UsageChart.vue'
import FileDrop from '@/ui/FileDrop.vue'
import { useDocumentIndexing } from '@/composables/useDocumentIndexing'
import { useKnowledgeBaseOverview } from '@/composables/useKnowledgeBaseOverview'
import { tokenStore } from '@/utils/auth'
import { localDateKey } from '@/utils/metricsFormat'

const apiMocks = vi.hoisted(() => ({
  kbApi: { list: vi.fn() },
  docApi: { list: vi.fn() },
  taskApi: { get: vi.fn() }
}))

vi.mock('@/api', () => ({
  kbApi: apiMocks.kbApi,
  docApi: apiMocks.docApi,
  taskApi: apiMocks.taskApi
}))

afterEach(() => {
  vi.clearAllMocks()
  vi.useRealTimers()
})

describe('useKnowledgeBaseOverview', () => {
  it('文档规模并发不超过 6，且全部知识库都保留', async () => {
    tokenStore.setUser({ role: 'admin' })
    const kbs = Array.from({ length: 10 }, (_, index) => ({ id: index + 1, name: `KB${index + 1}` }))
    apiMocks.kbApi.list.mockResolvedValue({ data: kbs })
    let inFlight = 0
    let maxInFlight = 0
    apiMocks.docApi.list.mockImplementation(async () => {
      inFlight += 1
      maxInFlight = Math.max(maxInFlight, inFlight)
      await new Promise((resolve) => setTimeout(resolve, 5))
      inFlight -= 1
      return { data: [{ id: 1, chunkCount: 2 }] }
    })

    const overview = useKnowledgeBaseOverview()
    await overview.load()

    expect(overview.knowledgeBases.value).toHaveLength(10)
    expect(maxInFlight).toBeLessThanOrEqual(6)
    expect(maxInFlight).toBeGreaterThan(1)
    expect(overview.error.value).toBe('')
  })

  it('单个知识库规模失败只标记该行', async () => {
    tokenStore.setUser({ role: 'admin' })
    apiMocks.kbApi.list.mockResolvedValue({
      data: [
        { id: 1, name: 'A' },
        { id: 2, name: 'B' }
      ]
    })
    apiMocks.docApi.list.mockImplementation(async (kbId) => {
      if (kbId === 2) throw new Error('boom')
      return { data: [{ id: 1, chunkCount: 3 }] }
    })

    const overview = useKnowledgeBaseOverview()
    await overview.load()

    expect(overview.knowledgeBases.value).toHaveLength(2)
    expect(overview.knowledgeBases.value[0].metricsError).toBeUndefined()
    expect(overview.knowledgeBases.value[1].metricsError).toBe(true)
    expect(overview.error.value).toBe('')
  })
})

describe('useDocumentIndexing', () => {
  it('轮询进度并在成功后回调，卸载后停止', async () => {
    vi.useFakeTimers()
    apiMocks.taskApi.get
      .mockResolvedValueOnce({ data: { status: 'RUNNING', progress: 'PARSING' } })
      .mockResolvedValueOnce({ data: { status: 'SUCCESS', progress: 'INDEXED' } })

    const onComplete = vi.fn()
    let api = null
    const wrapper = mount(defineComponent({
      setup() {
        api = useDocumentIndexing({ onComplete })
        return () => h('div')
      }
    }))

    await api.start(9, 'task-1')
    expect(api.taskProgress.value[9]).toBe('PARSING')

    await vi.advanceTimersByTimeAsync(1500)
    expect(onComplete).toHaveBeenCalledWith(expect.objectContaining({ status: 'SUCCESS' }), 9)
    expect(api.indexingDocId.value).toBeNull()

    wrapper.unmount()
  })

  it('stop 后旧轮询不会继续请求', async () => {
    vi.useFakeTimers()
    apiMocks.taskApi.get.mockResolvedValue({ data: { status: 'RUNNING', progress: 'PARSING' } })

    let api = null
    const wrapper = mount(defineComponent({
      setup() {
        api = useDocumentIndexing()
        return () => h('div')
      }
    }))

    await api.start(3, 'task-3')
    expect(apiMocks.taskApi.get).toHaveBeenCalledTimes(1)
    api.stop()
    await vi.advanceTimersByTimeAsync(5000)
    expect(apiMocks.taskApi.get).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })
})

describe('UsageChart', () => {
  it('稀疏点补零为 N 天柱体，并附带可读数据表', () => {
    const today = localDateKey(new Date())
    const wrapper = mount(UsageChart, {
      props: {
        points: [{ bucket: today, value: 3 }],
        days: 7,
        total: 3,
        title: '每日运行量'
      }
    })

    expect(wrapper.findAll('.usage-chart__column')).toHaveLength(7)
    expect(wrapper.findAll('.usage-chart__label').length).toBeGreaterThan(0)
    expect(wrapper.findAll('tbody tr')).toHaveLength(7)
    expect(wrapper.find('table caption').text()).toContain('共 3 次')
  })
})

describe('FileDrop', () => {
  it('按扩展名拆分有效/无效文件并 emit', async () => {
    const pdf = new File(['pdf'], 'guide.pdf', { type: 'application/pdf' })
    const exe = new File(['exe'], 'bad.exe')
    const wrapper = mount(FileDrop, {
      props: { accept: '.pdf,.md', multiple: true }
    })

    const input = wrapper.find('input[type="file"]')
    Object.defineProperty(input.element, 'files', {
      value: [pdf, exe],
      configurable: true
    })
    await input.trigger('change')

    expect(wrapper.emitted('files')?.[0][0]).toEqual([pdf])
    expect(wrapper.emitted('reject')?.[0][0]).toEqual([exe])
  })

  it('openPicker 触发原生文件选择', () => {
    const wrapper = mount(FileDrop)
    const input = wrapper.find('input[type="file"]').element
    const click = vi.spyOn(input, 'click').mockImplementation(() => {})
    wrapper.vm.openPicker()
    expect(click).toHaveBeenCalledTimes(1)
  })
})
