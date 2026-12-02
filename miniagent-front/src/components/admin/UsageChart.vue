<template>
  <section class="usage-chart">
    <header class="usage-chart__head">
      <h2>{{ title }}</h2>
      <span>{{ caption || `${days} 天 · 共 ${total || 0} 次` }}</span>
    </header>

    <div v-if="total > 0" class="usage-chart__body">
      <div
        class="usage-chart__bars"
        :class="{ 'is-dense': days > 30 }"
        role="img"
        :aria-label="`${title}，共 ${total} 次，按日展示`"
      >
        <div
          v-for="(point, index) in series"
          :key="point.bucket"
          class="usage-chart__column"
          :title="`${formatBucket(point.bucket)} · ${point.value} 次`"
          aria-hidden="true"
        >
          <div class="usage-chart__track">
            <div class="usage-chart__fill" :style="{ height: `${barHeight(point.value)}%` }"></div>
          </div>
          <span v-if="showLabel(index)" class="usage-chart__label">{{ shortBucket(point.bucket) }}</span>
        </div>
      </div>

      <table class="usage-chart__sr">
        <caption>{{ title }}，共 {{ total }} 次</caption>
        <thead>
          <tr><th scope="col">日期</th><th scope="col">运行次数</th></tr>
        </thead>
        <tbody>
          <tr v-for="point in series" :key="`sr-${point.bucket}`">
            <th scope="row">{{ point.bucket }}</th>
            <td>{{ point.value }}</td>
          </tr>
        </tbody>
      </table>
    </div>

    <EmptyState
      v-else
      title="当前时间范围内还没有运行记录"
      description="切换更长的时间范围，或先发起一次对话。"
    />
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { formatBucket, shortBucket, zeroFillSeries } from '@/utils/metricsFormat'
import EmptyState from '@/ui/EmptyState.vue'

const props = defineProps({
  points: { type: Array, default: () => [] },
  days: { type: Number, default: 7 },
  total: { type: Number, default: 0 },
  title: { type: String, default: '每日运行量' },
  caption: { type: String, default: '' }
})

const series = computed(() => zeroFillSeries(props.points, props.days))
const maxValue = computed(() => Math.max(1, ...series.value.map((point) => point.value || 0)))

function barHeight(value) {
  return Math.max(2, Math.round(((Number(value) || 0) / maxValue.value) * 100))
}

function showLabel(index) {
  if (index === series.value.length - 1) return true
  if (props.days <= 7) return true
  if (props.days <= 30) return index % 5 === 0
  return index % 15 === 0
}
</script>

<style scoped>
.usage-chart {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 16px 18px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
}

.usage-chart__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.usage-chart__head h2 {
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.usage-chart__head span {
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.usage-chart__body {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.usage-chart__bars {
  display: flex;
  align-items: flex-end;
  gap: 6px;
  height: 180px;
  padding-top: 6px;
  border-bottom: 1px solid var(--stroke-default);
}

.usage-chart__bars.is-dense {
  gap: 2px;
}

.usage-chart__column {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  flex: 1;
  min-width: 0;
  height: 100%;
}

.usage-chart__track {
  display: flex;
  align-items: flex-end;
  width: 100%;
  height: 100%;
  background: transparent;
  overflow: hidden;
}

.usage-chart__fill {
  width: 100%;
  min-height: 2px;
  border-radius: 2px 2px 0 0;
  background: var(--accent);
  opacity: 0.82;
  transition:
    height var(--dur-pop) var(--ease-standard),
    opacity var(--dur-hover) var(--ease-standard);
}

.usage-chart__column:hover .usage-chart__fill {
  opacity: 1;
}

.usage-chart__label {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.usage-chart__sr {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

@media (prefers-reduced-motion: reduce) {
  .usage-chart__fill {
    transition: none;
  }
}
</style>