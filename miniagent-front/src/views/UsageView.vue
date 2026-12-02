<template>
  <section class="usage-page">
    <AdminPageHeader
      title="我的用量"
      description="你在当前时间范围内的运行次数、Token 与成本"
    >
      <template #actions>
        <Segmented
          :model-value="rangeDays"
          :options="options"
          label="时间范围"
          @update:model-value="setRange"
        />
        <IconButton label="刷新用量数据" :disabled="loading" @click="load">
          <Icon name="refresh" :size="15" />
        </IconButton>
      </template>
    </AdminPageHeader>

    <div class="usage-body">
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

        <section v-if="data.runs" class="usage-panel">
          <header class="usage-panel__head">
            <h2>统计范围</h2>
            <span>只统计你本人发起的 Agent 运行</span>
          </header>
          <DescriptionList :items="detailItems" />
          <p class="usage-note">通用对话（不经过 Agent）不计入用量。</p>
        </section>

        <EmptyState
          v-else
          title="当前时间范围内还没有运行记录"
          description="切换更长的时间范围，或先在对话页发起一次 Agent 运行。"
        />
      </template>
    </div>
  </section>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'

import { computed } from 'vue'
import { metricsApi } from '@/api'
import { useUsageRange } from '@/composables/useUsageRange'
import { formatCost, formatMs, formatTokens } from '@/utils/metricsFormat'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'
import MetricCard from '@/ui/MetricCard.vue'
import DescriptionList from '@/ui/DescriptionList.vue'

const { options, rangeDays, loading, error, data, load, setRange } = useUsageRange(
  async ({ from, to }) => {
    const response = await metricsApi.myUsage({ from, to })
    return response.data || {}
  },
  { errorMessage: '加载我的用量失败' }
)

const cards = computed(() => {
  const usage = data.value || {}
  return [
    { key: 'runs', label: '我的运行', value: usage.runs || 0, hint: 'Agent 运行次数', tone: 'neutral' },
    {
      key: 'tokens',
      label: 'Token 用量',
      value: formatTokens((usage.inputTokens || 0) + (usage.outputTokens || 0)),
      hint: '输入 + 输出',
      tone: 'neutral'
    },
    { key: 'cost', label: '估算成本', value: formatCost(usage.costUsd), hint: '未配置单价时为 0', tone: 'neutral' },
    { key: 'p95', label: 'P95 耗时', value: formatMs(usage.p95DurationMs), hint: '长尾耗时', tone: 'neutral' }
  ]
})

const detailItems = computed(() => {
  const usage = data.value || {}
  return [
    { label: '运行次数', value: usage.runs || 0, mono: true },
    { label: '平均耗时', value: formatMs(usage.avgDurationMs), mono: true },
    { label: 'P95 耗时', value: formatMs(usage.p95DurationMs), mono: true },
    { label: '统计范围', value: `${usage.from || '—'} ~ ${usage.to || '—'}`, mono: true }
  ]
})
</script>

<style scoped>
.usage-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

.usage-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  width: 100%;
  padding: 24px 28px 40px;
}


.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 8px 28px;
}

.usage-panel {
  padding: 4px 0 8px;
  border-top: 1px solid var(--stroke-subtle);
}

.usage-panel__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  padding-top: 14px;
  margin-bottom: 4px;
}

.usage-panel__head h2 {
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.usage-panel__head span {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.usage-panel :deep(.ui-desc) {
  border-top: 0;
}

.usage-note {
  margin-top: 12px;
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.55;
}

@media (max-width: 720px) {
  .usage-body {
    padding: 16px 16px 28px;
  }

  .usage-panel__head {
    flex-direction: column;
    align-items: flex-start;
    gap: 2px;
  }
}
</style>