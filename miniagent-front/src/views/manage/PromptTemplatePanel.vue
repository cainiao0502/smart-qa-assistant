<template>
  <section class="prompt-page">
    <AdminPageHeader
      title="Prompt 模板"
      description="编辑、预览、发布与回滚安全模板"
    >
      <template #actions>
        <StatusBadge
          v-if="selectedSummary"
          :tone="selectedSummary.customized ? 'success' : 'neutral'"
          :label="selectedSummary.customized ? `已自定义 v${selectedSummary.activeVersion}` : '默认模板'"
        />
        <IconButton label="刷新模板列表" :disabled="loadingList" @click="loadSummaries">
          <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M13.2 6.4A5.4 5.4 0 1 0 13 9.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
            <path d="M13.4 3v3.6H9.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </IconButton>
      </template>
    </AdminPageHeader>

    <SplitPane list-width="280px">
      <template #list>
        <div class="prompt-list-toolbar">
          <TextField
            v-model="query"
            placeholder="搜索模板"
            clearable
            aria-label="搜索 Prompt 模板"
          />
          <span class="prompt-list-count">{{ filteredSummaries.length }} / {{ summaries.length }}</span>
        </div>

        <div class="prompt-list-body">
          <div v-if="listError" class="ui-error-banner" role="alert">
            <span class="ui-error-banner__text">{{ listError }}</span>
            <div class="ui-error-banner__actions">
              <Button variant="secondary" size="sm" @click="loadSummaries">重试</Button>
            </div>
          </div>

          <Skeleton v-if="loadingList" :rows="5" />

          <template v-else-if="filteredSummaries.length">
            <button
              v-for="summary in filteredSummaries"
              :key="summary.key"
              type="button"
              class="prompt-item"
              :class="{ 'is-active': selectedKey === summary.key }"
              @click="selectPrompt(summary.key)"
            >
              <span class="prompt-item__top">
                <strong>{{ summary.label }}</strong>
                <span v-if="summary.customized" class="prompt-item__dot" aria-hidden="true"></span>
              </span>
              <code class="prompt-item__key">{{ summary.key }}</code>
              <span class="prompt-item__meta">
                <StatusBadge
                  :tone="summary.customized ? 'success' : 'neutral'"
                  :dot="false"
                  :label="summary.customized ? `v${summary.activeVersion}` : '默认'"
                />
                <span v-if="summary.updatedAt">{{ formatDate(summary.updatedAt) }}</span>
              </span>
            </button>
          </template>

          <EmptyState
            v-else-if="summaries.length"
            title="没有匹配的模板"
            description="换个关键词或清空搜索。"
          />
          <EmptyState
            v-else-if="!listError"
            title="没有可管理的模板"
            description="模板白名单为空。"
          />
        </div>
      </template>

      <div v-if="detailLoading" class="prompt-editor">
        <div class="editor-loading">
          <Skeleton :rows="1" />
          <Skeleton :rows="10" />
        </div>
      </div>

      <div v-else-if="detailError" class="prompt-editor">
        <div class="ui-error-banner" role="alert">
          <span class="ui-error-banner__text">{{ detailError }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="selectPrompt(selectedKey)">重试</Button>
          </div>
        </div>
      </div>

      <div v-else-if="detail" class="prompt-editor">
        <header class="editor-head">
          <div class="editor-head__copy">
            <h2>{{ detail.label }}</h2>
            <code>{{ detail.key }}</code>
          </div>
          <div class="editor-head__badges">
            <StatusBadge
              :tone="detail.customized ? 'success' : 'neutral'"
              :label="detail.customized ? `已自定义 v${detail.activeVersion}` : '使用默认模板'"
            />
            <StatusBadge v-if="dirty" tone="warning" :dot="false" label="未发布修改" />
          </div>
        </header>

        <div class="editor-tabs">
          <Segmented v-model="activeTab" :options="tabs" label="模板视图" />
        </div>

        <div class="editor-body">
          <template v-if="activeTab === 'edit'">
            <div class="placeholder-panel" :class="{ 'has-issue': hasPlaceholderIssue }">
              <div class="placeholder-line">
                <span class="placeholder-name">必需</span>
                <template v-if="detail.requiredVariables.length">
                  <code v-for="name in detail.requiredVariables" :key="`req-${name}`">{{ name }}</code>
                </template>
                <em v-else>无</em>
              </div>
              <div class="placeholder-line">
                <span class="placeholder-name">允许</span>
                <template v-if="detail.allowedVariables.length">
                  <code v-for="name in detail.allowedVariables" :key="`allow-${name}`">{{ name }}</code>
                </template>
                <em v-else>无</em>
              </div>
              <p v-if="missingRequired.length" class="placeholder-warning">
                缺少必需占位符：{{ missingRequired.join('、') }}，发布前请补齐。
              </p>
              <p v-if="unknownVars.length" class="placeholder-warning">
                不允许的占位符：{{ unknownVars.join('、') }}，请检查拼写或改为允许的变量。
              </p>
            </div>

            <TextArea
              v-model="editorContent"
              class="prompt-content-input"
              :rows="18"
              :max-rows="40"
              placeholder="在这里编辑 Prompt 模板。"
              aria-label="Prompt 模板内容"
            />

            <TextField
              v-model="note"
              label="变更说明（可选）"
              maxlength="200"
              placeholder="简要说明本次修改，最多 200 字"
              :hint="`${note.length}/200`"
            />
          </template>

          <template v-else-if="activeTab === 'preview'">
            <div class="preview-head">
              <strong>预览变量</strong>
              <span>JSON 对象；未提供的变量会以空串渲染并列出</span>
            </div>
            <TextArea
              v-model="variablesText"
              class="preview-variables-input"
              :rows="4"
              :max-rows="10"
              placeholder='例如：{"question":"项目支持哪些文档格式？"}'
              aria-label="预览变量 JSON"
            />
            <div class="preview-actions">
              <Button
                variant="secondary"
                size="sm"
                :loading="previewing"
                :disabled="!canSubmit"
                @click="previewPrompt"
              >
                生成预览
              </Button>
              <span>预览不落库</span>
            </div>

            <div v-if="previewResult" class="preview-result">
              <p v-if="previewResult.missingVariables.length" class="preview-warning">
                缺失变量：{{ previewResult.missingVariables.join('、') }}
              </p>
              <CodeBlock :code="previewResult.rendered" language="text" max-height="420px" />
            </div>
            <EmptyState
              v-else
              title="还没有预览"
              description="填写变量后生成预览，不会保存任何内容。"
            />
          </template>

          <template v-else>
            <DataTable
              :columns="versionColumns"
              :rows="detail.versions || []"
              row-key="version"
              dense
            >
              <template #cell-version="{ row }">
                <span class="version-number">v{{ row.version }}</span>
              </template>
              <template #cell-status="{ row }">
                <StatusBadge
                  :tone="row.status === 'ACTIVE' ? 'success' : 'neutral'"
                  :dot="false"
                  :label="row.status === 'ACTIVE' ? '当前' : row.status"
                />
              </template>
              <template #cell-createdAt="{ row }">
                <span class="version-date">{{ formatDate(row.createdAt) }}</span>
              </template>
              <template #cell-note="{ row }">
                <span class="version-note" :title="row.note || ''">{{ row.note || '—' }}</span>
              </template>
              <template #cell-actions="{ row }">
                <Button
                  variant="secondary"
                  size="sm"
                  :disabled="row.status === 'ACTIVE'"
                  @click="activateVersion(row.version)"
                >
                  回滚
                </Button>
              </template>
              <template #empty>
                <EmptyState
                  title="尚无自定义版本"
                  description="尚未发布过自定义版本，当前使用默认模板。"
                />
              </template>
            </DataTable>
          </template>
        </div>

        <footer class="editor-footer">
          <div class="editor-footer__state">
            <StatusBadge
              :tone="!dirty ? 'neutral' : !canSubmit ? 'danger' : 'warning'"
              :dot="dirty"
              :label="!dirty ? '无未保存修改' : !canSubmit ? '模板未通过校验' : '有未发布的修改'"
            />
            <span>{{ detail.customized ? `当前 v${detail.activeVersion}` : '当前为默认模板' }}</span>
          </div>
          <div class="editor-footer__actions">
            <Button
              variant="ghost"
              size="sm"
              :disabled="!detail.customized || publishing"
              @click="resetPrompt"
            >
              恢复默认
            </Button>
            <Button
              variant="primary"
              size="sm"
              :loading="publishing"
              :disabled="!canPublish"
              @click="publishPrompt"
            >
              发布并生效
            </Button>
          </div>
        </footer>
      </div>

      <EmptyState
        v-else
        title="选择一个 Prompt 模板"
        description="左侧选择一个 Prompt 模板开始编辑。"
      />
    </SplitPane>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { promptAdminApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useToast } from '@/composables/useToast'
import { missingPlaceholders, unknownPlaceholders } from '@/utils/promptTemplate'
import { formatDate as formatDateValue } from '@/utils/format'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import SplitPane from '@/components/admin/SplitPane.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import TextField from '@/ui/TextField.vue'
import TextArea from '@/ui/TextArea.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'
import CodeBlock from '@/ui/CodeBlock.vue'
import DataTable from '@/ui/DataTable.vue'

const toast = useToast()

const summaries = ref([])
const selectedKey = ref('')
const detail = ref(null)
const editorContent = ref('')
const note = ref('')
const variablesText = ref('')
const previewResult = ref(null)
const query = ref('')
const activeTab = ref('edit')

const loadingList = ref(false)
const detailLoading = ref(false)
const previewing = ref(false)
const publishing = ref(false)
const listError = ref('')
const detailError = ref('')
let listRequestId = 0
let detailRequestId = 0

const tabs = [
  { value: 'edit', label: '编辑' },
  { value: 'preview', label: '预览' },
  { value: 'versions', label: '版本' }
]

const versionColumns = [
  { key: 'version', label: '版本', width: 70, mono: true },
  { key: 'status', label: '状态', width: 90 },
  { key: 'createdAt', label: '日期', width: 140, secondary: true },
  { key: 'note', label: '说明' },
  { key: 'actions', label: '', width: 84, align: 'center' }
]

const selectedSummary = computed(() => {
  return summaries.value.find((summary) => summary.key === selectedKey.value) || null
})

const filteredSummaries = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return summaries.value
  return summaries.value.filter((summary) => {
    return `${summary.label || ''} ${summary.key || ''}`.toLowerCase().includes(keyword)
  })
})

const missingRequired = computed(() =>
  missingPlaceholders(editorContent.value, detail.value?.requiredVariables || [])
)
const unknownVars = computed(() =>
  unknownPlaceholders(editorContent.value, detail.value?.allowedVariables || [])
)
const hasPlaceholderIssue = computed(() => missingRequired.value.length > 0 || unknownVars.value.length > 0)
const canSubmit = computed(
  () =>
    editorContent.value.trim().length > 0 &&
    missingRequired.value.length === 0 &&
    unknownVars.value.length === 0
)
const dirty = computed(() => Boolean(detail.value) && editorContent.value !== (detail.value.content || ''))
const canPublish = computed(() => canSubmit.value && dirty.value)

function formatDate(value) {
  return value ? formatDateValue(value, { withTime: true }) : '-'
}

onMounted(loadSummaries)

async function loadSummaries() {
  const requestId = ++listRequestId
  loadingList.value = true
  listError.value = ''
  try {
    const response = await promptAdminApi.list()
    if (requestId !== listRequestId) return
    summaries.value = response.data || []
    if (!selectedKey.value && summaries.value.length) {
      await selectPrompt(summaries.value[0].key)
    }
  } catch (error) {
    if (requestId !== listRequestId) return
    listError.value = error.message || '加载 Prompt 列表失败'
  } finally {
    if (requestId === listRequestId) {
      loadingList.value = false
    }
  }
}

async function selectPrompt(key) {
  if (!key) return
  const requestId = ++detailRequestId
  selectedKey.value = key
  detailLoading.value = true
  detailError.value = ''
  previewResult.value = null
  activeTab.value = 'edit'
  try {
    const response = await promptAdminApi.get(key)
    if (requestId !== detailRequestId || selectedKey.value !== key) return
    applyDetail(response.data)
  } catch (error) {
    if (requestId !== detailRequestId || selectedKey.value !== key) return
    detail.value = null
    detailError.value = error.message || '加载 Prompt 详情失败'
  } finally {
    if (requestId === detailRequestId) {
      detailLoading.value = false
    }
  }
}

function applyDetail(nextDetail) {
  detail.value = nextDetail
  editorContent.value = nextDetail?.content || ''
  note.value = ''
  variablesText.value = buildSampleVariables(nextDetail?.allowedVariables || [])
}

function buildSampleVariables(names) {
  if (!names.length) return ''
  const sample = {}
  names.forEach((name) => {
    sample[name] = `示例 ${name}`
  })
  return JSON.stringify(sample, null, 2)
}

async function refreshDetail(key = selectedKey.value) {
  if (!key) return
  const response = await promptAdminApi.get(key)
  if (key !== selectedKey.value) return
  applyDetail(response.data)
}

async function previewPrompt() {
  const key = selectedKey.value
  const variables = parseVariables()
  if (!key || variables === null) return

  previewing.value = true
  try {
    const response = await promptAdminApi.preview(key, {
      content: editorContent.value,
      variables
    })
    if (key === selectedKey.value) {
      previewResult.value = response.data
    }
  } catch (error) {
    toast.error(error.message || '预览失败')
  } finally {
    previewing.value = false
  }
}

async function publishPrompt() {
  const key = selectedKey.value
  if (!key) return
  const content = editorContent.value
  const publishNote = note.value.trim() || null
  publishing.value = true
  try {
    const response = await promptAdminApi.publish(key, { content, note: publishNote })
    toast.success(`已发布 v${response.data?.version ?? ''}`)
    await loadSummaries()
    if (key === selectedKey.value) {
      await refreshDetail(key)
    }
  } catch (error) {
    toast.error(error.message || '发布失败')
  } finally {
    publishing.value = false
  }
}

async function activateVersion(version) {
  const key = selectedKey.value
  if (!key) return
  const ok = await confirm({
    title: '回滚 Prompt',
    message: `确定回滚到 v${version}？当前版本会归档。`,
    confirmText: '回滚',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await promptAdminApi.activate(key, version)
    toast.success(`已回滚到 v${version}`)
    await loadSummaries()
    if (key === selectedKey.value) {
      await refreshDetail(key)
    }
  } catch (error) {
    toast.error(error.message || '回滚失败')
  }
}

async function resetPrompt() {
  const key = selectedKey.value
  if (!key) return
  const ok = await confirm({
    title: '恢复默认',
    message: '确定恢复默认模板？当前自定义版本会归档，可随时回滚。',
    confirmText: '恢复默认',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await promptAdminApi.reset(key)
    toast.success('已恢复默认模板')
    await loadSummaries()
    if (key === selectedKey.value) {
      await refreshDetail(key)
    }
  } catch (error) {
    toast.error(error.message || '恢复默认失败')
  }
}

function parseVariables() {
  const text = variablesText.value.trim()
  if (!text) return {}

  try {
    const parsed = JSON.parse(text)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw new Error('variables must be a JSON object')
    }
    return parsed
  } catch {
    toast.error('预览变量必须是 JSON 对象')
    return null
  }
}
</script>

<style scoped>
.prompt-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-2);
}

.prompt-list-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
  padding: 8px 10px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.prompt-list-toolbar :deep(.ui-field) {
  flex: 1;
}

.prompt-list-count {
  flex: none;
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.prompt-list-body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 8px;
}

.prompt-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  width: 100%;
  padding: 9px 10px;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard);
}

.prompt-item:hover {
  background: var(--surface-2);
}

.prompt-item.is-active {
  background: var(--accent-soft);
  border-color: color-mix(in srgb, var(--accent) 18%, transparent);
  box-shadow: var(--elevation-inset-accent);
}

.prompt-item__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.prompt-item__top strong {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.prompt-item__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--status-success);
}

.prompt-item__key {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.prompt-item__meta {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.prompt-editor {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

.editor-loading {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 16px 20px;
}

.editor-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex: none;
  padding: 14px 20px 0;
}

.editor-head__copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.editor-head__copy h2 {
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.editor-head__copy code {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.editor-head__badges {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.editor-tabs {
  flex: none;
  padding: 12px 20px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.editor-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px 20px 24px;
}

.placeholder-panel {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 10px 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.placeholder-panel.has-issue {
  border-color: color-mix(in srgb, var(--status-warning) 35%, transparent);
  background: var(--status-warning-soft);
}

.placeholder-line {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: var(--text-xs);
  color: var(--content-muted);
}

.placeholder-name {
  min-width: 28px;
  color: var(--content-secondary);
}

.placeholder-line code {
  padding: 1px 6px;
  border-radius: var(--radius-xs);
  background: var(--accent-soft);
  color: var(--accent);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.placeholder-line em {
  color: var(--content-muted);
  font-style: normal;
}

.placeholder-warning {
  margin: 0;
  color: var(--status-warning);
  font-size: var(--text-xs);
}

.prompt-content-input {
  min-height: 340px;
  font-family: var(--font-mono);
  font-size: var(--text-base);
  line-height: 1.7;
}

.preview-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.preview-head strong {
  color: var(--content-primary);
  font-size: var(--text-base);
}

.preview-head span,
.preview-actions span {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.preview-variables-input {
  font-family: var(--font-mono);
  font-size: var(--text-base);
}

.preview-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.preview-result {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.preview-warning {
  margin: 0;
  color: var(--status-warning);
  font-size: var(--text-sm);
}

.version-number {
  color: var(--content-primary);
  font-family: var(--font-mono);
  font-size: var(--text-sm);
}

.version-date {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.version-note {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-secondary);
  font-size: var(--text-sm);
}

.editor-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex: none;
  padding: 10px 20px;
  border-top: 1px solid var(--stroke-subtle);
  background: var(--surface-2);
}

.editor-footer__state {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.editor-footer__state > span {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.editor-footer__actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

@media (max-width: 900px) {
  .editor-head {
    padding: 12px 14px 0;
  }

  .editor-tabs {
    padding: 10px 14px;
  }

  .editor-body {
    padding: 12px 14px 18px;
  }

  .editor-footer {
    flex-wrap: wrap;
    padding: 10px 14px;
  }

  .prompt-list-toolbar {
    padding: 8px;
  }
}
</style>