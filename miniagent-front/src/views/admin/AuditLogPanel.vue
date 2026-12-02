<template>
  <section class="audit-page">
    <AdminPageHeader
      title="审计日志"
      description="记录管理端变更、API Key 操作与高风险工具调用摘要"
    >
      <template #actions>
        <TextField
          v-model="filterQuery"
          class="audit-search"
          placeholder="筛选动作 / 资源 / Trace ID"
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
        dense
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
          <code class="audit-detail" :title="row.detailJson || ''">{{ summarizeDetail(row.detailJson) }}</code>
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
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { auditApi } from '@/api'
import { formatDate } from '@/utils/format'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Button from '@/ui/Button.vue'
import DataTable from '@/ui/DataTable.vue'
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
  loading.value = true
  error.value = ''
  try {
    const response = await auditApi.recent({ limit: limit.value, offset: offset.value })
    rows.value = response.data || []
  } catch (loadError) {
    error.value = loadError.message || '加载审计日志失败'
  } finally {
    loading.value = false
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
  padding: 20px 28px 36px;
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
  .audit-search {
    width: 160px;
  }

  .audit-body {
    padding: 12px;
  }
}
</style>
