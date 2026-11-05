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
          <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M13.2 6.4A5.4 5.4 0 1 0 13 9.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
            <path d="M13.4 3v3.6H9.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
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
          </section>
        </div>
      </template>
    </div>
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { metricsApi } from '@/api'
import { useUsageRange } from '@/composables/useUsageRange'
import { formatCost, formatMs, formatTokens, percent } from '@/utils/metricsFormat'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import UsageChart from '@/components/admin/UsageChart.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Segmented from '@/ui/Segmented.vue'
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

const feedbackItems = computed(() => {
  const overview = data.value?.overview || {}
  return [
    { label: '平均耗时', value: formatMs(overview.avgDurationMs), mono: true },
    { label: 'P95 耗时', value: formatMs(overview.p95DurationMs), mono: true },
    { label: '失败运行', value: overview.failed || 0, mono: true }
  ]
})
</script>

<style scoped>
.overview-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-2);
}

.overview-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 20px 32px;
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