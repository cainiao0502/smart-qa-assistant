<template>
  <section class="audit-page">
    <AdminPageHeader
      title="审计日志"
      description="查看管理端变更、API Key 操作和工具调用记录。"
    >
      <template #actions>
        <TextField
          v-model="filterQuery"
          class="audit-search"
          placeholder="搜索本页记录"
          clearable
          aria-label="筛选审计日志"
        />
        <SelectMenu
          v-model="limitStr"
          class="audit-limit"
          :options="limitOptions"
          label="每页条数"
        />
        <IconButton label="刷新审计日志" :disabled="loading" @click="load">
          <Icon name="refresh" :size="15" />
        </IconButton>
      </template>
    </AdminPageHeader>

    <div class="audit-body">
      <div v-if="error" class="ui-error-banner" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <DataTable
        v-else
        :columns="columns"
        :rows="filteredRows"
        :loading="loading"
        row-key="id"
        clickable
        @row-click="showEntry"
      >
        <template #cell-createdAt="{ row }">
          <span>{{ formatDate(row.createdAt, { withTime: true }) }}</span>
        </template>

        <template #cell-action="{ row }">
          <div class="audit-action-cell">
            <strong class="mono">{{ row.action || '—' }}</strong>
            <span v-if="row.resourceType || row.resourceId" class="audit-resource">
              {{ row.resourceType || '-' }} · {{ row.resourceId || '-' }}
            </span>
          </div>
        </template>

        <template #cell-resultStatus="{ row }">
          <StatusBadge :label="statusMeta(row.resultStatus).label" :tone="statusMeta(row.resultStatus).tone" />
        </template>

        <template #cell-actorUserId="{ row }">
          <span>{{ row.actorUserId ?? '—' }}</span>
        </template>

        <template #cell-detailJson="{ row }">
          <div class="audit-summary">
            <code class="audit-detail">{{ summarizeDetail(row.detailJson) }}</code>
            <Icon name="chevron-right" :size="16" />
          </div>
        </template>

        <template #empty>
          <EmptyState
            :title="rows.length ? '没有匹配的审计记录' : '暂无审计日志'"
            :description="rows.length ? '换个关键字或翻到下一页看看。' : '管理端配置变更与高风险工具调用后会记录在这里。'"
          />
        </template>
      </DataTable>

      <div class="audit-pager">
        <span class="audit-pager__meta">
          第 {{ pageIndex + 1 }} 页 · 当前展示 {{ filteredRows.length }} / {{ rows.length }} 条
        </span>
        <div class="audit-pager__actions">
          <Button variant="secondary" size="sm" :disabled="loading || offset <= 0" @click="prevPage">
            上一页
          </Button>
          <Button variant="secondary" size="sm" :disabled="loading || rows.length < limit" @click="nextPage">
            下一页
          </Button>
        </div>
      </div>
    </div>

    <Drawer v-model="detailOpen" title="审计详情" width="500px">
      <DescriptionList :items="entryFields" />
      <CodeBlock v-if="activeEntry?.detailJson" class="audit-json" :code="activeEntry.detailJson" language="脱敏摘要" />
    </Drawer>
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { auditApi } from '@/api'
import { formatDate } from '@/utils/format'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Button from '@/ui/Button.vue'
import CodeBlock from '@/ui/CodeBlock.vue'
import DataTable from '@/ui/DataTable.vue'
import DescriptionList from '@/ui/DescriptionList.vue'
import Drawer from '@/ui/Drawer.vue'
import EmptyState from '@/ui/EmptyState.vue'
import Icon from '@/ui/Icon.vue'
import IconButton from '@/ui/IconButton.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import TextField from '@/ui/TextField.vue'

const rows = ref([])
const loading = ref(false)
const error = ref('')
const filterQuery = ref('')
const limitStr = ref('50')
const offset = ref(0)
let lastRequest = 0

const activeEntry = ref(null)
const detailOpen = ref(false)
const entryFields = computed(() => {
  const entry = activeEntry.value
  if (!entry) return []
  return [
    { label: '时间', value: formatDate(entry.createdAt, { withTime: true }) },
    { label: '动作', value: entry.action, mono: true },
    { label: '结果', value: entry.resultStatus },
    { label: '资源类型', value: entry.resourceType },
    { label: '资源 ID', value: entry.resourceId, mono: true },
    { label: '用户 ID', value: entry.actorUserId },
    { label: 'Trace ID', value: entry.traceId, mono: true }
  ]
})

function showEntry(row) {
  activeEntry.value = row
  detailOpen.value = true
}

const limitOptions = [
  { value: '50', label: '50 条/页' },
  { value: '100', label: '100 条/页' },
  { value: '200', label: '200 条/页' }
]

const columns = [
  { key: 'createdAt', label: '时间', width: 156, secondary: true },
  { key: 'action', label: '动作 / 资源', width: 220 },
  { key: 'resultStatus', label: '结果', width: 92 },
  { key: 'actorUserId', label: '用户 ID', width: 88, align: 'right', mono: true, secondary: true },
  { key: 'detailJson', label: '脱敏摘要' }
]

const limit = computed(() => Number(limitStr.value) || 50)
const pageIndex = computed(() => Math.floor(offset.value / limit.value))

const filteredRows = computed(() => {
  const q = filterQuery.value.trim().toLowerCase()
  if (!q) return rows.value
  return rows.value.filter((row) =>
    [row.action, row.resourceType, row.resourceId, row.traceId, row.detailJson]
      .some((field) => String(field || '').toLowerCase().includes(q))
  )
})

function statusMeta(status) {
  const value = String(status || '').toUpperCase()
  if (value === 'SUCCESS' || value === 'APPROVED' || value === 'OK') {
    return { label: value, tone: 'success' }
  }
  if (value === 'DENIED' || value === 'REJECTED' || value === 'BLOCKED') {
    return { label: value, tone: 'warning' }
  }
  if (value === 'FAILED' || value === 'ERROR') {
    return { label: value, tone: 'danger' }
  }
  return { label: value || 'UNKNOWN', tone: 'neutral' }
}

function summarizeDetail(raw) {
  if (!raw || raw === '{}') return '—'
  return raw.length > 140 ? `${raw.slice(0, 140)}…` : raw
}

async function load() {
  const request = ++lastRequest
  loading.value = true
  error.value = ''
  try {
    const response = await auditApi.recent({ limit: limit.value, offset: offset.value })
    if (request === lastRequest) rows.value = response.data || []
  } catch (loadError) {
    if (request === lastRequest) error.value = loadError.message || '加载审计日志失败'
  } finally {
    if (request === lastRequest) loading.value = false
  }
}

function prevPage() {
  if (offset.value <= 0) return
  offset.value = Math.max(0, offset.value - limit.value)
  load()
}

function nextPage() {
  if (rows.value.length < limit.value) return
  offset.value += limit.value
  load()
}

watch(limitStr, () => {
  offset.value = 0
  load()
})

onMounted(load)
</script>

<style scoped>
.audit-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

.audit-search {
  width: 220px;
}

.audit-limit {
  width: 112px;
}

.audit-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 20px var(--admin-gutter) 32px;
}

.audit-action-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.audit-action-cell strong {
  color: var(--content-primary);
  font-size: var(--text-sm);
}

.audit-resource {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.audit-summary {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  width: 100%;
  color: var(--content-muted);
}

.audit-json {
  margin-top: 20px;
}

.audit-detail {
  color: var(--content-secondary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  word-break: break-all;
}

.audit-pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding-top: 4px;
}

.audit-pager__meta {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.audit-pager__actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

@media (max-width: 720px) {
  .audit-body {
    padding-block: 14px;
  }
}
</style>
