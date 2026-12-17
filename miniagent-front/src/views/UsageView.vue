<template>
  <section class="usage-page">
    <AdminPageHeader title="我的用量" description="仅统计你发起的 Agent 运行。">
      <template #actions>
        <Segmented
          :model-value="rangeDays"
          :options="options"
          label="时间范围"
          @update:model-value="setRange"
        />
        <IconButton label="刷新用量数据" :disabled="loading" @click="load">
          <Icon name="refresh" :size="17" />
        </IconButton>
      </template>
    </AdminPageHeader>

    <div class="usage-body" :aria-busy="loading">
      <div v-if="error" class="ui-error-banner" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <Skeleton v-else-if="loading && !data" :rows="8" />

      <template v-else-if="data">
        <section class="usage-summary" aria-label="用量概览">
          <div class="metric-grid">
            <MetricCard label="我的运行" :value="formatNumber(data.runs || 0)" />
            <MetricCard label="Token 用量" :value="formatTokens(totalTokens)" />
            <MetricCard label="估算成本（美元）" :value="formatUsd(data.costUsd)" />
            <MetricCard label="P95 耗时" :value="formatMs(data.p95DurationMs)" />
          </div>
          <p v-if="data.from && data.to" class="usage-range">
            <Icon name="clock" :size="16" />
            <span>统计范围</span>
            <span>{{ formatBucket(data.from) }} 至 {{ formatBucket(data.to) }}</span>
          </p>
        </section>

        <div v-if="data.runs" class="usage-panels">
          <section class="usage-panel">
            <h2>Token 分布</h2>
            <div v-if="totalTokens" class="token-breakdown">
              <div class="token-ring" :style="{ '--input-share': `${inputTokens / totalTokens * 100}%` }">
                <span>单次平均</span>
                <strong>{{ formatTokens(Math.round(totalTokens / data.runs)) }}</strong>
              </div>
              <dl class="token-legend">
                <div class="token-row">
                  <dt>输入</dt>
                  <dd>{{ formatNumber(inputTokens) }} <span>{{ percent(inputTokens / totalTokens) }}</span></dd>
                </div>
                <div class="token-row token-row--output">
                  <dt>输出</dt>
                  <dd>{{ formatNumber(outputTokens) }} <span>{{ percent(outputTokens / totalTokens) }}</span></dd>
                </div>
                <div class="token-total">
                  <dt>合计</dt>
                  <dd>{{ formatNumber(totalTokens) }}</dd>
                </div>
              </dl>
            </div>
            <p v-else class="chart-empty">该时段的运行尚未记录 Token 消耗。</p>
          </section>

          <section class="usage-panel">
            <h2>运行耗时</h2>
            <template v-if="maxDuration">
              <dl class="timing-bars">
                <div v-for="item in timings" :key="item.label" class="timing-row">
                  <dt>{{ item.label }}</dt>
                  <dd :title="`${formatNumber(item.value)} ms`">{{ formatMs(item.value) }}</dd>
                  <dd class="timing-track" aria-hidden="true">
                    <span :style="{ width: `${item.value / maxDuration * 100}%` }"></span>
                  </dd>
                </div>
              </dl>
              <p class="usage-note">P95 表示约 95% 的运行耗时在该值以内。</p>
            </template>
            <p v-else class="chart-empty">该时段的运行尚未记录耗时。</p>
          </section>
        </div>

        <EmptyState v-else title="当前时间范围内还没有运行记录" description="选择更长的时间范围，或在对话中使用 Agent。">
          <template #icon><Icon name="chart" :size="23" /></template>
          <template #action><router-link class="chat-link" to="/">前往对话</router-link></template>
        </EmptyState>

        <p v-if="data.runs && !Number(data.costUsd)" class="usage-note">
          未配置模型单价时，估算成本显示为 0 美元。
        </p>
      </template>
    </div>
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { metricsApi } from '@/api'
import { useUsageRange } from '@/composables/useUsageRange'
import { formatNumber } from '@/utils/format'
import { formatBucket, formatMs, formatTokens, percent } from '@/utils/metricsFormat'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Button from '@/ui/Button.vue'
import Icon from '@/ui/Icon.vue'
import IconButton from '@/ui/IconButton.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'
import MetricCard from '@/ui/MetricCard.vue'

const { options, rangeDays, loading, error, data, load, setRange } = useUsageRange(
  async ({ from, to }) => {
    const response = await metricsApi.myUsage({ from, to })
    return response.data || {}
  },
  { errorMessage: '加载我的用量失败' }
)

const inputTokens = computed(() => Number(data.value?.inputTokens) || 0)
const outputTokens = computed(() => Number(data.value?.outputTokens) || 0)
const totalTokens = computed(() => inputTokens.value + outputTokens.value)
const timings = computed(() => [
  { label: '平均耗时', value: Number(data.value?.avgDurationMs) || 0 },
  { label: 'P95 耗时', value: Number(data.value?.p95DurationMs) || 0 }
])
const maxDuration = computed(() => Math.max(...timings.value.map((item) => item.value)))

function formatUsd(value) {
  const amount = Number(value) || 0
  if (amount > 0 && amount < 0.000001) return '< 0.000001'
  return amount.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 6 })
}
</script>

<style scoped>
.usage-page {
  container: usage / inline-size;
  height: 100%;
  overflow-y: auto;
  background: var(--surface-1);
  font-variant-numeric: tabular-nums;
}

.usage-page :deep(.page-header),
.usage-body {
  width: min(100%, 1200px);
  margin: 0 auto;
  padding-inline: clamp(20px, 3vw, 44px);
}

.usage-page :deep(.page-header) {
  align-items: center;
  padding-block: 36px 30px;
  border: 0;
}

.usage-page :deep(.page-header__title) {
  font-size: var(--text-title);
}

.usage-page :deep(.page-header__desc) {
  font-size: var(--text-base);
}

.usage-page :deep(.page-header__actions) {
  padding-top: 0;
  gap: 10px;
}

.usage-page :deep(.ui-icon-btn) {
  border-color: var(--stroke-default);
  width: 34px;
  height: 34px;
}

.usage-body {
  display: grid;
  gap: 24px;
  padding-bottom: 40px;
}

.usage-summary {
  padding-inline: clamp(16px, 2.5cqi, 30px);
  background: var(--surface-2);
  border-radius: var(--radius-xl);
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  padding-block: 28px;
}

.metric-grid :deep(.ui-metric-card) {
  min-height: 0;
  padding: 0 clamp(12px, 2.4cqi, 28px);
  gap: 10px;
  border: 0;
  border-left: 1px solid var(--stroke-default);
  background: transparent;
}

.metric-grid :deep(.ui-metric-card:first-child) {
  padding-left: 0;
  border-left: 0;
}

.metric-grid :deep(.ui-metric-card__label) {
  color: var(--content-secondary);
  font-size: var(--text-base);
  letter-spacing: normal;
}

.metric-grid :deep(.ui-metric-card__value) {
  color: var(--content-primary);
  font: var(--weight-semibold) clamp(22px, 3.15cqi, 34px)/1.15 var(--font-sans);
  letter-spacing: -0.03em;
  overflow-wrap: anywhere;
}

.usage-range {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 8px;
  padding-block: 13px;
  border-top: 1px solid var(--stroke-subtle);
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.usage-panels {
  display: grid;
  grid-template-columns: minmax(0, 1.16fr) minmax(0, 1fr);
  gap: 20px;
}

.usage-panel {
  padding: clamp(18px, 2.5cqi, 28px);
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-xl);
}

.usage-panel h2 {
  margin-bottom: 22px;
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.token-breakdown {
  --output: color-mix(in srgb, var(--accent) 35%, var(--surface-sunken));
  display: flex;
  gap: clamp(20px, 3cqi, 40px);
  align-items: center;
}

.token-ring {
  position: relative;
  display: flex;
  flex: none;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  width: clamp(124px, 15cqi, 160px);
  aspect-ratio: 1;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.token-ring::before {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 50%;
  background: conic-gradient(var(--accent) var(--input-share), var(--output) 0);
  mask: radial-gradient(closest-side, transparent 77%, black 78%);
  pointer-events: none;
}

.token-ring strong {
  max-width: 74%;
  color: var(--content-primary);
  font-size: var(--text-xl);
  overflow-wrap: anywhere;
  text-align: center;
  font-weight: var(--weight-semibold);
}

.usage-panel dl,
.usage-panel dd {
  margin: 0;
}

.token-legend {
  flex: 1;
  min-width: 0;
}

.token-row,
.token-total,
.timing-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: var(--text-md);
}

.token-row,
.token-total {
  padding-block: 9px;
}

.token-total {
  border-top: 1px solid var(--stroke-subtle);
  margin-top: 5px;
  padding-right: 58px;
}

.token-row dt::before {
  content: '';
  display: inline-block;
  width: 9px;
  height: 9px;
  margin-right: 8px;
  background: var(--accent);
  border-radius: 3px;
}

.token-row--output dt::before {
  background: var(--output);
}

.usage-panel dt {
  color: var(--content-secondary);
}

.usage-panel dd {
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.token-row dd span {
  display: inline-block;
  width: 54px;
  text-align: right;
  font-size: var(--text-sm);
  font-weight: var(--weight-normal);
  color: var(--content-muted);
}

.timing-bars {
  display: grid;
  gap: 24px;
  padding-bottom: 22px;
}

.timing-track {
  flex: 0 0 100%;
  height: 9px;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
}

.timing-track span {
  display: block;
  height: 100%;
  background: var(--accent);
  border-radius: inherit;
  transition: width var(--dur-drawer) var(--ease-standard);
}

.usage-note,
.chart-empty {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.chat-link {
  font-size: var(--text-md);
  color: var(--accent);
}

.chat-link:hover {
  text-decoration: underline;
}

@container usage (max-width: 860px) {
  .usage-panels {
    grid-template-columns: minmax(0, 1fr);
  }

  .token-breakdown {
    gap: 6cqi;
  }
}

@media (max-width: 720px) {
  .usage-page :deep(.page-header),
  .usage-body {
    padding-inline: 16px;
  }

  .usage-page :deep(.page-header) {
    padding-block: 22px;
  }
}

@container usage (max-width: 660px) {
  .usage-page :deep(.page-header__copy) {
    flex-basis: 100%;
  }

  .usage-page :deep(.page-header__actions) {
    width: 100%;
    justify-content: space-between;
  }

  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 24px 0;
    padding-block: 20px;
  }

  .metric-grid :deep(.ui-metric-card:nth-child(odd)) {
    padding-left: 0;
    border-left: 0;
  }

  .usage-body {
    gap: 16px;
  }
}

@container usage (max-width: 380px) {
  .token-breakdown {
    flex-direction: column;
    gap: 10px;
  }

  .token-legend {
    width: 100%;
  }

  .usage-range span:last-child {
    flex-basis: 100%;
  }
}
</style>
