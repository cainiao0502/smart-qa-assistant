<template>
  <section class="workspace-page">
    <FileDrop
      ref="fileDropRef"
      :disabled="!isAdmin || uploading"
      accept=".pdf,.txt,.md,.doc,.docx"
      multiple
      @files="uploadFiles"
      @reject="onRejectFiles"
    >
      <router-link class="workspace-back" to="/knowledge" aria-label="返回知识库">
        <Icon name="chevron-left" :size="16" />知识库
      </router-link>
      <PageHeader :title="kbName" :description="summaryLine">
        <template #actions>
          <Button
            v-if="isAdmin"
            variant="ghost"
            @click="debugOpen = true"
          >
            <template #icon>
              <Icon name="zoom-in" :size="17" />
            </template>
            召回测试
          </Button>
          <Button
            v-if="indexedCount"
            :variant="isAdmin ? 'secondary' : 'primary'"
            @click="router.push({ path: '/', query: { kb: kbId } })"
          >
            <template #icon><Icon name="message" :size="17" /></template>
            开始提问
          </Button>
          <Button v-if="isAdmin" variant="primary" :loading="uploading" @click="fileDropRef?.openPicker()">
            <template #icon>
              <Icon name="upload" :size="17" />
            </template>
            上传文档
          </Button>
        </template>
      </PageHeader>

      <LibraryToolbar
        ref="toolbarRef"
        v-model:query="searchQuery"
        v-model:filter="statusFilter"
        noun="文档"
        filter-label="文档状态筛选"
        :options="statusOptions"
        :count="filteredDocuments.length"
        :loading="loading"
        @refresh="loadData"
      />

      <div v-if="uploadState.active" class="upload-strip" :class="{ 'is-error': uploadState.failed }" role="status">
        <div class="upload-strip__copy">
          <strong :title="uploadState.name">{{ uploadState.name }}</strong>
          <span>{{ uploadState.label }}</span>
        </div>
        <IconButton v-if="uploadState.failed" label="关闭上传提示" @click="uploadState.active = false">
          <Icon name="close" :size="16" />
        </IconButton>
        <ProgressBar
          v-else
          class="upload-strip__progress"
          :value="uploadState.percent"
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
          :loading="loading && !documents.length"
          :aria-busy="loading"
          row-key="id"
          clickable
          @row-click="openDetail"
        >
          <template #cell-doc="{ row }">
            <div class="doc-cell">
              <span class="doc-icon" :data-type="row.fileType?.toLowerCase()" aria-hidden="true">
                <span v-if="row.fileType && row.fileType.length <= 4" class="doc-icon__label">{{ row.fileType.toUpperCase() }}</span>
                <Icon v-else name="file" :size="16" />
              </span>
              <span class="doc-copy">
                <strong :title="row.name">{{ row.name }}</strong>
                <span class="doc-mobile-meta">{{ formatNumber(row.chunkCount || 0) }} 个切片</span>
              </span>
            </div>
          </template>

          <template #cell-status="{ row }">
            <div class="doc-status">
              <template v-if="indexingDocId === row.id">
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
                :title="isIndexAnomaly(row) ? '文档已完成索引，但没有生成切片' : undefined"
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
            <div v-if="isAdmin" class="doc-actions" @keydown.stop>
              <Button
                v-if="canReindex(row) && row.id !== indexingDocId"
                variant="ghost"
                class="doc-index"
                size="sm"
                :loading="submittingIndex === row.id"
                :disabled="indexBusy"
                @click="handleIndex(row)"
              >
                {{ indexLabel(row) }}
              </Button>
              <KebabMenu
                :items="menuItems(row)"
                label="文档操作"
                @select="(key) => handleMenu(key, row)"
              />
            </div>
            <Icon v-else class="doc-open" name="chevron-right" :size="17" />
          </template>

          <template #empty>
            <EmptyState
              :illustration="documents.length ? searchArt : libraryArt"
              :title="documents.length ? '没有匹配的文档' : '还没有文档'"
              :description="!documents.length && isAdmin ? '可拖入 PDF、TXT、MD、DOC 或 DOCX 文件' : ''"
            >
              <template v-if="documents.length || isAdmin" #action>
                <Button v-if="documents.length" variant="secondary" size="sm" @click="toolbarRef?.reset()">清空筛选</Button>
                <Button v-else variant="secondary" :loading="uploading" @click="fileDropRef?.openPicker()">
                  <template #icon><Icon name="upload" :size="16" /></template>
                  选择文件
                </Button>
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
      :initial-tab="detailInitialTab"
      :highlight-chunk-index="detailHighlightChunk"
    />

    <RetrievalDebugDrawer
      v-if="isAdmin"
      :key="kbId"
      v-model="debugOpen"
      :kb-id="kbId"
      :kb-name="kbName"
      @open-chunk="openDebugChunk"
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
  isIndexAnomaly,
  isKeywordOnlyIndex
} from '@/utils/knowledge'
import { formatDate, formatNumber } from '@/utils/format'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Icon from '@/ui/Icon.vue'
import PageHeader from '@/ui/PageHeader.vue'
import LibraryToolbar from '@/components/knowledge/LibraryToolbar.vue'
import libraryArt from '@/assets/paper-library.webp'
import searchArt from '@/assets/paper-search.webp'
import DataTable from '@/ui/DataTable.vue'
import KebabMenu from '@/ui/KebabMenu.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import ProgressBar from '@/ui/ProgressBar.vue'
import EmptyState from '@/ui/EmptyState.vue'
import FileDrop from '@/ui/FileDrop.vue'
import DocumentDetailDrawer from '@/components/knowledge/DocumentDetailDrawer.vue'
import RetrievalDebugDrawer from '@/components/knowledge/RetrievalDebugDrawer.vue'
import { isAdminRole, tokenStore } from '@/utils/auth'

const route = useRoute()
const router = useRouter()
const toast = useToast()

const kbId = computed(() => route.params.kbId)
const isAdmin = isAdminRole(tokenStore.getUser()?.role)
const kbName = ref('知识库')
const documents = ref([])
const loading = ref(false)
const error = ref('')
const searchQuery = ref('')
const toolbarRef = ref(null)
const statusFilter = ref('ALL')
const fileDropRef = ref(null)
const uploading = ref(false)
const submittingIndex = ref(null)

const detailOpen = ref(false)
const detailDocId = ref(null)
const detailInitialTab = ref('content')
const detailHighlightChunk = ref(null)
const debugOpen = ref(false)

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
  { key: 'doc', label: '文档名称' },
  { key: 'status', label: '状态' },
  { key: 'chunks', label: '切片数', width: 96, secondary: true },
  { key: 'createdAt', label: '创建日期', width: 146, secondary: true },
  { key: 'actions', label: isAdmin ? '操作' : '查看', align: 'right' }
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
    const status = isIndexAnomaly(doc) ? 'ANOMALY' : doc.status
    if (statusFilter.value !== 'ALL' && status !== statusFilter.value) return false
    if (!keyword) return true
    return String(doc.name || '').toLowerCase().includes(keyword)
  })
})

const indexedCount = computed(() => {
  return documents.value.filter((doc) => doc.status === 'INDEXED' && !isIndexAnomaly(doc)).length
})

const summaryLine = computed(() => {
  if (loading.value && !documents.value.length) return '正在读取文档…'
  if (error.value && !documents.value.length) return ''
  const chunks = documents.value.reduce((sum, doc) => sum + Number(doc.chunkCount || 0), 0)
  const count = `共 ${formatNumber(documents.value.length)} 份文档`
  if (!documents.value.length) return count
  return `${count}，${formatNumber(indexedCount.value)} 份已索引，${formatNumber(chunks)} 个切片`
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
      if (task.warningMessage) toast.warning(task.warningMessage, { duration: 7000 })
      else toast.success('文档索引成功')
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

async function loadData() {
  const current = ++loadEpoch
  const listRequest = ++docsEpoch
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

    if (listRequest !== docsEpoch) return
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
    error.value = ''
  } catch (refreshError) {
    if (current === docsEpoch) error.value = refreshError.message || '刷新文档列表失败'
  }
}

const indexBusy = computed(() => submittingIndex.value !== null || indexingDocId.value !== null)

function indexLabel(doc) {
  if (doc.status === 'UPLOADED') return '开始索引'
  if (isKeywordOnlyIndex(doc)) return '补齐向量'
  return isIndexAnomaly(doc) ? '重建索引' : '重新索引'
}

function menuItems(doc) {
  return [
    {
      key: 'reindex',
      label: indexLabel(doc),
      disabled: indexBusy.value || !canReindex(doc)
    },
    {
      key: 'delete',
      label: '删除文档',
      danger: true,
      separatorBefore: true,
      disabled: submittingIndex.value === doc.id || indexingDocId.value === doc.id
    }
  ]
}

async function handleMenu(command, doc) {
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
  detailInitialTab.value = 'content'
  detailHighlightChunk.value = null
  detailOpen.value = true
}

function openDebugChunk(chunk) {
  if (!chunk?.docId) return
  detailDocId.value = chunk.docId
  detailInitialTab.value = 'chunks'
  detailHighlightChunk.value = chunk.chunkIndex ?? null
  detailOpen.value = true
}

async function handleIndex(doc) {
  if (!isAdmin || indexBusy.value || !canReindex(doc)) return
  submittingIndex.value = doc.id
  try {
    const response = await docApi.index(doc.id,
      isIndexAnomaly(doc) || String(doc.status || '').toUpperCase() === 'INDEXED')
    if (submittingIndex.value !== doc.id) return
    const taskId = response.data?.id
    if (!taskId) {
      toast.error('未获取到任务 ID')
      return
    }
    toast.info('已提交索引任务')
    startIndexing(doc.id, taskId)
  } catch (indexError) {
    if (submittingIndex.value === doc.id) toast.error(indexError.message || '启动索引失败')
  } finally {
    if (submittingIndex.value === doc.id) submittingIndex.value = null
  }
}

async function deleteDocument(doc) {
  const currentKb = kbId.value
  const ok = await confirm({
    title: '删除文档',
    message: `确定删除“${doc.name || '未命名文档'}”吗？此操作不可撤销。`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok || currentKb !== kbId.value) return

  try {
    await docApi.delete(doc.id)
    if (currentKb !== kbId.value) return
    documents.value = documents.value.filter((item) => item.id !== doc.id)
    refreshDocuments()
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
  if (!isAdmin || uploading.value || !list.length) return

  uploading.value = true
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
    uploadState.percent = Math.round(index / list.length * 100)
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
    resetFilters()
    await refreshDocuments()
    if (token !== uploadEpoch) return
    toast.success(list.length > 1 ? `${succeeded} 个文档上传成功` : '文档上传成功')
  }
  uploading.value = false
  if (failures.length) {
    uploadState.name = failures.map((file) => file.name).join('、')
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
    submittingIndex.value = null
    docsEpoch += 1
    uploadEpoch += 1
    uploadAbortController?.abort()
    uploadAbortController = null
    if (uploadHideTimer) window.clearTimeout(uploadHideTimer)
    uploadState.active = false
    uploading.value = false
    debugOpen.value = false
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
  submittingIndex.value = null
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
  container-type: inline-size;
  display: flex;
  min-height: 100%;
}

.workspace-page .ui-file-drop {
  width: 100%;
  min-width: 0;
  height: auto;
  padding: 30px clamp(20px, 3vw, 44px) 48px;
  margin: 0 auto;
  max-width: 1200px;
  opacity: 1;
}

.workspace-back {
  display: inline-flex;
  align-items: center;
  align-self: flex-start;
  margin: 0 0 12px -4px;
  padding: 4px 0;
  gap: 2px;
  color: var(--content-muted);
}

.workspace-back:hover {
  color: var(--accent);
}

.page-header {
  padding: 0 0 30px;
  border: 0;
}

.workspace-page :deep(.page-header__title) {
  font-size: var(--text-title);
}

.workspace-page :deep(.page-header__desc) {
  font-size: var(--text-base);
}

.upload-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex: none;
  padding: 10px 14px;
  margin-bottom: 14px;
  border-radius: var(--radius-md);
  background: var(--accent-soft);
}

.upload-strip.is-error {
  background: var(--status-danger-soft);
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
  color: var(--content-secondary);
  overflow-wrap: anywhere;
  font-size: var(--text-xs);
}

.upload-strip.is-error .upload-strip__copy {
  flex-direction: column;
  align-items: stretch;
  gap: 2px;
}

.upload-strip.is-error .upload-strip__copy span {
  color: var(--status-danger);
}

.upload-strip__progress {
  flex: 1 0 120px;
  max-width: 360px;
}

.workspace-body {
  min-height: 0;
}

.workspace-error {
  margin-bottom: 16px;
}

.workspace-body .ui-table-wrap {
  padding: 0;
  overflow: clip;
  background: var(--surface-3);
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
}

.workspace-body :deep(.ui-table col:nth-child(2)) {
  width: 156px;
}

.workspace-body :deep(.ui-table col:last-child) {
  width: v-bind("isAdmin ? '150px' : '78px'");
}

.workspace-body :deep(.ui-table__th) {
  height: 44px;
  background: var(--surface-2);
  color: var(--content-secondary);
  border-bottom-color: var(--stroke-subtle);
  letter-spacing: normal;
}

.workspace-body :deep(.ui-table__td) {
  height: 64px;
  font-variant-numeric: tabular-nums;
}

.workspace-body :deep(.ui-table__th:last-child) {
  padding-right: 25px;
}

.workspace-body :deep(.ui-table__empty) {
  padding: 0;
}

.workspace-body :deep(.ui-empty) {
  min-height: min(43vh, 380px);
}

.doc-cell {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}

.doc-icon {
  --ink: #516582;
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 34px;
  height: 38px;
  padding-top: 9px;
  color: var(--ink);
}

.doc-icon::before {
  content: '';
  position: absolute;
  inset: 0 1px 0 3px;
  clip-path: polygon(0 0, 20px 0, 100% 10px, 100% 100%, 0 100%);
  border-radius: 4px;
  background:
    linear-gradient(color-mix(in srgb, var(--ink) 46%, white) 0 0) 5px 7px / 10px 2px no-repeat,
    linear-gradient(color-mix(in srgb, var(--ink) 32%, white) 0 0) 5px 11px / 14px 2px no-repeat,
    linear-gradient(145deg, color-mix(in srgb, var(--ink) 7%, white), color-mix(in srgb, var(--ink) 28%, white));
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--ink) 15%, transparent);
}

.doc-icon::after {
  content: '';
  position: absolute;
  top: 0;
  right: 1px;
  width: 10px;
  height: 10px;
  clip-path: polygon(0 0, 100% 100%, 0 100%);
  border-radius: 0 0 0 3px;
  background: color-mix(in srgb, var(--ink) 56%, white);
}

.doc-icon > * {
  position: relative;
}

.doc-icon__label {
  min-width: 28px;
  padding: 0 3px;
  border-radius: 3px;
  background: var(--ink);
  box-shadow: 0 2px 4px color-mix(in srgb, var(--ink) 20%, transparent);
  color: white;
  font: 700 10px/15px var(--font-sans);
  text-align: center;
}

.doc-icon[data-type='pdf'] { --ink: #cb3c42; }
.doc-icon[data-type='md'] { --ink: #634bc6; }
.doc-icon[data-type='txt'] { --ink: #087e73; }
.doc-icon[data-type='doc'],
.doc-icon[data-type='docx'] { --ink: #2661c9; }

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
  font-size: var(--text-md);
  font-weight: var(--weight-medium);
}

.doc-mobile-meta {
  display: none;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.doc-status {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 5px;
  min-width: 0;
}

.doc-status__bar {
  width: 72px;
  flex: none;
}

.doc-date, .doc-open {
  color: var(--content-muted);
}

.doc-open {
  margin-left: auto;
  margin-right: 13px;
}

.doc-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
}

.doc-index {
  color: var(--accent);
}

@container (max-width: 850px) {
  .workspace-body :deep(.ui-table col:nth-child(2)) {
    width: 120px;
  }

  .workspace-body :deep(.ui-table col:last-child) {
    width: 60px;
  }

  .workspace-body :deep(.ui-table__th:last-child) {
    padding-right: 17px;
  }

  .doc-index {
    display: none;
  }
}

@container (max-width: 700px) {
  .workspace-body :deep(.ui-table .is-secondary) {
    display: none;
  }

  .doc-mobile-meta {
    display: inline;
  }

  .workspace-page :deep(.page-header__actions) {
    flex-basis: 100%;
    flex-wrap: wrap;
  }

  .workspace-page :deep(.page-header__actions .ui-btn) {
    flex: 1;
    padding: 0 6px;
    gap: 4px;
  }

  .workspace-body :deep(.ui-table col:nth-child(2)) {
    width: 98px;
  }

  .workspace-body :deep(.ui-table col:last-child) {
    width: 48px;
  }

  .workspace-body :deep(.ui-table__td),
  .workspace-body :deep(.ui-table__th) {
    padding-inline: 8px;
  }

  .workspace-body :deep(.ui-table__th:last-child) {
    padding-right: 10px;
  }

  .doc-cell {
    gap: 8px;
  }

  .doc-open {
    margin-right: 7px;
  }
}

@media (max-width: 860px) {
  .doc-mobile-meta {
    display: inline;
  }

  .workspace-page .ui-file-drop {
    padding: 16px 16px 30px;
  }

  .page-header {
    padding-bottom: 20px;
  }

  .upload-strip:not(.is-error) {
    flex-direction: column;
    align-items: stretch;
    gap: 6px;
    padding: 8px 12px;
  }

  .upload-strip__progress {
    flex-basis: auto;
    max-width: none;
  }

  .upload-strip__copy span {
    flex: none;
  }
}
</style>
