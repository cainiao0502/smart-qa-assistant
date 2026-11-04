<template>
  <section class="retrieval-page">
    <header class="retrieval-header">
      <div class="header-copy">
        <h1>检索配置</h1>
        <p>按知识库覆盖全局检索参数；未覆盖的字段继续继承 <code>app.rag.*</code>。</p>
      </div>
      <div class="header-actions">
        <el-select
          v-model="selectedKbId"
          class="kb-select"
          placeholder="选择知识库"
          :disabled="!kbs.length"
          @change="loadConfig"
        >
          <el-option v-for="kb in kbs" :key="kb.id" :label="kb.name" :value="kb.id" />
        </el-select>
        <el-button :disabled="!selectedKbId" :loading="loading" @click="loadConfig">刷新</el-button>
        <el-button
          type="primary"
          :disabled="!config || !selectedKbId"
          :loading="saving"
          @click="save"
        >
          保存
        </el-button>
        <el-button :disabled="!config?.overrides" @click="reset">恢复全部继承</el-button>
      </div>
    </header>

    <div v-if="!kbs.length" class="retrieval-empty">
      当前账号还没有可管理的知识库。
    </div>
    <div v-else-if="!selectedKbId" class="retrieval-empty">
      请选择一个知识库。
    </div>

    <div v-else v-loading="loading" class="retrieval-body">
      <template v-if="config">
        <section class="config-card">
          <header class="card-header">
            <div>
              <h2>KB 级覆盖</h2>
              <p>勾选「继承全局」时提交 null，后端按全局默认解析。</p>
            </div>
            <el-tag v-if="config.overrides" type="success" effect="plain">已配置</el-tag>
            <el-tag v-else type="info" effect="plain">全部继承</el-tag>
          </header>

          <div class="config-list">
            <div v-for="field in fields" :key="field.key" class="config-row">
              <div class="row-label">
                <span>{{ field.label }}</span>
                <el-checkbox v-model="inherit[field.key]">继承全局</el-checkbox>
              </div>
              <div class="row-control">
                <el-input-number
                  v-if="field.type === 'number'"
                  v-model="form[field.key]"
                  :min="field.min"
                  :max="field.max"
                  :step="field.step"
                  :precision="field.precision ?? 0"
                  :disabled="inherit[field.key]"
                  controls-position="right"
                />
                <el-switch v-else v-model="form[field.key]" :disabled="inherit[field.key]" />
                <span class="global-hint">全局：{{ formatConfigValue(config.global[field.key]) }}</span>
              </div>
            </div>
          </div>
        </section>

        <section class="effective-card">
          <header class="card-header">
            <div>
              <h2>当前生效值</h2>
              <p>请求显式 topK / scoreThreshold 仍会覆盖这里的值。</p>
            </div>
          </header>
          <div class="effective-grid">
            <div v-for="field in fields" :key="`effective-${field.key}`" class="effective-item">
              <span>{{ field.label }}</span>
              <strong>{{ formatConfigValue(config.effective[field.key]) }}</strong>
            </div>
          </div>
          <p v-if="config.overrides?.updatedAt" class="updated-at">
            上次更新：{{ formatDate(config.overrides.updatedAt) }}
          </p>
        </section>
      </template>
    </div>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { kbApi, kbRetrievalApi } from '@/api'
import {
  buildFormState,
  buildInheritState,
  buildRetrievalPayload,
  formatConfigValue
} from '@/utils/retrievalConfig'

const fields = [
  { key: 'topK', label: '召回条数 topK', type: 'number', min: 1, max: 20, step: 1 },
  {
    key: 'scoreThreshold',
    label: '融合分下限 scoreThreshold',
    type: 'number',
    min: 0,
    max: 1,
    step: 0.05,
    precision: 2
  },
  { key: 'queryRewriteEnabled', label: '查询改写', type: 'boolean' },
  { key: 'vectorEnabled', label: '向量通道', type: 'boolean' },
  { key: 'keywordEnabled', label: '关键词通道', type: 'boolean' },
  {
    key: 'keywordMinScore',
    label: '关键词最低分',
    type: 'number',
    min: 0,
    max: 1,
    step: 0.01,
    precision: 2
  },
  { key: 'diversityMaxPerDoc', label: '每文档席位上限', type: 'number', min: 0, max: 10, step: 1 },
  { key: 'rerankEnabled', label: '重排', type: 'boolean' },
  { key: 'candidateMultiplier', label: '候选倍数', type: 'number', min: 1, max: 10, step: 1 },
  { key: 'crossEncoderEnabled', label: 'Cross-Encoder', type: 'boolean' },
  {
    key: 'crossEncoderMinFusedScore',
    label: 'CE 融合分阈值',
    type: 'number',
    min: 0,
    max: 1,
    step: 0.01,
    precision: 2
  },
  { key: 'contextExpansionEnabled', label: '上下文扩展', type: 'boolean' },
  { key: 'contextExpansionWindow', label: '扩展窗口', type: 'number', min: 0, max: 5, step: 1 }
]

const kbs = ref([])
const selectedKbId = ref(null)
const config = ref(null)
const form = reactive({})
const inherit = reactive({})
const loading = ref(false)
const saving = ref(false)

onMounted(loadKbs)

async function loadKbs() {
  try {
    const response = await kbApi.list()
    kbs.value = response.data || []
    if (kbs.value.length) {
      selectedKbId.value = kbs.value[0].id
      await loadConfig()
    }
  } catch (error) {
    ElMessage.error(error.message || '加载知识库失败')
  }
}

async function loadConfig() {
  if (!selectedKbId.value) {
    return
  }
  loading.value = true
  try {
    const response = await kbRetrievalApi.get(selectedKbId.value)
    config.value = response.data
    Object.assign(inherit, buildInheritState(fields, response.data?.overrides || {}))
    Object.assign(form, buildFormState(fields, response.data?.overrides || {}, response.data?.global || {}))
  } catch (error) {
    config.value = null
    ElMessage.error(error.message || '加载检索配置失败')
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!config.value || !selectedKbId.value) {
    return
  }
  saving.value = true
  try {
    await kbRetrievalApi.update(
      selectedKbId.value,
      buildRetrievalPayload(fields, form, inherit)
    )
    ElMessage.success('检索配置已保存')
    await loadConfig()
  } catch (error) {
    ElMessage.error(error.message || '保存检索配置失败')
  } finally {
    saving.value = false
  }
}

async function reset() {
  try {
    await ElMessageBox.confirm('确定删除该知识库的全部检索覆盖？所有字段将继承全局。', '恢复继承', {
      type: 'warning',
      confirmButtonText: '恢复继承',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  try {
    await kbRetrievalApi.reset(selectedKbId.value)
    ElMessage.success('已恢复全部继承')
    await loadConfig()
  } catch (error) {
    ElMessage.error(error.message || '重置检索配置失败')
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
.retrieval-page {
  height: 100%;
  min-height: 0;
  overflow-y: auto;
  padding: var(--content-padding);
}

.retrieval-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 14px;
}

.header-copy h1 {
  margin: 0 0 4px;
  font-family: var(--font-serif);
  font-size: var(--text-2xl);
  color: var(--text-primary);
}

.header-copy p {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.header-copy code {
  font-family: var(--font-mono);
  color: var(--primary-strong);
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.kb-select {
  width: 240px;
}

.retrieval-body {
  display: grid;
  grid-template-columns: minmax(0, 1.3fr) minmax(260px, 0.7fr);
  gap: var(--shell-gap);
  align-items: start;
}

.config-card,
.effective-card {
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  box-shadow: var(--shadow-xs);
  padding: 16px;
}

.card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.card-header h2 {
  margin: 0 0 4px;
  font-size: var(--text-lg);
  color: var(--text-primary);
}

.card-header p {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.config-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.config-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 8px 10px;
  border: 1px solid var(--border-light);
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
}

.row-label {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.row-label > span {
  font-size: var(--text-sm);
  color: var(--text-primary);
}

.row-control {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.global-hint {
  min-width: 72px;
  color: var(--text-muted);
  font-size: var(--text-xs);
  text-align: right;
}

.effective-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.effective-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
}

.effective-item span {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.effective-item strong {
  color: var(--text-primary);
  font-family: var(--font-mono);
  font-size: var(--text-sm);
}

.updated-at {
  margin: 12px 0 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.retrieval-empty {
  padding: 24px;
  border: 1px dashed var(--border-light);
  border-radius: var(--radius-md);
  color: var(--text-muted);
  font-size: var(--text-sm);
}

@media (max-width: 1080px) {
  .retrieval-body {
    grid-template-columns: 1fr;
  }

  .retrieval-header {
    flex-direction: column;
  }
}
</style>