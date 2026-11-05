<template>
  <section class="workspace-page">
    <FileDrop
      ref="fileDropRef"
      accept=".pdf,.txt,.md,.doc,.docx"
      multiple
      @files="uploadFiles"
      @reject="onRejectFiles"
    >
      <header class="workspace-header">
        <div class="workspace-heading">
          <IconButton label="返回知识库" @click="goBack">
            <svg width="15" height="15" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <path d="M9.6 3.2 5 8l4.6 4.8" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </IconButton>

          <div class="workspace-title">
            <span class="workspace-breadcrumb">知识库 / {{ kbName }}</span>
            <h1>{{ kbName }}</h1>
            <p>{{ summaryLine }}</p>
          </div>
        </div>

        <Button variant="primary" @click="fileDropRef?.openPicker()">
          <template #icon>
            <svg width="13" height="13" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <path d="M8 11V2.6m0 0L4.6 6M8 2.6 11.4 6M2.8 11.5V13a1 1 0 0 0 1 1h8.4a1 1 0 0 0 1-1v-1.5" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </template>
          上传文档
        </Button>
      </header>

      <Toolbar>
        <template #start>
          <TextField
            v-model="searchQuery"
            class="workspace-search"
            placeholder="搜索文档名称"
            clearable
            aria-label="搜索文档"
          />
        </template>
        <template #end>
          <SelectMenu
            v-model="statusFilter"
            :options="statusOptions"
            label="文档状态筛选"
            class="workspace-filter"
          />
          <IconButton label="刷新文档列表" @click="loadData">
            <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <path d="M13.2 6.4A5.4 5.4 0 1 0 13 9.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
              <path d="M13.4 3v3.6H9.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </IconButton>
          <span class="workspace-count">{{ filteredDocuments.length }} / {{ documents.length }}</span>
        </template>
      </Toolbar>

      <div v-if="uploadState.active" class="upload-strip" :class="{ 'is-error': uploadState.failed }">
        <div class="upload-strip__copy">
          <strong :title="uploadState.name">{{ uploadState.name }}</strong>
          <span>{{ uploadState.label }}</span>
        </div>
        <ProgressBar
          class="upload-strip__progress"
          :value="uploadState.percent"
          :tone="uploadState.failed ? 'danger' : 'accent'"
          :indeterminate="uploadState.indeterminate"
          :show-value="!uploadState.indeterminate"
        />
      </div>

      <div class="workspace-body">
        <div v-if="error" class="ui-error-banner workspace-error" role="alert">
          <span class="ui-error-banner__text">{{ error }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="loadData">重试</Button>
          </div>
        </div>

        <DataTable
          v-if="!error || documents.length"
          :columns="columns"
          :rows="filteredDocuments"
          :loading="loading"
          row-key="id"
          clickable
          @row-click="openDetail"
        >
          <template #cell-doc="{ row }">
            <div class="doc-cell">
              <span class="doc-icon" :class="`is-${fileTypeTone(row.fileType)}`" aria-hidden="true">
                <svg width="15" height="15" viewBox="0 0 18 18" fill="none">
                  <path d="M4.2 2.4h6.2l3.4 3.4v9.8H4.2V2.4Z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round" />
                  <path d="M10.4 2.4v3.4h3.4" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round" />
                </svg>
              </span>
              <span class="doc-copy">
                <strong :title="row.name">{{ row.name }}</strong>
                <span>{{ (row.fileType || 'unknown').toUpperCase() }}</span>
              </span>
            </div>
          </template>

          <template #cell-status="{ row }">
            <div class="doc-status">
              <template v-if="indexingDocId === row.id && taskProgress[row.id]">
                <StatusBadge
                  :label="TASK_PROGRESS_META[taskProgress[row.id]]?.label || '处理中'"
                  tone="warning"
                  pulse
                />
                <ProgressBar
                  class="doc-status__bar"
                  :value="TASK_PROGRESS_META[taskProgress[row.id]]?.percent || 10"
                  size="sm"
                />
              </template>
              <StatusBadge
                v-else
                :label="documentStatusMeta(row).label"
                :tone="documentStatusMeta(row).tone"
              />
            </div>
          </template>

          <template #cell-chunks="{ row }">
            <span>{{ formatNumber(row.chunkCount || 0) }}</span>
          </template>

          <template #cell-createdAt="{ row }">
            <span class="doc-date">{{ formatDate(row.createdAt) }}</span>
          </template>

          <template #cell-actions="{ row }">
            <KebabMenu
              :items="menuItems(row)"
              label="文档操作"
              @select="(key) => handleMenu(key, row)"
            />
          </template>

          <template #empty>
            <EmptyState
              :title="documents.length ? '没有匹配的文档' : '还没有文档'"
              :description="documents.length
                ? '换个关键词或状态筛选试试。'
                : '把 PDF、TXT、MD、DOC、DOCX 拖进这个页面，或点击右上角上传。'"
            >
              <template #icon>
                <svg width="20" height="20" viewBox="0 0 18 18" fill="none" aria-hidden="true">
                  <path d="M4.2 2.4h6.2l3.4 3.4v9.8H4.2V2.4Z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round" />
                  <path d="M10.4 2.4v3.4h3.4" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round" />
                </svg>
              </template>
              <template v-if="documents.length" #action>
                <Button variant="ghost" size="sm" @click="resetFilters">清空筛选</Button>
              </template>
            </EmptyState>
          </template>
        </DataTable>
      </div>
    </FileDrop>

    <DocumentDetailDrawer
      v-model="detailOpen"
      :doc-id="detailDocId"
      :kb-name="kbName"
    />
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { docApi, kbApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useDocumentIndexing } from '@/composables/useDocumentIndexing'
import { useToast } from '@/composables/useToast'
import {
  TASK_PROGRESS_META,
  canReindex,
  documentStatusMeta,
  fileTypeTone,
  isIndexAnomaly
} from '@/utils/knowledge'
import { formatDate, formatNumber } from '@/utils/format'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import TextField from '@/ui/TextField.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Toolbar from '@/ui/Toolbar.vue'
import DataTable from '@/ui/DataTable.vue'
import KebabMenu from '@/ui/KebabMenu.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import ProgressBar from '@/ui/ProgressBar.vue'
import EmptyState from '@/ui/EmptyState.vue'
import FileDrop from '@/ui/FileDrop.vue'
import DocumentDetailDrawer from '@/components/knowledge/DocumentDetailDrawer.vue'

const route = useRoute()
const router = useRouter()
const toast = useToast()

const kbId = computed(() => route.params.kbId)
const kbName = ref('知识库')
const documents = ref([])
const loading = ref(false)
const error = ref('')
const searchQuery = ref('')
const statusFilter = ref('ALL')
const fileDropRef = ref(null)

const detailOpen = ref(false)
const detailDocId = ref(null)

const statusOptions = [
  { value: 'ALL', label: '全部状态' },
  { value: 'UPLOADED', label: '已上传' },
  { value: 'PARSED', label: '已解析' },
  { value: 'INDEXING', label: '索引中' },
  { value: 'INDEXED', label: '已索引' },
  { value: 'FAILED', label: '失败' },
  { value: 'ANOMALY', label: '索引异常' }
]

const columns = [
  { key: 'doc', label: '文档' },
  { key: 'status', label: '状态', width: 170 },
  { key: 'chunks', label: '切片', width: 72, align: 'right', mono: true, secondary: true },
  { key: 'createdAt', label: '创建时间', width: 120, secondary: true },
  { key: 'actions', label: '', width: 52, align: 'center' }
]

const uploadState = reactive({
  active: false,
  name: '',
  percent: 0,
  indeterminate: false,
  failed: false,
  label: ''
})

let loadEpoch = 0
let docsEpoch = 0
let uploadEpoch = 0
let uploadHideTimer = 0
let uploadAbortController = null

const filteredDocuments = computed(() => {
  const keyword = searchQuery.value.trim().toLowerCase()
  return documents.value.filter((doc) => {
    if (statusFilter.value === 'ANOMALY') {
      if (!isIndexAnomaly(doc)) return false
    } else if (statusFilter.value !== 'ALL' && doc.status !== statusFilter.value) {
      return false
    }
    if (!keyword) return true
    return String(doc.name || '').toLowerCase().includes(keyword)
  })
})

const summaryLine = computed(() => {
  const chunks = documents.value.reduce((sum, doc) => sum + Number(doc.chunkCount || 0), 0)
  return `共 ${documents.value.length} 份文档 · ${formatNumber(chunks)} 个切片`
})

const {
  indexingDocId,
  taskProgress,
  start: startIndexing,
  stop: stopIndexing
} = useDocumentIndexing({
  onComplete: async (task) => {
    await refreshDocuments()
    if (task.status === 'SUCCESS') {
      toast.success('文档索引成功')
    } else {
      toast.error(task.errorMessage || '文档索引失败')
    }
  },
  onTimeout: async () => {
    toast.warning('索引超时，请稍后刷新查看状态')
    await refreshDocuments()
  }
})

function resetFilters() {
  searchQuery.value = ''
  statusFilter.value = 'ALL'
}

function goBack() {
  router.push('/knowledge')
}

async function loadData() {
  const current = ++loadEpoch
  loading.value = true
  error.value = ''

  try {
    const [kbResult, docsResult] = await Promise.allSettled([
      kbApi.list(),
      docApi.list(kbId.value)
    ])
    if (current !== loadEpoch) return

    if (kbResult.status === 'fulfilled') {
      const target = (kbResult.value.data || []).find(
        (item) => String(item.id) === String(kbId.value)
      )
      kbName.value = target?.name || '知识库'
    }

    if (docsResult.status === 'fulfilled') {
      documents.value = docsResult.value.data || []
    } else {
      error.value = docsResult.reason?.message || '获取文档列表失败'
    }
  } finally {
    if (current === loadEpoch) {
      loading.value = false
    }
  }
}

async function refreshDocuments() {
  const current = ++docsEpoch
  try {
    const response = await docApi.list(kbId.value)
    if (current !== docsEpoch) return
    documents.value = response.data || []
  } catch {
    /* 后台刷新失败时保留现有列表，用户可手动刷新 */
  }
}

function menuItems(doc) {
  return [
    { key: 'view', label: '查看详情' },
    {
      key: 'reindex',
      label: isIndexAnomaly(doc) ? '重建索引' : '重新索引',
      disabled: Boolean(indexingDocId.value) || !canReindex(doc)
    },
    { key: 'delete', label: '删除文档', danger: true, separatorBefore: true }
  ]
}

async function handleMenu(command, doc) {
  if (command === 'view') {
    openDetail(doc)
    return
  }
  if (command === 'reindex') {
    await handleIndex(doc)
    return
  }
  if (command === 'delete') {
    await deleteDocument(doc)
  }
}

function openDetail(doc) {
  detailDocId.value = doc.id
  detailOpen.value = true
}

async function handleIndex(doc) {
  try {
    const response = await docApi.index(doc.id, isIndexAnomaly(doc))
    const taskId = response.data?.id
    if (!taskId) {
      toast.error('未获取到任务 ID')
      return
    }
    toast.info('已提交索引任务')
    startIndexing(doc.id, taskId)
  } catch (indexError) {
    toast.error(indexError.message || '启动索引失败')
  }
}

async function deleteDocument(doc) {
  const ok = await confirm({
    title: '删除文档',
    message: `确定删除“${doc.name || '未命名文档'}”吗？此操作不可撤销。`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await docApi.delete(doc.id)
    documents.value = documents.value.filter((item) => item.id !== doc.id)
    toast.success('文档已删除')
    if (detailDocId.value === doc.id) {
      detailOpen.value = false
      detailDocId.value = null
    }
  } catch (deleteError) {
    toast.error(deleteError.message || '删除文档失败')
  }
}

async function uploadFiles(files) {
  const list = Array.from(files || []).filter(Boolean)
  if (!list.length) return

  const token = ++uploadEpoch
  uploadAbortController?.abort()
  const abortController = new AbortController()
  uploadAbortController = abortController
  if (uploadHideTimer) {
    window.clearTimeout(uploadHideTimer)
    uploadHideTimer = 0
  }

  Object.assign(uploadState, {
    active: true,
    name: list.length > 1 ? `${list.length} 个文件` : list[0].name,
    percent: 0,
    indeterminate: false,
    failed: false,
    label: list.length > 1 ? `准备上传 1/${list.length}…` : '上传中…'
  })

  let succeeded = 0
  const failures = []

  for (let index = 0; index < list.length; index += 1) {
    if (token !== uploadEpoch || abortController.signal.aborted) break
    const file = list[index]
    uploadState.name = file.name
    uploadState.label = list.length > 1
      ? `上传中 ${index + 1}/${list.length}…`
      : '上传中…'
    uploadState.percent = 0
    uploadState.indeterminate = false

    try {
      await docApi.upload(kbId.value, file, {
        signal: abortController.signal,
        onUploadProgress: (event) => {
          if (token !== uploadEpoch) return
          if (event.total) {
            const fileRatio = event.loaded / event.total
            uploadState.percent = Math.round(((index + fileRatio) / list.length) * 100)
            uploadState.indeterminate = false
          } else {
            uploadState.indeterminate = true
          }
        }
      })
      if (token !== uploadEpoch) break
      succeeded += 1
    } catch (uploadError) {
      if (token !== uploadEpoch || abortController.signal.aborted) break
      failures.push({ name: file.name, message: uploadError.message || '上传失败' })
    }
  }

  if (token !== uploadEpoch) return

  if (succeeded) {
    await refreshDocuments()
    toast.success(list.length > 1 ? `${succeeded} 个文档上传成功` : '文档上传成功')
  }
  if (failures.length) {
    uploadState.failed = true
    uploadState.indeterminate = false
    uploadState.label = `${failures.length} 个文件上传失败：${failures[0].message}`
    toast.error(`${failures[0].name}：${failures[0].message}`)
    return
  }

  uploadState.percent = 100
  uploadState.label = list.length > 1 ? `${succeeded} 个文档上传完成` : '上传完成'
  if (uploadHideTimer) window.clearTimeout(uploadHideTimer)
  uploadHideTimer = window.setTimeout(() => {
    if (token === uploadEpoch) uploadState.active = false
  }, 900)
}

function onRejectFiles(files) {
  const names = files.map((file) => file.name).join('、')
  toast.warning(`不支持的文件类型：${names}`)
}

watch(
  () => route.params.kbId,
  () => {
    stopIndexing()
    docsEpoch += 1
    uploadEpoch += 1
    uploadAbortController?.abort()
    uploadAbortController = null
    if (uploadHideTimer) window.clearTimeout(uploadHideTimer)
    uploadState.active = false
    detailOpen.value = false
    detailDocId.value = null
    documents.value = []
    kbName.value = '知识库'
    resetFilters()
    loadData()
  }
)

onMounted(loadData)

onBeforeUnmount(() => {
  stopIndexing()
  loadEpoch += 1
  docsEpoch += 1
  uploadEpoch += 1
  uploadAbortController?.abort()
  uploadAbortController = null
  if (uploadHideTimer) window.clearTimeout(uploadHideTimer)
})
</script>

<style scoped>
.workspace-page {
  height: 100%;
  min-height: 0;
  overflow: hidden;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xl);
  background: var(--surface-2);
}

.workspace-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex: none;
  padding: 14px 20px;
}

.workspace-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.workspace-title {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.workspace-breadcrumb {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.workspace-title h1 {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-xl);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.workspace-title p {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.workspace-search {
  width: 260px;
}

.workspace-filter {
  width: 136px;
}

.workspace-count {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.upload-strip {
  display: flex;
  align-items: center;
  gap: 16px;
  flex: none;
  padding: 9px 20px;
  border-bottom: 1px solid var(--stroke-subtle);
  background: var(--accent-soft);
}

.upload-strip.is-error {
  background: var(--status-danger-soft);
  border-bottom-color: color-mix(in srgb, var(--status-danger) 28%, transparent);
}

.upload-strip__copy {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.upload-strip__copy strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.upload-strip__copy span {
  flex: none;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.upload-strip__progress {
  flex: 1;
  max-width: 360px;
}

.workspace-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}

.workspace-error {
  margin: 12px 20px;
}

.doc-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.doc-icon {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 30px;
  height: 30px;
  border-radius: var(--radius-sm);
  background: var(--surface-sunken);
  color: var(--content-muted);
}

.doc-icon.is-danger {
  background: var(--status-danger-soft);
  color: var(--status-danger);
}

.doc-icon.is-accent {
  background: var(--accent-soft);
  color: var(--accent);
}

.doc-icon.is-info {
  background: var(--status-info-soft);
  color: var(--status-info);
}

.doc-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.doc-copy strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.doc-copy span {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.doc-status {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.doc-status__bar {
  width: 72px;
  flex: none;
}

.doc-date {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

@media (max-width: 900px) {
  .workspace-header {
    flex-direction: column;
    align-items: flex-start;
    padding: 12px;
  }

  .workspace-search {
    width: 100%;
  }

  .workspace-count {
    display: none;
  }

  .upload-strip {
    flex-direction: column;
    align-items: stretch;
    gap: 6px;
    padding: 8px 12px;
  }

  .upload-strip__progress {
    max-width: none;
  }

  .workspace-error {
    margin: 10px 12px;
  }

  .doc-status__bar {
    display: none;
  }
}
</style>