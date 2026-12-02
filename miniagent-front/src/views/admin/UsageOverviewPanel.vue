<template>
  <section class="overview-page">
    <AdminPageHeader
      title="运营概览"
      description="运行量、成功率、成本、延迟与回答反馈"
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

    <div class="overview-body">
      <div v-if="error" class="ui-error-banner" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <Skeleton v-if="loading && !data" :rows="8" />

      <template v-else-if="data">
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
            :points="data.series"
            :days="rangeDays"
            :total="data.overview.runs || 0"
            title="每日运行量"
          />

          <section class="feedback-panel">
            <header class="feedback-panel__head">
              <h2>回答反馈</h2>
              <span>好评率 {{ percent(data.overview.positiveRate) }}</span>
            </header>

            <ProgressBar
              :value="(data.overview.positiveRate || 0) * 100"
              tone="success"
              label="好评率"
              show-value
            />

            <div class="feedback-legend">
              <span>有帮助 {{ data.overview.positiveFeedback || 0 }}</span>
              <span>没帮助 {{ data.overview.negativeFeedback || 0 }}</span>
            </div>

            <DescriptionList :items="feedbackItems" dense />

            <div class="feedback-actions">
              <Button variant="secondary" size="sm" @click="openNegativeDrawer">
                <template #icon>
                  <Icon name="download" :size="14" />
                </template>
                查看 / 导出负反馈样本
              </Button>
            </div>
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
        <span class="negative-eyebrow">汇聚用户踩过的问答，便于下载 JSONL 纳入评估集回流</span>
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
import Icon from '@/ui/Icon.vue'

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
import IconButton from '@/ui/IconButton.vue'
import Segmented from '@/ui/Segmented.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Skeleton from '@/ui/Skeleton.vue'
import MetricCard from '@/ui/MetricCard.vue'
import ProgressBar from '@/ui/ProgressBar.vue'
import DescriptionList from '@/ui/DescriptionList.vue'

const { options, rangeDays, loading, error, data, load, setRange } = useUsageRange(
  async ({ from, to }) => {
    const [overviewResponse, seriesResponse] = await Promise.all([
      metricsApi.overview({ from, to }),
      metricsApi.timeseries({ from, to, metric: 'runs', bucket: 'day' })
    ])
    return {
      overview: overviewResponse.data || {},
      series: (seriesResponse.data || []).map((point) => ({
        bucket: point.bucket,
        value: Number(point.value) || 0
      }))
    }
  },
  { errorMessage: '加载运营概览失败' }
)

const cards = computed(() => {
  const overview = data.value?.overview || {}
  return [
    {
      key: 'runs',
      label: '运行次数',
      value: overview.runs || 0,
      hint: `完成 ${overview.completed || 0} · 失败 ${overview.failed || 0}`,
      tone: 'neutral'
    },
    {
      key: 'success',
      label: '成功率',
      value: percent(overview.successRate),
      hint: '完成 / 全部运行',
      tone: (overview.successRate || 0) >= 0.95 ? 'success' : 'accent'
    },
    {
      key: 'tokens',
      label: 'Token 用量',
      value: formatTokens((overview.inputTokens || 0) + (overview.outputTokens || 0)),
      hint: '输入 + 输出',
      tone: 'neutral'
    },
    {
      key: 'cost',
      label: '估算成本',
      value: formatCost(overview.costUsd),
      hint: '未配置单价时为 0',
      tone: 'neutral'
    }
  ]
})

const toast = useToast()

const negativeOpen = ref(false)
const negativeSinceDays = ref('30')
const negativeRows = ref([])
const negativeLoading = ref(false)
const negativeError = ref('')

const sinceOptions = [
  { value: '7', label: '最近 7 天' },
  { value: '30', label: '最近 30 天' },
  { value: '90', label: '最近 90 天' }
]

const feedbackItems = computed(() => {
  const overview = data.value?.overview || {}
  return [
    { label: '平均耗时', value: formatMs(overview.avgDurationMs), mono: true },
    { label: 'P95 耗时', value: formatMs(overview.p95DurationMs), mono: true },
    { label: '失败运行', value: overview.failed || 0, mono: true }
  ]
})

function buildSinceIso(days) {
  const date = new Date(Date.now() - (Number(days) || 30) * 24 * 60 * 60 * 1000)
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function summarizeAnswer(answer) {
  const text = String(answer || '').trim()
  if (!text) return '（无回答内容）'
  return text.length > 180 ? `${text.slice(0, 180)}…` : text
}

async function loadNegativeFeedback() {
  negativeLoading.value = true
  negativeError.value = ''
  try {
    const response = await metricsApi.negativeFeedback({
      since: buildSinceIso(negativeSinceDays.value),
      limit: 200
    })
    negativeRows.value = response.data || []
  } catch (loadError) {
    negativeError.value = loadError.message || '加载负反馈样本失败'
  } finally {
    negativeLoading.value = false
  }
}

function openNegativeDrawer() {
  negativeOpen.value = true
  loadNegativeFeedback()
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

watch(negativeSinceDays, () => {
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
  gap: 16px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 24px 28px 40px;
}


.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
}

.overview-panels {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(260px, 1fr);
  gap: 12px;
  align-items: start;
}

.feedback-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 18px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
}

.feedback-panel__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.feedback-panel__head h2 {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.feedback-panel__head span {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.feedback-legend {
  display: flex;
  justify-content: space-between;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.feedback-panel :deep(.ui-desc) {
  border-top: 1px solid var(--stroke-subtle);
}

.feedback-actions {
  display: flex;
  justify-content: flex-end;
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

@media (max-width: 1100px) {
  .overview-panels {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .overview-body {
    padding: 12px;
  }
}
</style>