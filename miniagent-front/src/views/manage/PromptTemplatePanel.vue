<template>
  <section class="prompt-page">
    <aside class="prompt-list">
      <header class="prompt-list-header">
        <span>Prompt 模板</span>
        <small>{{ summaries.length }} 个可配置项</small>
      </header>

      <div v-if="loadingList" class="prompt-list-loading">
        <el-skeleton :rows="5" animated />
      </div>

      <div v-else class="prompt-list-body">
        <button
          v-for="summary in summaries"
          :key="summary.key"
          type="button"
          class="prompt-item"
          :class="{ active: selectedKey === summary.key }"
          @click="selectPrompt(summary.key)"
        >
          <div class="prompt-item-top">
            <strong>{{ summary.label }}</strong>
            <el-tag v-if="summary.customized" size="small" type="success" effect="plain">
              v{{ summary.activeVersion }}
            </el-tag>
            <el-tag v-else size="small" type="info" effect="plain">默认</el-tag>
          </div>
          <code>{{ summary.key }}</code>
          <span v-if="summary.updatedAt" class="prompt-item-time">
            更新于 {{ formatDate(summary.updatedAt) }}
          </span>
        </button>
      </div>
    </aside>

    <section v-loading="detailLoading" class="prompt-editor">
      <template v-if="detail">
        <header class="editor-header">
          <div class="editor-heading">
            <h2>{{ detail.label }}</h2>
            <code>{{ detail.key }}</code>
          </div>
          <div class="editor-status">
            <el-tag v-if="detail.customized" type="success" effect="plain">
              当前 v{{ detail.activeVersion }}
            </el-tag>
            <el-tag v-else type="info" effect="plain">使用默认模板</el-tag>
            <el-button :disabled="!detail.customized" @click="resetPrompt">恢复默认</el-button>
          </div>
        </header>

        <div class="placeholder-hints">
          <span>
            必需占位符：
            <code v-for="name in detail.requiredVariables" :key="`req-${name}`">{{ name }}</code>
            <em v-if="!detail.requiredVariables.length">无</em>
          </span>
          <span>
            允许占位符：
            <code v-for="name in detail.allowedVariables" :key="`allow-${name}`">{{ name }}</code>
            <em v-if="!detail.allowedVariables.length">无</em>
          </span>
        </div>

        <el-input
          v-model="editorContent"
          class="template-editor"
          type="textarea"
          :autosize="{ minRows: 14, maxRows: 28 }"
          placeholder="在这里编辑 Prompt 模板。"
        />

        <p v-if="missingRequired.length" class="editor-warning">
          缺少必需占位符：{{ missingRequired.join('、') }}，发布前请补齐。
        </p>
        <p v-if="unknownVars.length" class="editor-warning">
          不允许的占位符：{{ unknownVars.join('、') }}，请检查拼写或改为允许的变量。
        </p>

        <div class="editor-actions">
          <el-input v-model="note" maxlength="200" placeholder="变更说明（可选）" />
          <el-button :loading="previewing" :disabled="!canSubmit" @click="previewPrompt">
            预览
          </el-button>
          <el-button
            type="primary"
            :loading="publishing"
            :disabled="!canSubmit"
            @click="publishPrompt"
          >
            发布并生效
          </el-button>
        </div>

        <section class="preview-section">
          <div class="preview-header">
            <strong>预览变量</strong>
            <small>JSON 对象；未提供的变量会以空串渲染并列出</small>
          </div>
          <el-input
            v-model="variablesText"
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 5 }"
            placeholder='例如：{"question":"项目支持哪些文档格式？"}'
          />
          <div v-if="previewResult" class="preview-output">
            <div class="preview-output-header">
              <span>渲染结果</span>
              <small v-if="previewResult.missingVariables.length">
                缺失变量：{{ previewResult.missingVariables.join('、') }}
              </small>
            </div>
            <pre>{{ previewResult.rendered }}</pre>
          </div>
        </section>

        <section class="version-section">
          <div class="version-header">
            <strong>版本历史</strong>
            <small>{{ detail.versions.length }} 个版本</small>
          </div>
          <div v-if="detail.versions.length" class="version-list">
            <div v-for="version in detail.versions" :key="version.version" class="version-row">
              <div class="version-main">
                <strong>v{{ version.version }}</strong>
                <el-tag size="small" :type="version.status === 'ACTIVE' ? 'success' : 'info'" effect="plain">
                  {{ version.status }}
                </el-tag>
                <span v-if="version.note" class="version-note">{{ version.note }}</span>
              </div>
              <div class="version-meta">
                <small>{{ formatDate(version.createdAt) }}</small>
                <el-button
                  v-if="version.status !== 'ACTIVE'"
                  size="small"
                  @click="activateVersion(version.version)"
                >
                  回滚到此版本
                </el-button>
              </div>
            </div>
          </div>
          <p v-else class="version-empty">尚未发布过自定义版本，当前使用默认模板。</p>
        </section>
      </template>

      <div v-else-if="!detailLoading" class="prompt-empty">
        左侧选择一个 Prompt 模板开始编辑。
      </div>
    </section>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { promptAdminApi } from '@/api'
import { missingPlaceholders, unknownPlaceholders } from '@/utils/promptTemplate'

const summaries = ref([])
const selectedKey = ref('')
const detail = ref(null)
const editorContent = ref('')
const note = ref('')
const variablesText = ref('')
const previewResult = ref(null)

const loadingList = ref(false)
const detailLoading = ref(false)
const previewing = ref(false)
const publishing = ref(false)

const missingRequired = computed(() =>
  missingPlaceholders(editorContent.value, detail.value?.requiredVariables || [])
)
const unknownVars = computed(() =>
  unknownPlaceholders(editorContent.value, detail.value?.allowedVariables || [])
)
const canSubmit = computed(
  () =>
    editorContent.value.trim().length > 0 &&
    missingRequired.value.length === 0 &&
    unknownVars.value.length === 0
)

onMounted(loadSummaries)

async function loadSummaries() {
  loadingList.value = true
  try {
    const response = await promptAdminApi.list()
    summaries.value = response.data || []
    if (!selectedKey.value && summaries.value.length) {
      await selectPrompt(summaries.value[0].key)
    }
  } catch (error) {
    ElMessage.error(error.message || '加载 Prompt 列表失败')
  } finally {
    loadingList.value = false
  }
}

async function selectPrompt(key) {
  selectedKey.value = key
  detailLoading.value = true
  previewResult.value = null
  try {
    const response = await promptAdminApi.get(key)
    applyDetail(response.data)
  } catch (error) {
    detail.value = null
    ElMessage.error(error.message || '加载 Prompt 详情失败')
  } finally {
    detailLoading.value = false
  }
}

function applyDetail(nextDetail) {
  detail.value = nextDetail
  editorContent.value = nextDetail?.content || ''
  note.value = ''
  variablesText.value = buildSampleVariables(nextDetail?.allowedVariables || [])
}

function buildSampleVariables(names) {
  if (!names.length) {
    return ''
  }
  const sample = {}
  names.forEach((name) => {
    sample[name] = `示例 ${name}`
  })
  return JSON.stringify(sample, null, 2)
}

async function refreshDetail() {
  if (!selectedKey.value) {
    return
  }
  const response = await promptAdminApi.get(selectedKey.value)
  applyDetail(response.data)
}

async function previewPrompt() {
  const variables = parseVariables()
  if (variables === null) {
    return
  }
  previewing.value = true
  try {
    const response = await promptAdminApi.preview(selectedKey.value, {
      content: editorContent.value,
      variables,
    })
    previewResult.value = response.data
  } catch (error) {
    ElMessage.error(error.message || '预览失败')
  } finally {
    previewing.value = false
  }
}

async function publishPrompt() {
  publishing.value = true
  try {
    const response = await promptAdminApi.publish(selectedKey.value, {
      content: editorContent.value,
      note: note.value.trim() || null,
    })
    ElMessage.success(`已发布 v${response.data?.version ?? ''}`)
    await Promise.all([refreshDetail(), loadSummaries()])
  } catch (error) {
    ElMessage.error(error.message || '发布失败')
  } finally {
    publishing.value = false
  }
}

async function activateVersion(version) {
  try {
    await ElMessageBox.confirm(`确定回滚到 v${version}？当前版本会归档。`, '回滚 Prompt', {
      type: 'warning',
      confirmButtonText: '回滚',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await promptAdminApi.activate(selectedKey.value, version)
    ElMessage.success(`已回滚到 v${version}`)
    await Promise.all([refreshDetail(), loadSummaries()])
  } catch (error) {
    ElMessage.error(error.message || '回滚失败')
  }
}

async function resetPrompt() {
  try {
    await ElMessageBox.confirm('确定恢复默认模板？当前自定义版本会归档，可随时回滚。', '恢复默认', {
      type: 'warning',
      confirmButtonText: '恢复默认',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await promptAdminApi.reset(selectedKey.value)
    ElMessage.success('已恢复默认模板')
    await Promise.all([refreshDetail(), loadSummaries()])
  } catch (error) {
    ElMessage.error(error.message || '恢复默认失败')
  }
}

function parseVariables() {
  const text = variablesText.value.trim()
  if (!text) {
    return {}
  }
  try {
    const parsed = JSON.parse(text)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw new Error('variables must be a JSON object')
    }
    return parsed
  } catch {
    ElMessage.error('预览变量必须是 JSON 对象')
    return null
  }
}

function formatDate(value) {
  if (!value) {
    return '-'
  }
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString('zh-CN')
}
</script>

<style scoped>
.prompt-page {
  height: 100%;
  min-height: 0;
  display: flex;
  gap: var(--shell-gap);
  padding: var(--content-padding);
}

.prompt-list {
  width: 280px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  box-shadow: var(--shadow-xs);
  overflow: hidden;
}

.prompt-list-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-light);
}

.prompt-list-header span {
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  color: var(--text-primary);
}

.prompt-list-header small {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.prompt-list-loading {
  padding: 16px;
}

.prompt-list-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.prompt-item {
  display: flex;
  flex-direction: column;
  gap: 5px;
  width: 100%;
  padding: 10px 12px;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  cursor: pointer;
  text-align: left;
  font-family: inherit;
  transition: background var(--transition-fast), border-color var(--transition-fast);
}

.prompt-item:hover {
  background: var(--bg-surface-muted);
}

.prompt-item.active {
  background: var(--primary-soft);
  border-color: var(--border-medium);
}

.prompt-item-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.prompt-item-top strong {
  font-size: var(--text-base);
  color: var(--text-primary);
}

.prompt-item code {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.prompt-item-time {
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.prompt-editor {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 16px;
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  box-shadow: var(--shadow-xs);
}

.editor-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.editor-heading h2 {
  margin: 0 0 4px;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--text-primary);
}

.editor-heading code {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.editor-status {
  display: flex;
  align-items: center;
  gap: 8px;
}

.placeholder-hints {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.placeholder-hints code {
  margin-right: 4px;
  padding: 1px 5px;
  border-radius: var(--radius-xs);
  background: var(--bg-chip);
  font-family: var(--font-mono);
  color: var(--primary-strong);
}

.placeholder-hints em {
  color: var(--text-muted);
  font-style: normal;
}

.template-editor :deep(textarea) {
  font-family: var(--font-mono);
  font-size: var(--text-sm);
  line-height: 1.6;
}

.editor-warning {
  margin: 0;
  color: var(--danger-color);
  font-size: var(--text-xs);
}

.editor-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.editor-actions :deep(.el-input) {
  flex: 1;
}

.preview-section,
.version-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
}

.preview-header,
.version-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.preview-header strong,
.version-header strong {
  font-size: var(--text-md);
  color: var(--text-primary);
}

.preview-header small,
.version-header small {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.preview-output {
  border: 1px solid var(--border-light);
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
  overflow: hidden;
}

.preview-output-header {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--border-light);
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.preview-output pre {
  margin: 0;
  padding: 12px;
  max-height: 260px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--text-primary);
}

.version-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.version-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 10px;
  border: 1px solid var(--border-light);
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
}

.version-main,
.version-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.version-main strong {
  font-family: var(--font-mono);
  font-size: var(--text-sm);
  color: var(--text-primary);
}

.version-note {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.version-meta small {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.version-empty,
.prompt-empty {
  margin: 0;
  padding: 18px;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

@media (max-width: 1080px) {
  .prompt-page {
    flex-direction: column;
  }

  .prompt-list {
    width: auto;
    max-height: 220px;
  }
}
</style>