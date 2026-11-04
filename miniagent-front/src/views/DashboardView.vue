<template>
  <section class="dashboard-view">
    <header class="dashboard-header">
      <div class="dashboard-heading">
        <span class="dashboard-kicker">Usage & Quality</span>
        <h1>{{ isAdmin ? '运营看板' : '我的用量' }}</h1>
        <p>{{ isAdmin ? '运行量、成功率、成本、延迟与回答反馈' : '你在当前时间范围内的运行次数、token 与成本' }}</p>
      </div>
      <div class="dashboard-actions">
        <el-tag :type="isAdmin ? 'danger' : 'info'" effect="plain">
          {{ isAdmin ? '管理员视角' : '个人视角' }}
        </el-tag>
        <div class="range-switch">
          <button
            v-for="option in rangeOptions"
            :key="option.days"
            type="button"
            class="range-btn"
            :class="{ active: rangeDays === option.days }"
            @click="selectRange(option.days)"
          >
            {{ option.label }}
          </button>
        </div>
        <el-button size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </header>

    <div v-if="loading" class="dashboard-loading">
      <el-skeleton :rows="8" animated />
    </div>

    <template v-else>
      <div class="metric-grid">
        <article v-for="card in cards" :key="card.key" class="metric-card">
          <span class="metric-label">{{ card.label }}</span>
          <strong class="metric-value">{{ card.value }}</strong>
          <span class="metric-hint">{{ card.hint }}</span>
        </article>
      </div>

      <div v-if="isAdmin" class="dashboard-panels">
        <section class="dashboard-panel">
          <div class="panel-header">
            <h2>每日运行量</h2>
            <small>{{ rangeDays }} 天 · 共 {{ overview.runs || 0 }} 次</small>
          </div>
          <div v-if="runSeries.length" class="bar-chart">
            <div
              v-for="point in runSeries"
              :key="point.bucket"
              class="bar-column"
              :title="`${formatBucket(point.bucket)} · ${point.value} 次`"
            >
              <div class="bar-track">
                <div class="bar-fill" :style="{ height: `${barHeight(point.value)}%` }"></div>
              </div>
              <span class="bar-label">{{ shortBucket(point.bucket) }}</span>
            </div>
          </div>
          <p v-else class="panel-empty">当前时间范围内还没有运行记录。</p>
        </section>

        <section class="dashboard-panel">
          <div class="panel-header">
            <h2>回答反馈</h2>
            <small>好评率 {{ percent(overview.positiveRate) }}</small>
          </div>
          <div class="feedback-track">
            <div class="feedback-fill" :style="{ width: `${(overview.positiveRate || 0) * 100}%` }"></div>
          </div>
          <div class="feedback-legend">
            <span>有帮助 {{ overview.positiveFeedback || 0 }}</span>
            <span>没帮助 {{ overview.negativeFeedback || 0 }}</span>
          </div>
          <dl class="feedback-facts">
            <div><dt>平均耗时</dt><dd>{{ formatMs(overview.avgDurationMs) }}</dd></div>
            <div><dt>P95 耗时</dt><dd>{{ formatMs(overview.p95DurationMs) }}</dd></div>
            <div><dt>失败运行</dt><dd>{{ overview.failed || 0 }}</dd></div>
          </dl>
        </section>
      </div>

      <section v-else class="dashboard-panel personal-panel">
        <div class="panel-header">
          <h2>我的运行</h2>
          <small>{{ usage.from }} ~ {{ usage.to }}</small>
        </div>
        <dl class="feedback-facts">
          <div><dt>运行次数</dt><dd>{{ usage.runs || 0 }}</dd></div>
          <div><dt>平均耗时</dt><dd>{{ formatMs(usage.avgDurationMs) }}</dd></div>
          <div><dt>P95 耗时</dt><dd>{{ formatMs(usage.p95DurationMs) }}</dd></div>
        </dl>
        <p class="panel-note">只统计你本人发起的 Agent 运行；通用对话（不经过 Agent）不计入。</p>
      </section>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { metricsApi } from '@/api'
import { tokenStore } from '@/utils/auth'

const rangeOptions = [
  { days: 7, label: '7 天' },
  { days: 30, label: '30 天' },
  { days: 90, label: '90 天' }
]

const isAdmin = tokenStore.getUser()?.role === 'admin'
const rangeDays = ref(7)
const loading = ref(false)
const overview = ref({})
const usage = ref({})
const runSeries = ref([])

const cards = computed(() => {
  if (isAdmin.value) {
    return [
      { key: 'runs', label: '运行次数', value: overview.value.runs || 0, hint: `完成 ${overview.value.completed || 0} · 失败 ${overview.value.failed || 0}` },
      { key: 'success', label: '成功率', value: percent(overview.value.successRate), hint: '完成 / 全部运行' },
      { key: 'tokens', label: 'Token 用量', value: formatTokens((overview.value.inputTokens || 0) + (overview.value.outputTokens || 0)), hint: '输入 + 输出' },
      { key: 'cost', label: '估算成本', value: formatCost(overview.value.costUsd), hint: '未配置单价时为 0' }
    ]
  }
  return [
    { key: 'runs', label: '我的运行', value: usage.value.runs || 0, hint: 'Agent 运行次数' },
    { key: 'tokens', label: 'Token 用量', value: formatTokens((usage.value.inputTokens || 0) + (usage.value.outputTokens || 0)), hint: '输入 + 输出' },
    { key: 'cost', label: '估算成本', value: formatCost(usage.value.costUsd), hint: '未配置单价时为 0' },
    { key: 'p95', label: 'P95 耗时', value: formatMs(usage.value.p95DurationMs), hint: '长尾耗时' }
  ]
})

const maxSeriesValue = computed(() => Math.max(1, ...runSeries.value.map(point => point.value || 0)))

function selectRange(days) {
  if (rangeDays.value === days) return
  rangeDays.value = days
  load()
}

function rangeParams() {
  const to = new Date()
  const from = new Date(to.getTime() - rangeDays.value * 24 * 60 * 60 * 1000)
  return { from: formatLocalDateTime(from), to: formatLocalDateTime(to) }
}

function formatLocalDateTime(date) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

async function load() {
  loading.value = true
  const params = rangeParams()
  try {
    if (isAdmin.value) {
      const [overviewResponse, seriesResponse] = await Promise.all([
        metricsApi.overview(params),
        metricsApi.timeseries({ ...params, metric: 'runs', bucket: 'day' })
      ])
      overview.value = overviewResponse.data || {}
      runSeries.value = (seriesResponse.data || []).map(point => ({
        bucket: point.bucket,
        value: Number(point.value) || 0
      }))
    } else {
      const response = await metricsApi.myUsage(params)
      usage.value = response.data || {}
    }
  } catch (error) {
    ElMessage.error(error.message || '加载看板失败')
  } finally {
    loading.value = false
  }
}

function barHeight(value) {
  return Math.max(2, Math.round((Number(value) || 0) / maxSeriesValue.value * 100))
}

function shortBucket(bucket) {
  const text = String(bucket || '')
  // 2026-11-01T00:00:00 -> 11-01
  return text.length >= 10 ? text.slice(5, 10) : text
}

function formatBucket(bucket) {
  return String(bucket || '').replace('T', ' ').slice(0, 16)
}

function percent(value) {
  return `${Math.round((Number(value) || 0) * 1000) / 10}%`
}

function formatTokens(value) {
  const number = Number(value) || 0
  if (number >= 1_000_000) return `${(number / 1_000_000).toFixed(2)}M`
  if (number >= 1_000) return `${(number / 1_000).toFixed(1)}K`
  return String(number)
}

function formatCost(value) {
  const number = Number(value)
  if (!Number.isFinite(number) || number <= 0) return '0.00'
  return number < 0.01 ? number.toFixed(4) : number.toFixed(2)
}

function formatMs(value) {
  const number = Number(value) || 0
  if (number <= 0) return '-'
  return number >= 1000 ? `${(number / 1000).toFixed(1)}s` : `${Math.round(number)}ms`
}

onMounted(load)
</script>

<style scoped>
.dashboard-view {
  display: flex;
  flex-direction: column;
  gap: 20px;
  height: 100%;
  padding: 28px 32px 40px;
  overflow-y: auto;
}

.dashboard-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
}

.dashboard-kicker {
  font-size: 11px;
  letter-spacing: 0.18em;
  text-transform: uppercase;
  color: var(--text-muted);
}

.dashboard-heading h1 {
  margin: 6px 0 4px;
  font-size: 26px;
  color: var(--text-primary);
}

.dashboard-heading p {
  margin: 0;
  font-size: 13px;
  color: var(--text-secondary);
}

.dashboard-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.range-switch {
  display: inline-flex;
  padding: 3px;
  border-radius: 999px;
  background: rgba(120, 108, 84, 0.08);
}

.range-btn {
  border: none;
  background: transparent;
  padding: 5px 12px;
  border-radius: 999px;
  font-size: 12px;
  color: var(--text-secondary);
  cursor: pointer;
}

.range-btn.active {
  background: #fff;
  color: var(--text-primary);
  box-shadow: 0 1px 4px rgba(60, 50, 30, 0.12);
}

.dashboard-loading {
  padding: 8px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 14px;
}

.metric-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 18px 20px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.86);
  border: 1px solid var(--border-light);
  box-shadow: 0 8px 24px rgba(60, 50, 30, 0.05);
}

.metric-label {
  font-size: 12px;
  color: var(--text-secondary);
}

.metric-value {
  font-size: 28px;
  line-height: 1.1;
  color: var(--text-primary);
}

.metric-hint {
  font-size: 11px;
  color: var(--text-muted);
}

.dashboard-panels {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(0, 1fr);
  gap: 16px;
}

.dashboard-panel {
  padding: 18px 20px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.86);
  border: 1px solid var(--border-light);
}

.panel-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.panel-header h2 {
  margin: 0;
  font-size: 15px;
  color: var(--text-primary);
}

.panel-header small {
  font-size: 11px;
  color: var(--text-muted);
}

.bar-chart {
  display: flex;
  align-items: flex-end;
  gap: 6px;
  height: 180px;
  padding-top: 8px;
}

.bar-column {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  height: 100%;
}

.bar-track {
  display: flex;
  align-items: flex-end;
  width: 100%;
  height: 100%;
  border-radius: 6px;
  background: rgba(120, 108, 84, 0.08);
  overflow: hidden;
}

.bar-fill {
  width: 100%;
  border-radius: 6px 6px 0 0;
  background: linear-gradient(180deg, rgba(166, 61, 42, 0.78), rgba(166, 61, 42, 0.42));
  transition: height 0.3s ease;
}

.bar-label {
  font-size: 9px;
  color: var(--text-muted);
  white-space: nowrap;
}

.feedback-track {
  height: 12px;
  border-radius: 999px;
  background: rgba(120, 108, 84, 0.12);
  overflow: hidden;
}

.feedback-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #4b8b5f, #7fb069);
  transition: width 0.3s ease;
}

.feedback-legend {
  display: flex;
  justify-content: space-between;
  margin-top: 8px;
  font-size: 12px;
  color: var(--text-secondary);
}

.feedback-facts {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin: 18px 0 0;
}

.feedback-facts div {
  padding: 10px 12px;
  border-radius: 12px;
  background: rgba(248, 250, 252, 0.9);
}

.feedback-facts dt {
  font-size: 11px;
  color: var(--text-muted);
}

.feedback-facts dd {
  margin: 4px 0 0;
  font-size: 18px;
  color: var(--text-primary);
}

.panel-empty,
.panel-note {
  font-size: 12px;
  color: var(--text-muted);
}

@media (max-width: 900px) {
  .dashboard-view {
    padding: 20px 16px 32px;
  }

  .dashboard-panels {
    grid-template-columns: 1fr;
  }
}
</style>