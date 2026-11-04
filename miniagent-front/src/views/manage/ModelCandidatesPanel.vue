<template>
  <section class="models-page">
    <header class="models-header">
      <div class="header-copy">
        <h1>模型候选</h1>
        <p>
          仅管理 Chat 模型（primary / utility / judge）；Embedding / Rerank 继续走 env。
          密钥只保存 AES-GCM 密文，列表只展示掩码。
        </p>
      </div>
      <div class="header-actions">
        <el-button :loading="loading" @click="loadData">刷新</el-button>
        <el-button :loading="reloading" @click="doReload">重新加载路由</el-button>
        <el-button type="primary" @click="openCreate">新增候选</el-button>
      </div>
    </header>

    <div v-if="reloadResult" class="reload-banner" :class="reloadResult.source">
      <strong>路由已重载</strong>
      <span>
        来源 {{ reloadResult.source }} · primary {{ reloadResult.primaryCount }}
        <template v-if="reloadResult.roleCounts && Object.keys(reloadResult.roleCounts).length">
          · 角色
          <code v-for="(count, role) in reloadResult.roleCounts" :key="role">
            {{ role }}={{ count }}
          </code>
        </template>
      </span>
      <span v-if="reloadResult.warnings?.length" class="banner-warning">
        {{ reloadResult.warnings.join('；') }}
      </span>
    </div>

    <el-table v-loading="loading" :data="rows" class="models-table" empty-text="还没有 DB 模型候选">
      <el-table-column label="角色" width="110">
        <template #default="{ row }">
          <el-tag size="small" effect="plain" :type="roleTagType(row.role)">
            {{ roleLabel(row.role) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="provider" label="Provider" min-width="130" />
      <el-table-column prop="model" label="Model" min-width="150" />
      <el-table-column prop="baseUrl" label="Base URL" min-width="230" show-overflow-tooltip />
      <el-table-column label="API Key" width="140">
        <template #default="{ row }">
          <code>{{ row.apiKeyMask || '-' }}</code>
        </template>
      </el-table-column>
      <el-table-column prop="priority" label="优先级" width="80" align="right" />
      <el-table-column label="启用" width="80">
        <template #default="{ row }">
          <el-tag size="small" :type="row.enabled ? 'success' : 'info'" effect="plain">
            {{ row.enabled ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="熔断" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="circuitTagType(row.provider)" effect="plain">
            {{ circuitState(row.provider) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button size="small" @click="openEdit(row)">编辑</el-button>
          <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑模型候选' : '新增模型候选'"
      width="560px"
      destroy-on-close
    >
      <el-form label-position="top" class="candidate-form">
        <el-form-item label="角色">
          <el-select v-model="form.role" class="full-width">
            <el-option label="primary · 主链路" value="primary" />
            <el-option label="utility · 查询改写/压缩/记忆" value="utility" />
            <el-option label="judge · 评估" value="judge" />
          </el-select>
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="Provider">
            <el-input v-model="form.provider" placeholder="例如 minimax" />
          </el-form-item>
          <el-form-item label="Model">
            <el-input v-model="form.model" placeholder="例如 MiniMax-M2.7" />
          </el-form-item>
        </div>
        <el-form-item label="Base URL">
          <el-input v-model="form.baseUrl" placeholder="https://api.example.com/v1" />
        </el-form-item>
        <el-form-item :label="editingId ? 'API Key（留空保留原密钥）' : 'API Key'">
          <el-input
            v-model="form.apiKey"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="editingId ? '留空则保留当前密钥' : 'sk-...'"
          />
        </el-form-item>
        <el-checkbox v-if="editingId" v-model="form.clearApiKey">
          清除当前密钥（保存后该候选无 key，重载时会跳过）
        </el-checkbox>
        <div class="form-grid">
          <el-form-item label="优先级（数字越小越优先）">
            <el-input-number v-model="form.priority" :min="1" :max="10000" controls-position="right" />
          </el-form-item>
          <el-form-item label="启用">
            <el-switch v-model="form.enabled" />
          </el-form-item>
        </div>
      </el-form>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="save">保存</el-button>
        </div>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { modelAdminApi } from '@/api'
import {
  buildCandidatePayload,
  candidateToForm,
  emptyCandidateForm
} from '@/utils/modelCandidate'

const rows = ref([])
const healthItems = ref([])
const loading = ref(false)
const saving = ref(false)
const reloading = ref(false)
const reloadResult = ref(null)

const dialogVisible = ref(false)
const editingId = ref(null)
const form = reactive(emptyCandidateForm())

const healthByProvider = computed(() => {
  const map = {}
  healthItems.value.forEach((item) => {
    map[item.provider] = item.circuitState
  })
  return map
})

onMounted(loadData)

async function loadData() {
  loading.value = true
  try {
    const [listResponse, healthResponse] = await Promise.all([
      modelAdminApi.list(),
      modelAdminApi.health()
    ])
    rows.value = listResponse.data || []
    healthItems.value = healthResponse.data?.items || []
  } catch (error) {
    ElMessage.error(error.message || '加载模型候选失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, emptyCandidateForm())
  dialogVisible.value = true
}

function openEdit(row) {
  editingId.value = row.id
  Object.assign(form, candidateToForm(row))
  dialogVisible.value = true
}

async function save() {
  if (!form.provider.trim() || !form.baseUrl.trim() || !form.model.trim()) {
    ElMessage.warning('请填写 provider、baseUrl 与 model')
    return
  }
  if (!editingId.value && !form.apiKey.trim()) {
    ElMessage.warning('新增候选必须填写 API Key')
    return
  }
  saving.value = true
  try {
    const payload = buildCandidatePayload(form, { isEdit: Boolean(editingId.value) })
    if (editingId.value) {
      await modelAdminApi.update(editingId.value, payload)
      ElMessage.success('候选已更新')
    } else {
      await modelAdminApi.create(payload)
      ElMessage.success('候选已创建')
    }
    dialogVisible.value = false
    await loadData()
    await doReload()
  } catch (error) {
    ElMessage.error(error.message || '保存模型候选失败')
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      `删除候选 ${row.provider} / ${row.model}？删除后需重新加载路由才生效。`,
      '删除模型候选',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await modelAdminApi.delete(row.id)
    ElMessage.success('候选已删除')
    await loadData()
    await doReload()
  } catch (error) {
    ElMessage.error(error.message || '删除模型候选失败')
  }
}

async function doReload() {
  reloading.value = true
  try {
    const response = await modelAdminApi.reload()
    reloadResult.value = response.data
    ElMessage.success(`路由已重载（来源 ${response.data?.source || '-'}）`)
    await loadData()
  } catch (error) {
    ElMessage.error(error.message || '重载模型路由失败')
  } finally {
    reloading.value = false
  }
}

function roleLabel(role) {
  return { primary: 'primary', utility: 'utility', judge: 'judge' }[role] || role
}

function roleTagType(role) {
  return role === 'primary' ? 'danger' : role === 'utility' ? 'success' : 'warning'
}

function circuitState(provider) {
  return healthByProvider.value[provider] || 'CLOSED'
}

function circuitTagType(provider) {
  const state = circuitState(provider)
  return state === 'OPEN' ? 'danger' : state === 'HALF_OPEN' ? 'warning' : 'success'
}
</script>

<style scoped>
.models-page {
  height: 100%;
  min-height: 0;
  overflow-y: auto;
  padding: var(--content-padding);
}

.models-header {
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
  max-width: 720px;
  color: var(--text-muted);
  font-size: var(--text-sm);
  line-height: 1.6;
}

.header-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.reload-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 14px;
  margin-bottom: 12px;
  padding: 10px 14px;
  border: 1px solid var(--border-light);
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.reload-banner strong {
  color: var(--text-primary);
}

.reload-banner code {
  margin-left: 4px;
  font-family: var(--font-mono);
  color: var(--primary-strong);
}

.reload-banner.mixed {
  border-color: var(--border-medium);
  background: var(--primary-soft);
}

.banner-warning {
  color: var(--warning-color);
}

.models-table {
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  overflow: hidden;
}

.models-table :deep(.el-table__inner-wrapper::before) {
  display: none;
}

.candidate-form {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.full-width {
  width: 100%;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 900px) {
  .models-header {
    flex-direction: column;
  }

  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>