<template>
  <section class="models-page">
    <AdminPageHeader
      title="模型候选"
      description="配置文本与向量模型，保存后自动重载路由。"
    >
      <template #actions>
        <Button variant="primary" size="sm" @click="openCreate">
          <template #icon>
            <Icon name="plus" :size="13" />
          </template>
          新建候选
        </Button>
        <IconButton label="重新加载路由" :disabled="reloading" @click="doReload">
          <Spinner v-if="reloading" :size="14" />
          <Icon v-else name="refresh" :size="15" />
        </IconButton>
        <IconButton label="刷新健康状态" :disabled="healthRefreshing" @click="refreshHealth">
          <Spinner v-if="healthRefreshing" :size="14" />
          <svg v-else width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M2.5 8h2.2l1.4-3.4L8 11l1.6-4.2L10.8 8h2.7" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </IconButton>
      </template>
    </AdminPageHeader>

    <div class="models-health">
      <StatusBadge
        v-for="stat in roleStats"
        :key="stat.role"
        :label="stat.total ? `${stat.role} · ${stat.healthy}/${stat.total} 健康` : `${stat.role} · 无候选`"
        :tone="stat.tone"
      />
      <span class="models-health__summary">{{ rows.length }} 候选 · {{ enabledCount }} 启用</span>
      <span class="models-health__source">健康来源 {{ healthSource || '—' }}</span>
      <span v-if="degradedProviders.length" class="models-health__warning">
        熔断告警：{{ degradedProviders.join('、') }}
      </span>
      <span v-if="reloadResult" class="models-health__reload">
        <StatusBadge
          :label="`路由已重载 · ${reloadResult.source || '-'}`"
          :tone="reloadResult.warnings?.length ? 'warning' : 'success'"
        />
        <span class="models-health__counts">
          primary {{ reloadResult.primaryCount }}
          <span v-if="reloadResult.embeddingCount !== undefined">
            · embedding={{ reloadResult.embeddingCount }}
          </span>
          <template v-if="reloadResult.roleCounts">
            <span v-for="(count, role) in reloadResult.roleCounts" :key="role">
              · {{ role }}={{ count }}
            </span>
          </template>
        </span>
        <span v-if="reloadResult.warnings?.length" class="models-health__warning">
          {{ reloadResult.warnings.join('；') }}
        </span>
      </span>
    </div>

    <Toolbar>
      <TextField
        v-model="query"
        class="models-search"
        placeholder="搜索提供商 / 模型 / 地址"
        clearable
        aria-label="搜索模型候选"
      />
      <template #end>
        <SelectMenu
          v-model="roleFilter"
          :options="roleFilters"
          label="角色筛选"
          class="models-filter"
        />
        <SelectMenu
          v-model="enabledFilter"
          :options="enabledFilters"
          label="启用状态筛选"
          class="models-filter"
        />
        <span class="models-count">{{ filteredRows.length }} / {{ rows.length }}</span>
      </template>
    </Toolbar>

    <div class="models-body">
      <div v-if="loadError" class="ui-error-banner models-error" role="alert">
        <span class="ui-error-banner__text">{{ loadError }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="loadData">重试</Button>
        </div>
      </div>

      <DataTable
        :columns="columns"
        :rows="filteredRows"
        :loading="loading"
        row-key="id"
        clickable
        @row-click="openEdit"
      >
        <template #cell-role="{ row }">
          <Chip :tone="row.role === 'primary' ? 'accent' : 'neutral'">{{ row.role || '—' }}</Chip>
        </template>

        <template #cell-protocol="{ row }">
          <span class="cell-muted">{{ protocolLabel(row) }}</span>
        </template>

        <template #cell-providerModel="{ row }">
          <div class="model-cell">
            <strong :title="row.provider">{{ row.provider }}</strong>
            <span :title="row.model">{{ row.model }}</span>
          </div>
        </template>

        <template #cell-baseUrl="{ row }">
          <span class="cell-ellipsis" :title="row.baseUrl">{{ row.baseUrl || '—' }}</span>
        </template>

        <template #cell-apiKey="{ row }">
          <span class="cell-muted">{{ row.apiKeyMask || '-' }}</span>
        </template>

        <template #cell-enabled="{ row }">
          <span class="model-enabled-state" :class="{ 'is-on': row.enabled }">
            {{ row.enabled ? '启用' : '停用' }}
          </span>
        </template>

        <template #cell-circuit="{ row }">
          <StatusBadge
            :label="circuitState(row.provider)"
            :tone="circuitTone(row.provider)"
          />
        </template>

        <template #cell-actions="{ row }">
          <KebabMenu
            :items="menuItems"
            label="模型候选操作"
            @select="(key) => handleMenu(key, row)"
          />
        </template>

        <template #empty>
          <EmptyState
            v-if="!loadError"
            :title="rows.length ? '没有匹配的模型候选' : '还没有 DB 模型候选'"
            :description="rows.length
              ? '换个关键词或筛选条件试试。'
              : '没有 DB 候选时会回落到环境变量配置。'"
          >
            <template v-if="rows.length" #action>
              <Button variant="ghost" size="sm" @click="resetFilters">清空筛选</Button>
            </template>
          </EmptyState>
        </template>
      </DataTable>
    </div>

    <Drawer
      v-model="drawerOpen"
      :title="editingId ? '编辑模型候选' : '新增模型候选'"
      width="560px"
    >
      <template #eyebrow>
        <span class="drawer-note">密钥只保存 AES-GCM 密文，列表只展示掩码</span>
      </template>

      <div class="candidate-form">
        <div class="form-grid">
          <div class="form-field">
            <span class="form-label">能力</span>
            <SelectMenu v-model="form.capability" :options="capabilityOptions" label="模型能力" />
          </div>
          <div class="form-field">
            <span class="form-label">协议</span>
            <SelectMenu
              v-model="form.protocol"
              :options="protocolOptions"
              label="模型协议"
              :disabled="form.capability === 'EMBEDDING'"
            />
          </div>
        </div>

        <label class="form-field">
          <span class="form-label">角色</span>
          <SelectMenu v-model="form.role" :options="roleOptions" label="候选角色" />
        </label>

        <div v-if="form.capability === 'EMBEDDING'" class="form-field">
          <span class="form-label">向量维度（必须与 APP_RAG_EMBEDDING_DIM 一致）</span>
          <NumberField
            v-model="form.dimension"
            :min="1"
            :max="65536"
            aria-label="向量维度"
          />
          <small class="form-hint">默认 1024；切换向量模型后需要重建索引才能保证检索一致。</small>
        </div>

        <div class="form-grid">
          <TextField v-model="form.provider" label="Provider" placeholder="例如 minimax" />
          <TextField v-model="form.model" label="Model" placeholder="例如 MiniMax-M2.7" />
        </div>

        <TextField
          v-model="form.baseUrl"
          label="Base URL"
          placeholder="https://api.example.com/v1"
        />

        <TextField
          v-model="form.apiKey"
          :label="editingId ? 'API Key（留空保留原密钥）' : 'API Key'"
          type="password"
          autocomplete="new-password"
          :placeholder="editingId ? '留空则保留当前密钥' : 'sk-...'"
          clearable
        />

        <div v-if="editingId" class="form-mask">
          <span>当前密钥</span>
          <code>{{ editingMask || '未设置' }}</code>
        </div>

        <div v-if="editingId" class="form-clear">
          <div class="form-clear__copy">
            <span>清除当前密钥</span>
          </div>
          <Switch v-model="form.clearApiKey" label="清除当前密钥" />
        </div>
        <p v-if="editingId && form.clearApiKey" class="form-warning">
          保存后将清除当前密钥，该候选在重载时会被跳过。
        </p>

        <div class="form-grid">
          <div class="form-field">
            <span class="form-label">优先级（数字越小越优先）</span>
            <NumberField
              v-model="form.priority"
              :min="1"
              :max="10000"
              aria-label="优先级"
            />
          </div>
          <div class="form-field form-field--switch">
            <span class="form-label">启用</span>
            <div class="form-switch-line">
              <Switch v-model="form.enabled" label="启用候选" />
            </div>
          </div>
        </div>
      </div>

      <template #footer>
        <Button variant="ghost" size="sm" @click="drawerOpen = false">取消</Button>
        <Button variant="primary" size="sm" :loading="saving" @click="save">保存</Button>
      </template>
    </Drawer>
  </section>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'

import { computed, onMounted, reactive, ref, watch } from 'vue'
import { modelAdminApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useToast } from '@/composables/useToast'
import {
  buildCandidatePayload,
  candidateToForm,
  emptyCandidateForm
} from '@/utils/modelCandidate'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Chip from '@/ui/Chip.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import TextField from '@/ui/TextField.vue'
import NumberField from '@/ui/NumberField.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Switch from '@/ui/Switch.vue'
import Spinner from '@/ui/Spinner.vue'
import Drawer from '@/ui/Drawer.vue'
import Toolbar from '@/ui/Toolbar.vue'
import DataTable from '@/ui/DataTable.vue'
import KebabMenu from '@/ui/KebabMenu.vue'
import EmptyState from '@/ui/EmptyState.vue'

const toast = useToast()

const rows = ref([])
const healthItems = ref([])
const healthSource = ref('')
const loading = ref(false)
const loadError = ref('')
const healthRefreshing = ref(false)
const saving = ref(false)
const reloading = ref(false)
const reloadResult = ref(null)

const drawerOpen = ref(false)
const editingId = ref(null)
const editingMask = ref('')
const form = reactive(emptyCandidateForm())

const query = ref('')
const roleFilter = ref('all')
const enabledFilter = ref('all')

const ROLE_ORDER = ['primary', 'utility', 'judge', 'embedding']
let dataRequestId = 0

const capabilityOptions = [
  { value: 'CHAT', label: 'CHAT · 文本对话' },
  { value: 'EMBEDDING', label: 'EMBEDDING · 向量模型' }
]

const protocolOptions = computed(() => [
  { value: 'OPENAI', label: 'OpenAI 兼容' },
  { value: 'ANTHROPIC', label: 'Anthropic Messages', disabled: form.capability === 'EMBEDDING' }
])

const roleOptions = computed(() => {
  if (form.capability === 'EMBEDDING') {
    return [{ value: 'embedding', label: 'embedding · 向量模型' }]
  }
  return [
    { value: 'primary', label: 'primary · 主链路' },
    { value: 'utility', label: 'utility · 查询改写/压缩/记忆' },
    { value: 'judge', label: 'judge · 评估' }
  ]
})

const roleFilters = [
  { value: 'all', label: '全部角色' },
  { value: 'primary', label: 'primary' },
  { value: 'utility', label: 'utility' },
  { value: 'judge', label: 'judge' },
  { value: 'embedding', label: 'embedding' }
]

// 能力切换时保持 role/protocol 组合合法：向量固定 embedding + OpenAI
watch(() => form.capability, (capability) => {
  if (capability === 'EMBEDDING') {
    form.role = 'embedding'
    form.protocol = 'OPENAI'
    if (!form.dimension) form.dimension = 1024
  } else if (form.role === 'embedding') {
    form.role = 'primary'
  }
})

const enabledFilters = [
  { value: 'all', label: '全部状态' },
  { value: 'enabled', label: '启用' },
  { value: 'disabled', label: '停用' }
]

const menuItems = [
  { key: 'edit', label: '编辑' },
  { key: 'delete', label: '删除', danger: true, separatorBefore: true }
]

const columns = [
  { key: 'providerModel', label: '提供商 / 模型' },
  { key: 'role', label: '角色', width: 108 },
  { key: 'protocol', label: '协议', width: 124 },
  { key: 'baseUrl', label: '地址', secondary: true },
  { key: 'apiKey', label: '密钥', width: 132, mono: true, secondary: true },
  { key: 'priority', label: '优先级', width: 72, align: 'right', mono: true },
  { key: 'enabled', label: '状态', width: 64 },
  { key: 'circuit', label: '熔断', width: 96 },
  { key: 'actions', label: '操作', width: 56, align: 'center' }
]

const healthByProvider = computed(() => {
  const map = {}
  healthItems.value.forEach((item) => {
    map[item.provider] = item.circuitState
  })
  return map
})

const enabledCount = computed(() => rows.value.filter((row) => row.enabled).length)

const roleStats = computed(() => {
  return ROLE_ORDER.map((role) => {
    const items = healthItems.value.filter((item) => String(item.role || '').toLowerCase() === role)
    const total = items.length
    const healthy = items.filter((item) => item.enabled !== false && item.circuitState === 'CLOSED').length
    const open = items.filter((item) => item.circuitState === 'OPEN').length
    const halfOpen = items.filter((item) => item.circuitState === 'HALF_OPEN').length
    let tone = 'neutral'
    if (open) tone = 'danger'
    else if (halfOpen) tone = 'warning'
    else if (total && healthy === total) tone = 'success'
    return { role, total, healthy, tone }
  })
})

const degradedProviders = computed(() => {
  return healthItems.value
    .filter((item) => item.circuitState === 'OPEN' || item.circuitState === 'HALF_OPEN')
    .map((item) => `${item.provider} ${item.circuitState}`)
})

const filteredRows = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  return rows.value.filter((row) => {
    if (roleFilter.value !== 'all' && row.role !== roleFilter.value) return false
    if (enabledFilter.value === 'enabled' && !row.enabled) return false
    if (enabledFilter.value === 'disabled' && row.enabled) return false
    if (!keyword) return true
    return `${row.provider || ''} ${row.model || ''} ${row.baseUrl || ''}`.toLowerCase().includes(keyword)
  })
})

function protocolLabel(row) {
  const capability = row.capability === 'EMBEDDING' ? '向量' : '文本'
  const protocol = row.protocol === 'ANTHROPIC' ? 'Anthropic' : 'OpenAI'
  return `${protocol} · ${capability}`
}

function circuitState(provider) {
  return healthByProvider.value[provider] || '未知'
}

function circuitTone(provider) {
  const state = circuitState(provider)
  if (state === 'OPEN') return 'danger'
  if (state === 'HALF_OPEN') return 'warning'
  return state === 'CLOSED' ? 'success' : 'neutral'
}

function resetFilters() {
  query.value = ''
  roleFilter.value = 'all'
  enabledFilter.value = 'all'
}

async function loadData() {
  const requestId = ++dataRequestId
  loading.value = true
  loadError.value = ''
  const [listResult, healthResult] = await Promise.allSettled([
    modelAdminApi.list(),
    modelAdminApi.health()
  ])
  if (requestId !== dataRequestId) return

  const errors = []
  if (listResult.status === 'fulfilled') {
    rows.value = listResult.value.data || []
  } else {
    errors.push(listResult.reason?.message || '候选列表加载失败')
  }
  if (healthResult.status === 'fulfilled') {
    healthItems.value = healthResult.value.data?.items || []
    healthSource.value = healthResult.value.data?.source || ''
  } else {
    errors.push(healthResult.reason?.message || '健康状态加载失败')
  }
  loadError.value = errors.join('；')
  loading.value = false
}

async function refreshHealth() {
  healthRefreshing.value = true
  try {
    const response = await modelAdminApi.health()
    healthItems.value = response.data?.items || []
    healthSource.value = response.data?.source || ''
    toast.success('健康状态已刷新')
  } catch (error) {
    toast.error(error.message || '刷新模型健康状态失败')
  } finally {
    healthRefreshing.value = false
  }
}

function openCreate() {
  editingId.value = null
  editingMask.value = ''
  Object.assign(form, emptyCandidateForm())
  drawerOpen.value = true
}

function openEdit(row) {
  editingId.value = row.id
  editingMask.value = row.apiKeyMask || ''
  Object.assign(form, candidateToForm(row))
  drawerOpen.value = true
}

async function save() {
  if (!form.provider.trim() || !form.baseUrl.trim() || !form.model.trim()) {
    toast.warning('请填写 provider、baseUrl 与 model')
    return
  }
  if (!editingId.value && !form.apiKey.trim()) {
    toast.warning('新增候选必须填写 API Key')
    return
  }
  if (form.capability === 'EMBEDDING' && (!form.dimension || Number(form.dimension) < 1)) {
    toast.warning('向量模型必须填写维度')
    return
  }

  saving.value = true
  try {
    const payload = buildCandidatePayload(form, { isEdit: Boolean(editingId.value) })
    if (editingId.value) {
      await modelAdminApi.update(editingId.value, payload)
      toast.success('候选已更新')
    } else {
      await modelAdminApi.create(payload)
      toast.success('候选已创建')
    }
    drawerOpen.value = false
    await loadData()
    await doReload()
  } catch (error) {
    toast.error(error.message || '保存模型候选失败')
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  const ok = await confirm({
    title: '删除模型候选',
    message: `删除候选 ${row.provider} / ${row.model}？删除后会自动重载路由。`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await modelAdminApi.delete(row.id)
    toast.success('候选已删除')
    await loadData()
    await doReload()
  } catch (error) {
    toast.error(error.message || '删除模型候选失败')
  }
}

async function doReload() {
  reloading.value = true
  try {
    const response = await modelAdminApi.reload()
    reloadResult.value = response.data
    toast.success(`路由已重载（来源 ${response.data?.source || '-'}）`)
    await loadData()
  } catch (error) {
    toast.error(error.message || '重载模型路由失败')
  } finally {
    reloading.value = false
  }
}

function handleMenu(command, row) {
  if (command === 'edit') openEdit(row)
  if (command === 'delete') remove(row)
}

onMounted(loadData)
</script>

<style scoped>
.models-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

.models-health {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 12px;
  flex: none;
  padding: 14px var(--admin-gutter);
  border-bottom: 1px solid var(--stroke-subtle);
  overflow-wrap: anywhere;
}

.models-health__summary,
.models-health__source,
.models-health__counts {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.models-health__counts {
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
}

.models-health__warning {
  color: var(--status-warning);
  font-size: var(--text-xs);
}

.models-health__reload {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.models-page :deep(.ui-toolbar) {
  padding: 16px var(--admin-gutter);
  border-bottom: none;
  flex: none;
}

.models-page :deep(.ui-toolbar__main .ui-field) {
  width: min(100%, 320px);
}

.models-filter {
  width: 120px;
}

.models-count {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.models-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  gap: 8px;
  padding: 0 var(--admin-gutter) 24px;
}

.models-error {
  margin-bottom: 2px;
}

.model-enabled-state {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.model-enabled-state.is-on {
  color: var(--status-success);
  font-weight: var(--weight-medium);
}

.model-cell {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.model-cell strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.model-cell span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.cell-ellipsis {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.cell-muted {
  color: var(--content-muted);
}

.drawer-note {
  font-size: var(--text-xs);
  color: var(--content-muted);
}

.candidate-form {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.form-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.form-label {
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.form-field--switch {
  justify-content: flex-end;
}

.form-switch-line {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 36px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.form-mask {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.form-mask code {
  padding: 2px 7px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
  color: var(--content-secondary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.form-clear {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 9px 10px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.form-clear__copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.form-clear__copy span {
  color: var(--content-primary);
  font-size: var(--text-base);
}

.form-warning {
  color: var(--status-warning);
  font-size: var(--text-sm);
}

.form-hint {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

@media (max-width: 900px) {
  .models-page :deep(.ui-toolbar__main .ui-field) {
    width: 100%;
  }

  .models-page :deep(.ui-toolbar__end) {
    width: 100%;
  }

  .models-filter {
    flex: 1;
    min-width: 0;
  }
}

@media (max-width: 720px) {
  .models-health {
    padding-block: 12px;
    max-height: 23dvh;
    overflow-y: auto;
  }

  .models-page :deep(.ui-toolbar) {
    padding-block: 12px;
  }

  .model-cell span,
  .cell-ellipsis {
    white-space: normal;
    overflow-wrap: anywhere;
  }

  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
