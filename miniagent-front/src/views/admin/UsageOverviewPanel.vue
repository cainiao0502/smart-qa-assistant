<template>
  <section class="overview-page">
    <AdminPageHeader
      title="运营概览"
      :description="dateRange"
    >
      <template #actions>
        <Segmented
          :model-value="rangeDays"
          :options="options"
          label="时间范围"
          @update:model-value="setRange"
        />
        <IconButton label="刷新运营数据" :disabled="loading" @click="load">
          <Icon name="refresh" :size="15" />
        </IconButton>
      </template>
    </AdminPageHeader>

    <div class="overview-body" :aria-busy="loading">
      <div v-if="error" class="ui-error-banner" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <Skeleton v-if="loading && !showOverview" :rows="8" />

      <template v-else-if="showOverview">
        <div class="metric-grid">
          <MetricCard
            v-for="card in cards"
            :key="card.key"
            :label="card.label"
            :value="card.value"
            :hint="card.hint"
            :tone="card.tone"
          />
        </div>

        <div class="overview-panels">
          <UsageChart
            :points="series"
            :days="rangeDays"
            :end-date="data.to"
            :total="totals[metric]"
            :metric="metric"
            :metric-label="metricOptions.find((item) => item.value === metric).label"
            :loading="seriesLoading"
            :error="seriesError"
            title="每日趋势"
            @retry="loadSeries"
          >
            <template #actions>
              <Segmented v-model="metric" :options="metricOptions" label="趋势指标" />
            </template>
          </UsageChart>

          <section class="feedback-panel">
            <header class="feedback-panel__head">
              <h2>回答反馈</h2>
              <span>共 {{ totals.feedback }} 条</span>
            </header>

            <div class="feedback-summary">
              <div class="feedback-ring" :class="{ 'is-empty': !totals.feedback }" :style="{ '--positive': percent(data.positiveRate) }">
                <strong>{{ totals.feedback ? percent(data.positiveRate) : '—' }}</strong>
                <span>好评率</span>
              </div>
              <div class="feedback-legend">
                <span>有帮助 <strong>{{ data.positiveFeedback || 0 }}</strong></span>
                <span>没帮助 <strong>{{ data.negativeFeedback || 0 }}</strong></span>
              </div>
            </div>

            <Button variant="secondary" @click="openNegativeDrawer">
              <template #icon>
                <Icon name="download" :size="16" />
              </template>
              查看与导出负反馈样本
            </Button>
          </section>
        </div>
      </template>
    </div>

    <Drawer
      v-model="negativeOpen"
      title="负反馈样本导出"
      width="620px"
    >
      <template #eyebrow>
        <span class="negative-eyebrow">按时间筛选被标记为「没帮助」的回答，最多导出 200 条。</span>
      </template>

      <div class="negative-body">
        <div class="negative-toolbar">
          <SelectMenu
            v-model="negativeSinceDays"
            class="negative-since"
            :options="sinceOptions"
            label="时间范围"
          />
          <Button
            variant="primary"
            size="sm"
            :disabled="negativeLoading || !negativeRows.length"
            @click="downloadNegativeJsonl"
          >
            <template #icon>
              <Icon name="download" :size="14" />
            </template>
            下载 JSONL（{{ negativeRows.length }}）
          </Button>
        </div>

        <div v-if="negativeError" class="ui-error-banner" role="alert">
          <span class="ui-error-banner__text">{{ negativeError }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="loadNegativeFeedback">重试</Button>
          </div>
        </div>

        <Skeleton v-else-if="negativeLoading" :rows="5" />

        <div v-else-if="negativeRows.length" class="negative-list">
          <article v-for="(item, index) in negativeRows" :key="`${item.runId}-${index}`" class="negative-item">
            <header class="negative-item__head">
              <code class="mono">{{ item.runId }}</code>
              <span v-if="item.kbId">KB #{{ item.kbId }}</span>
              <span class="negative-item__time">{{ formatDate(item.createdAt, { withTime: true }) }}</span>
            </header>
            <p class="negative-item__q"><strong>提问：</strong>{{ item.question || '—' }}</p>
            <p v-if="item.comment" class="negative-item__comment"><strong>备注：</strong>{{ item.comment }}</p>
            <p class="negative-item__a">{{ summarizeAnswer(item.answer) }}</p>
          </article>
        </div>

        <EmptyState
          v-else
          title="近期没有负反馈样本"
          description="所选时间范围内暂无被点踩的回答记录。"
        />
      </div>
    </Drawer>
  </section>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { metricsApi } from '@/api'
import { useToast } from '@/composables/useToast'
import { useUsageRange } from '@/composables/useUsageRange'
import { formatDate } from '@/utils/format'
import { formatCost, formatMs, formatTokens, percent } from '@/utils/metricsFormat'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import UsageChart from '@/components/admin/UsageChart.vue'
import Button from '@/ui/Button.vue'
import Drawer from '@/ui/Drawer.vue'
import EmptyState from '@/ui/EmptyState.vue'
import Icon from '@/ui/Icon.vue'
import IconButton from '@/ui/IconButton.vue'
import Segmented from '@/ui/Segmented.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Skeleton from '@/ui/Skeleton.vue'
import MetricCard from '@/ui/MetricCard.vue'

const { options, rangeDays, loading, error, data, load, setRange, rangeParams } = useUsageRange(
  async ({ days, from, to }) => {
    const response = await metricsApi.overview({ from, to })
    return { ...response.data, from, to, days }
  },
  { errorMessage: '加载运营概览失败' }
)

const showOverview = computed(() => data.value?.days === rangeDays.value)
const dateRange = computed(() => showOverview.value
  ? `${formatDate(data.value.from)} 至 ${formatDate(data.value.to, { withTime: true })}`
  : `最近 ${rangeDays.value} 天`)

const metricOptions = [
  { value: 'runs', label: '运行量' },
  { value: 'tokens', label: 'Token' },
  { value: 'cost', label: '成本' },
  { value: 'feedback', label: '反馈' }
]
const metric = ref('runs')
const totals = computed(() => ({
  runs: data.value.runs || 0,
  tokens: (data.value.inputTokens || 0) + (data.value.outputTokens || 0),
  cost: Number(data.value.costUsd) || 0,
  feedback: (data.value.positiveFeedback || 0) + (data.value.negativeFeedback || 0)
}))

const series = ref([])
const seriesLoading = ref(false)
const seriesError = ref('')
let seriesRequestId = 0

async function loadSeries() {
  const requestId = ++seriesRequestId
  const { from, to } = data.value
  seriesLoading.value = true
  seriesError.value = ''
  try {
    const response = await metricsApi.timeseries({ from, to, metric: metric.value, bucket: 'day' })
    if (requestId === seriesRequestId) series.value = response.data || []
  } catch (reason) {
    if (requestId === seriesRequestId) seriesError.value = reason.message || '加载每日趋势失败'
  } finally {
    if (requestId === seriesRequestId) seriesLoading.value = false
  }
}

watch([data, metric], loadSeries)

const cards = computed(() => {
  const overview = data.value
  return [
    {
      key: 'runs',
      label: '运行次数',
      value: totals.value.runs.toLocaleString('zh-CN'),
      hint: `完成 ${overview.completed || 0} · 失败 ${overview.failed || 0}`,
      tone: 'neutral'
    },
    {
      key: 'success',
      label: '成功率',
      value: totals.value.runs ? percent(overview.successRate) : '—',
      hint: `平均耗时 ${formatMs(overview.avgDurationMs)} · P95 ${formatMs(overview.p95DurationMs)}`,
      tone: 'neutral'
    },
    {
      key: 'tokens',
      label: 'Token 用量',
      value: formatTokens(totals.value.tokens),
      hint: `输入 ${formatTokens(overview.inputTokens)} · 输出 ${formatTokens(overview.outputTokens)}`,
      tone: 'neutral'
    },
    {
      key: 'cost',
      label: '估算成本',
      value: `$${formatCost(totals.value.cost)}`,
      hint: totals.value.cost && totals.value.runs
        ? `平均每次 $${formatCost(totals.value.cost / totals.value.runs)}`
        : '未配置单价时为 0',
      tone: 'neutral'
    }
  ]
})

const toast = useToast()

const negativeOpen = ref(false)
const negativeSinceDays = ref('7')
const negativeRows = ref([])
const negativeLoading = ref(false)
const negativeError = ref('')

const sinceOptions = options.map(({ days, label }) => ({ value: String(days), label: `最近 ${label}` }))
let negativeRequestId = 0

function summarizeAnswer(answer) {
  const text = String(answer || '').trim()
  if (!text) return '（无回答内容）'
  return text.length > 180 ? `${text.slice(0, 180)}…` : text
}

async function loadNegativeFeedback() {
  const requestId = ++negativeRequestId
  negativeLoading.value = true
  negativeError.value = ''
  negativeRows.value = []
  try {
    const response = await metricsApi.negativeFeedback({
      since: rangeParams(Number(negativeSinceDays.value)).from,
      limit: 200
    })
    if (requestId === negativeRequestId) negativeRows.value = response.data || []
  } catch (loadError) {
    if (requestId === negativeRequestId) negativeError.value = loadError.message || '加载负反馈样本失败'
  } finally {
    if (requestId === negativeRequestId) negativeLoading.value = false
  }
}

function openNegativeDrawer() {
  negativeSinceDays.value = String(rangeDays.value)
  negativeOpen.value = true
}

function downloadNegativeJsonl() {
  if (!negativeRows.value.length) return
  const lines = negativeRows.value.map((row) => JSON.stringify(row)).join('\n')
  const blob = new Blob([lines], { type: 'application/x-ndjson;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `negative-feedback-${new Date().toISOString().slice(0, 10)}.jsonl`
  link.click()
  URL.revokeObjectURL(url)
  toast.success(`已导出 ${negativeRows.value.length} 条负反馈样本`)
}

watch([negativeSinceDays, negativeOpen], () => {
  if (negativeOpen.value) {
    loadNegativeFeedback()
  }
})
</script>

<style scoped>
.overview-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

.overview-body {
  display: flex;
  flex-direction: column;
  gap: 28px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 28px var(--admin-gutter) 40px;
  font-variant-numeric: tabular-nums;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  padding-block: 20px;
  border-radius: var(--radius-lg);
  background: var(--surface-2);
}

.metric-grid :deep(.ui-metric-card) {
  gap: 9px;
  padding: 0 clamp(12px, 1.5vw, 28px);
  min-height: 0;
  border-bottom: none;
  overflow-wrap: anywhere;
}

.metric-grid :deep(.ui-metric-card + .ui-metric-card) {
  border-left: 1px solid var(--stroke-default);
}

.metric-grid :deep(.ui-metric-card__label) {
  color: var(--content-secondary);
  letter-spacing: 0;
  font-size: var(--text-base);
}

.metric-grid :deep(.ui-metric-card__value) {
  font-family: var(--font-sans);
  font-weight: var(--weight-semibold);
  font-size: clamp(26px, 2.4vw, 36px);
  letter-spacing: -0.035em;
}

.overview-panels {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(290px, 1fr);
  gap: 20px;
}

.feedback-panel {
  --feedback-negative: color-mix(in srgb, var(--accent) 25%, var(--surface-sunken));
  display: flex;
  flex-direction: column;
  gap: 24px;
  padding: 20px 22px 24px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-1);
}

.feedback-panel__head {
  display: flex;
  align-items: center;
  min-height: 34px;
  justify-content: space-between;
  gap: 12px;
}

.feedback-panel__head h2 {
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.feedback-panel__head span {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.feedback-summary {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 22px;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.feedback-ring {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  width: clamp(122px, 16vh, 160px);
  aspect-ratio: 1;
  border-radius: 50%;
  background:
    radial-gradient(closest-side, var(--surface-1) 79%, transparent 80%),
    conic-gradient(var(--accent) var(--positive), var(--feedback-negative) 0);
}

.feedback-ring.is-empty {
  --feedback-negative: var(--surface-sunken);
}

.feedback-ring strong {
  color: var(--content-primary);
  font-size: var(--text-title);
  line-height: 1.4;
  letter-spacing: -0.025em;
}

.feedback-legend {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px 24px;
}

.feedback-legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.feedback-legend span::before {
  content: '';
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--accent);
}

.feedback-legend span:last-child::before {
  background: var(--feedback-negative);
}

.feedback-legend strong {
  font-size: var(--text-md);
  color: var(--content-primary);
}

.negative-eyebrow {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.negative-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.negative-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.negative-since {
  width: 144px;
}

.negative-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.negative-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.negative-item__head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  overflow-wrap: anywhere;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.negative-item__time {
  margin-left: auto;
}

.negative-item__q,
.negative-item__comment,
.negative-item__a {
  margin: 0;
  color: var(--content-secondary);
  font-size: var(--text-sm);
  line-height: 1.55;
  word-break: break-word;
}

.negative-item__q {
  color: var(--content-primary);
}

@media (max-width: 780px) {
  .overview-panels {
    grid-template-columns: minmax(0, 1fr);
    gap: 16px;
  }

  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 22px 0;
    padding-block: 16px;
  }

  .metric-grid :deep(.ui-metric-card:nth-child(odd)) {
    border-left: none;
  }

  .feedback-panel {
    gap: 16px;
    padding: 16px;
  }

  .feedback-summary {
    flex-direction: row;
  }

  .feedback-legend {
    flex-direction: column;
    align-items: start;
  }

  .overview-body {
    gap: 16px;
    padding-block: 16px 28px;
  }
}

@media (max-width: 410px) {
  .metric-grid :deep(.ui-metric-card__hint) {
    text-wrap: balance;
  }
}
</style>
