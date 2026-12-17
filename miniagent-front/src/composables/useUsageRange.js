import { onMounted, onScopeDispose, ref } from 'vue'
import { useToast } from '@/composables/useToast'

const rangeOptions = [
  { days: 7, value: 7, label: '7 天' },
  { days: 30, value: 30, label: '30 天' },
  { days: 90, value: 90, label: '90 天' }
]

function formatLocalDateTime(date) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

export function useUsageRange(loader, { errorMessage = '加载用量数据失败' } = {}) {
  const toast = useToast()
  const rangeDays = ref(7)
  const loading = ref(false)
  const error = ref('')
  const data = ref(null)
  const options = rangeOptions

  let requestId = 0

  function rangeParams(days = rangeDays.value) {
    const to = new Date()
    // 与按天绘制的趋势图一致，统计时包括今天。
    const from = new Date(to)
    from.setDate(to.getDate() - days + 1)
    from.setHours(0, 0, 0, 0)
    return {
      from: formatLocalDateTime(from),
      to: formatLocalDateTime(to)
    }
  }

  async function load() {
    const current = ++requestId
    loading.value = true
    error.value = ''

    try {
      const result = await loader({
        days: rangeDays.value,
        ...rangeParams()
      })
      if (current !== requestId) return
      data.value = result
    } catch (loadError) {
      if (current !== requestId) return
      error.value = loadError.message || errorMessage
      toast.error(error.value)
    } finally {
      if (current === requestId) {
        loading.value = false
      }
    }
  }

  function setRange(days) {
    if (rangeDays.value === days) return
    rangeDays.value = days
    load()
  }

  onMounted(load)
  onScopeDispose(() => {
    requestId += 1
  })

  return {
    options,
    rangeDays,
    loading,
    error,
    data,
    load,
    setRange,
    rangeParams
  }
}
