<template>
  <section class="usage-chart">
    <header class="usage-chart__head">
      <h2>{{ title }}</h2>
      <slot name="actions">
        <span>{{ caption || `${days} 天，共 ${formatValue(total)}` }}</span>
      </slot>
    </header>

    <Skeleton v-if="loading" :rows="6" />
    <div v-else-if="error" class="ui-error-banner" role="alert">
      <span class="ui-error-banner__text">{{ error }}</span>
      <Button size="sm" @click="$emit('retry')">重试</Button>
    </div>

    <div v-else-if="total > 0" class="usage-chart__body">
      <div class="usage-chart__summary" aria-hidden="true">
        <span>{{ activePoint ? formatBucket(activePoint.bucket) : caption || `近 ${days} 天` }}</span>
        <strong>{{ formatValue(activePoint?.value ?? total) }}</strong>
      </div>
      <div class="usage-chart__plot" aria-hidden="true">
        <div class="usage-chart__scale">
          <span v-for="tick in ticks" :key="tick">{{ formatTick(tick) }}</span>
        </div>
        <div class="usage-chart__bars" @pointerleave="activePoint = null">
          <div class="usage-chart__grid">
            <span v-for="tick in ticks" :key="tick"></span>
          </div>
          <div
            v-for="(point, index) in series"
            :key="point.bucket"
            class="usage-chart__column"
            :class="{ 'is-active': activePoint === point }"
            @pointerenter="activePoint = point"
          >
            <div class="usage-chart__fill" :style="{ height: `${100 * point.value / ticks[0]}%` }"></div>
            <span v-if="showLabel(index)" class="usage-chart__label">{{ shortBucket(point.bucket) }}</span>
          </div>
        </div>
      </div>

      <table class="visually-hidden">
        <caption>{{ title }}，共 {{ formatValue(total) }}</caption>
        <thead>
          <tr><th scope="col">日期</th><th scope="col">{{ metricLabel }}</th></tr>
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
      :title="`这段时间暂无${metricLabel}数据`"
      description="试试更长的时间范围。"
    />
  </section>
</template>

<script setup>
import { computed, shallowRef, watch } from 'vue'
import { formatBucket, formatTokens, shortBucket, zeroFillSeries } from '@/utils/metricsFormat'
import Button from '@/ui/Button.vue'
import EmptyState from '@/ui/EmptyState.vue'
import Skeleton from '@/ui/Skeleton.vue'

const props = defineProps({
  points: { type: Array, default: () => [] },
  days: { type: Number, default: 7 },
  endDate: { type: String, default: '' },
  total: { type: Number, default: 0 },
  title: { type: String, default: '每日运行量' },
  caption: { type: String, default: '' },
  metric: { type: String, default: 'runs' },
  metricLabel: { type: String, default: '运行次数' },
  loading: Boolean,
  error: { type: String, default: '' }
})

defineEmits(['retry'])

const activePoint = shallowRef(null)
const series = computed(() => zeroFillSeries(
  props.points,
  props.days,
  props.endDate ? new Date(props.endDate) : new Date()
))

watch(series, () => { activePoint.value = null })

const ticks = computed(() => {
  const max = Math.max(0, ...series.value.map((point) => point.value))
  const step = props.metric === 'cost' && max > 0 ? max / 4 : Math.max(1, Math.ceil(max / 4))
  const count = Math.max(1, Math.ceil(max / step))
  return Array.from({ length: count + 1 }, (_, index) => (count - index) * step)
})

function formatValue(value) {
  if (props.metric === 'cost') return `$${value.toLocaleString('zh-CN', { maximumFractionDigits: 8 })}`
  const count = value.toLocaleString('zh-CN')
  if (props.metric === 'tokens') return `${count} Token`
  return `${count} ${props.metric === 'feedback' ? '条' : '次'}`
}

function formatTick(value) {
  if (props.metric === 'cost') return String(Number(value.toPrecision(3)))
  return formatTokens(value)
}

function showLabel(index) {
  if (props.days <= 7) return true
  const interval = Math.ceil(props.days / 6)
  return (index + Math.floor(interval / 2)) % interval === 0
}
</script>

<style scoped>
.usage-chart {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
  padding: 20px 22px 24px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-1);
  font-variant-numeric: tabular-nums;
  container-type: inline-size;
}

.usage-chart__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.usage-chart__head h2 {
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.usage-chart__head span,
.usage-chart__summary,
.usage-chart__scale,
.usage-chart__label {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.usage-chart__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 24px;
  padding-bottom: 24px;
}

.usage-chart__summary {
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.usage-chart__summary strong {
  color: var(--content-primary);
  font-size: var(--text-md);
}

.usage-chart__plot {
  display: flex;
  flex: 1;
  gap: 12px;
  min-height: clamp(170px, 24vh, 260px);
}

.usage-chart__grid,
.usage-chart__scale {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  text-align: right;
  line-height: 0;
}

.usage-chart__grid {
  position: absolute;
  inset: 0;
}

.usage-chart__grid span {
  border-top: 1px dashed var(--stroke-default);
}

.usage-chart__grid span:last-child {
  border-top-style: solid;
}

.usage-chart__bars {
  display: flex;
  position: relative;
  flex: 1;
  min-width: 0;
}

.usage-chart__column {
  position: relative;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  flex: 1;
  min-width: 0;
}

.usage-chart__fill {
  width: min(66%, 40px);
  border-radius: 5px 5px 0 0;
  background: linear-gradient(var(--accent), color-mix(in srgb, var(--accent) 74%, var(--surface-1)));
  transition: opacity var(--dur-hover) var(--ease-standard);
}

.usage-chart__bars:has(.is-active) .usage-chart__column:not(.is-active) .usage-chart__fill {
  opacity: 0.55;
}

.usage-chart__label {
  position: absolute;
  top: calc(100% + 8px);
  white-space: nowrap;
}

@container (max-width: 340px) {
  .usage-chart__label {
    font-size: var(--text-2xs);
  }

  .usage-chart__head :deep(.ui-segmented__item) {
    padding: 0 8px;
  }
}

@media (max-width: 720px) {
  .usage-chart {
    padding: 16px;
  }
}
</style>
