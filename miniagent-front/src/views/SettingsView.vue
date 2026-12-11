<template>
  <section class="settings-page">
    <AdminPageHeader title="设置" description="管理你的账号信息、外观与登录状态" />

    <div class="settings-body">
      <section class="settings-section">
        <header class="settings-section__head">
          <h2>个人资料</h2>
          <span>账号信息只读，暂不支持在线修改</span>
        </header>

        <div class="settings-section__content">
        <div v-if="loading" class="settings-loading">
          <Skeleton :rows="4" />
        </div>

        <div v-else-if="error" class="ui-error-banner" role="alert">
          <span class="ui-error-banner__text">{{ error }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="loadProfile">重试</Button>
          </div>
        </div>

        <div v-else-if="profile" class="profile-row">
          <Avatar :name="profile.username" :size="56" />
          <div class="profile-copy">
            <div class="profile-name-line">
              <strong>{{ profile.username }}</strong>
              <StatusBadge
                :label="isAdminProfile ? '管理员' : '普通用户'"
                :tone="isAdminProfile ? 'accent' : 'neutral'"
                :dot="false"
              />
            </div>
            <span>个人知识库与对话数据按账号隔离</span>
          </div>
        </div>

        <DescriptionList v-if="profile && !loading && !error" :items="profileItems" dense />
        </div>
      </section>

      <section class="settings-section">
        <header class="settings-section__head">
          <h2>外观</h2>
          <span>跟随系统时会随操作系统自动切换</span>
        </header>
        <div class="settings-section__content">
          <div class="appearance-row">
            <Segmented
              :model-value="theme"
              :options="themeOptions"
              label="主题模式"
              @update:model-value="setTheme"
            />
            <span class="appearance-meta">
              当前显示：{{ resolvedTheme === 'dark' ? '暗色' : '亮色' }}
            </span>
          </div>
        </div>
      </section>

      <section v-if="isAdmin" class="settings-section">
        <header class="settings-section__head">
          <h2>API Key</h2>
          <span>用于 `/v1` OpenAI 兼容接口鉴权；明文仅在创建时返回一次</span>
        </header>
        <div class="settings-section__content settings-section__content--wide">
          <form class="key-create-form" @submit.prevent="handleCreateKey">
            <TextField
              v-model="newKeyName"
              class="key-create-name"
              placeholder="例如：本地脚本 / CI 评测"
              aria-label="API Key 名称"
              maxlength="100"
            />
            <SelectMenu
              v-model="newKeyExpiryDays"
              class="key-create-expiry"
              :options="expiryOptions"
              label="有效期"
            />
            <Button
              type="submit"
              variant="primary"
              size="sm"
              :loading="creatingKey"
              :disabled="!newKeyName.trim()"
            >
              生成密钥
            </Button>
            <IconButton label="刷新 API Key 列表" :disabled="keysLoading" @click="loadApiKeys">
              <Icon name="refresh" :size="15" />
            </IconButton>
          </form>

          <div v-if="createdSecret" class="secret-callout" role="status">
            <div class="secret-callout__copy">
              <strong>已生成新密钥（{{ createdSecret.name }}）</strong>
              <span>请立即复制保存，关闭或刷新页面后将无法再次查看原文。</span>
            </div>
            <div class="secret-callout__value">
              <code class="mono">{{ createdSecret.apiKey }}</code>
              <Button variant="secondary" size="sm" @click="copyCreatedSecret">复制</Button>
              <Button variant="ghost" size="sm" @click="createdSecret = null">收起</Button>
            </div>
          </div>

          <div v-if="keysError" class="ui-error-banner" role="alert">
            <span class="ui-error-banner__text">{{ keysError }}</span>
            <div class="ui-error-banner__actions">
              <Button variant="secondary" size="sm" @click="loadApiKeys">重试</Button>
            </div>
          </div>

          <DataTable
            v-else
            :columns="keyColumns"
            :rows="apiKeys"
            :loading="keysLoading"
            row-key="id"
            dense
          >
            <template #cell-name="{ row }">
              <div class="key-name-cell">
                <strong>{{ row.name }}</strong>
                <span class="mono key-prefix">{{ row.keyPrefix }}…</span>
              </div>
            </template>

            <template #cell-status="{ row }">
              <StatusBadge :label="apiKeyStatus(row).label" :tone="apiKeyStatus(row).tone" />
            </template>

            <template #cell-lastUsedAt="{ row }">
              <span>{{ formatDate(row.lastUsedAt, { withTime: true }) }}</span>
            </template>

            <template #cell-expiresAt="{ row }">
              <span>{{ row.expiresAt ? formatDate(row.expiresAt) : '永不过期' }}</span>
            </template>

            <template #cell-actions="{ row }">
              <Button
                v-if="!row.revokedAt"
                variant="ghost"
                size="sm"
                :loading="revokingKeyId === row.id"
                @click="handleRevokeKey(row)"
              >
                吊销
              </Button>
              <span v-else class="key-revoked-tag">已吊销</span>
            </template>

            <template #empty>
              <EmptyState title="暂无 API Key" description="生成一个密钥后，即可通过 `/v1/chat/completions` 调用你的知识库。" />
            </template>
          </DataTable>
        </div>
      </section>

      <section class="settings-section">
        <header class="settings-section__head">
          <h2>长期记忆</h2>
          <span>系统从对话中提取的个人偏好与事实，可随时查看或删除</span>
        </header>
        <div class="settings-section__content settings-section__content--wide">
          <div class="memory-toolbar">
            <span class="memory-count">共 {{ memories.length }} 条记忆</span>
            <IconButton label="刷新长期记忆" :disabled="memoriesLoading" @click="loadMemories">
              <Icon name="refresh" :size="15" />
            </IconButton>
          </div>

          <div v-if="memoriesError" class="ui-error-banner" role="alert">
            <span class="ui-error-banner__text">{{ memoriesError }}</span>
            <div class="ui-error-banner__actions">
              <Button variant="secondary" size="sm" @click="loadMemories">重试</Button>
            </div>
          </div>

          <Skeleton v-else-if="memoriesLoading" :rows="3" />

          <div v-else-if="memories.length" class="memory-list">
            <article v-for="item in memories" :key="item.id" class="memory-item">
              <div class="memory-item__main">
                <div class="memory-item__meta">
                  <Chip :tone="item.memoryType === 'preference' ? 'accent' : 'info'">
                    {{ memoryTypeLabel(item.memoryType) }}
                  </Chip>
                  <span>更新于 {{ formatDate(item.updatedAt || item.createdAt, { withTime: true }) }}</span>
                  <span v-if="item.lastUsedAt">最近使用 {{ formatDate(item.lastUsedAt) }}</span>
                </div>
                <p class="memory-item__content">{{ item.content }}</p>
              </div>
              <Button
                variant="ghost"
                size="sm"
                :loading="deletingMemoryId === item.id"
                @click="handleDeleteMemory(item)"
              >
                删除
              </Button>
            </article>
          </div>

          <EmptyState
            v-else
            title="暂无长期记忆"
            description="在开启记忆抽取的对话中提到长期偏好或背景事实后，会自动沉淀到这里。"
          />
        </div>
      </section>

      <section class="settings-section">
        <header class="settings-section__head">
          <h2>会话与账号</h2>
          <span>退出后需要重新输入用户名和密码</span>
        </header>
        <div class="settings-section__content">
          <div class="account-row">
            <p>退出登录只会清除本地会话凭证，不会删除你的知识库与消息记录。</p>
            <Button variant="danger" size="sm" :loading="loggingOut" @click="handleLogout">
              退出登录
            </Button>
          </div>
        </div>
      </section>

      <section class="settings-section">
        <header class="settings-section__head">
          <h2>关于</h2>
          <span>构建信息与运行环境</span>
        </header>
        <div class="settings-section__content">
          <DescriptionList :items="aboutItems" dense />
        </div>
      </section>
    </div>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { apiKeyApi, authApi, memoryApi } from '@/api'
import packageInfo from '../../package.json'
import { confirm } from '@/composables/useConfirm'
import { useTheme } from '@/composables/useTheme'
import { useToast } from '@/composables/useToast'
import { tokenStore } from '@/utils/auth'
import { formatDate } from '@/utils/format'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Avatar from '@/ui/Avatar.vue'
import Button from '@/ui/Button.vue'
import Chip from '@/ui/Chip.vue'
import DataTable from '@/ui/DataTable.vue'
import EmptyState from '@/ui/EmptyState.vue'
import Icon from '@/ui/Icon.vue'
import IconButton from '@/ui/IconButton.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import TextField from '@/ui/TextField.vue'
import DescriptionList from '@/ui/DescriptionList.vue'

const router = useRouter()
const toast = useToast()
const { theme, resolvedTheme, setTheme } = useTheme()

const profile = ref(null)
const loading = ref(false)
const error = ref('')
const loggingOut = ref(false)

const apiKeys = ref([])
const keysLoading = ref(false)
const keysError = ref('')
const newKeyName = ref('')
const newKeyExpiryDays = ref('90')
const creatingKey = ref(false)
const revokingKeyId = ref(null)
const createdSecret = ref(null)

const memories = ref([])
const memoriesLoading = ref(false)
const memoriesError = ref('')
const deletingMemoryId = ref(null)

const expiryOptions = [
  { value: '30', label: '30 天后过期' },
  { value: '90', label: '90 天后过期' },
  { value: '365', label: '1 年后过期' },
  { value: '', label: '永不过期' }
]

const keyColumns = [
  { key: 'name', label: '名称 / 前缀' },
  { key: 'status', label: '状态', width: 92 },
  { key: 'lastUsedAt', label: '最近使用', width: 140, secondary: true },
  { key: 'expiresAt', label: '过期时间', width: 112, secondary: true },
  { key: 'actions', label: '', width: 76, align: 'right' }
]

const themeOptions = [
  { value: 'auto', label: '跟随系统' },
  { value: 'light', label: '亮色' },
  { value: 'dark', label: '暗色' }
]

const isAdminProfile = computed(() => profile.value?.role === 'admin')
const isAdmin = computed(() => tokenStore.getUser()?.role === 'admin')

const profileItems = computed(() => {
  const user = profile.value
  if (!user) return []
  return [
    { label: '用户 ID', value: user.userId ?? '—', mono: true },
    { label: '用户名', value: user.username || '—' },
    { label: '角色', value: user.role === 'admin' ? '管理员' : '普通用户' }
  ]
})

const aboutItems = [
  { label: '产品', value: 'Ragent · 智能知识助手' },
  { label: '版本', value: packageInfo.version || '—', mono: true },
  { label: '技术栈', value: 'Vue 3 · Spring Boot · PostgreSQL + pgvector' }
]

async function loadProfile() {
  loading.value = true
  error.value = ''
  try {
    const result = await authApi.me()
    profile.value = result.data || null
  } catch (loadError) {
    if (!tokenStore.isLoggedIn()) {
      router.replace('/login')
      return
    }
    error.value = loadError.message || '加载个人资料失败'
  } finally {
    loading.value = false
  }
}

function buildExpiresAt(days) {
  if (!days) return null
  const date = new Date(Date.now() + Number(days) * 24 * 60 * 60 * 1000)
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function apiKeyStatus(key) {
  if (key.revokedAt) return { label: '已吊销', tone: 'neutral' }
  if (key.expiresAt && new Date(key.expiresAt).getTime() <= Date.now()) {
    return { label: '已过期', tone: 'warning' }
  }
  return { label: '有效', tone: 'success' }
}

function memoryTypeLabel(type) {
  const normalized = String(type || '').toLowerCase()
  if (normalized === 'preference') return '偏好'
  if (normalized === 'fact') return '事实'
  return type || '记忆'
}

async function loadApiKeys() {
  keysLoading.value = true
  keysError.value = ''
  try {
    const result = await apiKeyApi.list()
    apiKeys.value = result.data || []
  } catch (loadError) {
    keysError.value = loadError.message || '加载 API Key 列表失败'
  } finally {
    keysLoading.value = false
  }
}

async function handleCreateKey() {
  const name = newKeyName.value.trim()
  if (!name || creatingKey.value) return
  creatingKey.value = true
  try {
    const result = await apiKeyApi.create({
      name,
      expiresAt: buildExpiresAt(newKeyExpiryDays.value)
    })
    createdSecret.value = result.data || null
    newKeyName.value = ''
    toast.success('已生成 API Key')
    await loadApiKeys()
  } catch (createError) {
    toast.error(createError.message || '生成 API Key 失败')
  } finally {
    creatingKey.value = false
  }
}

async function copyCreatedSecret() {
  const raw = createdSecret.value?.apiKey
  if (!raw) return
  try {
    await navigator.clipboard.writeText(raw)
    toast.success('已复制密钥')
  } catch {
    toast.error('复制失败，请手动选中复制')
  }
}

async function handleRevokeKey(row) {
  const ok = await confirm({
    title: '吊销 API Key',
    message: `确定吊销“${row.name}”（${row.keyPrefix}…）吗？吊销后立即失效且不可恢复。`,
    confirmText: '吊销',
    tone: 'danger'
  })
  if (!ok) return

  revokingKeyId.value = row.id
  try {
    await apiKeyApi.revoke(row.id)
    toast.success('API Key 已吊销')
    await loadApiKeys()
  } catch (revokeError) {
    toast.error(revokeError.message || '吊销 API Key 失败')
  } finally {
    revokingKeyId.value = null
  }
}

async function loadMemories() {
  memoriesLoading.value = true
  memoriesError.value = ''
  try {
    const result = await memoryApi.list()
    memories.value = result.data || []
  } catch (loadError) {
    memoriesError.value = loadError.message || '加载长期记忆失败'
  } finally {
    memoriesLoading.value = false
  }
}

async function handleDeleteMemory(item) {
  const ok = await confirm({
    title: '删除长期记忆',
    message: '删除后该条记忆将不再注入后续对话上下文。',
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  deletingMemoryId.value = item.id
  try {
    await memoryApi.delete(item.id)
    memories.value = memories.value.filter((entry) => entry.id !== item.id)
    toast.success('已删除记忆')
  } catch (deleteError) {
    toast.error(deleteError.message || '删除记忆失败')
  } finally {
    deletingMemoryId.value = null
  }
}

async function handleLogout() {
  const ok = await confirm({
    title: '退出登录',
    message: '退出后需要重新输入用户名和密码。',
    confirmText: '退出',
    tone: 'danger'
  })
  if (!ok) return

  loggingOut.value = true
  try {
    await authApi.logout()
  } catch {
    /* 服务端失败也允许清理本地凭证 */
  }
  tokenStore.clear()
  loggingOut.value = false
  router.replace('/login')
}

onMounted(() => {
  loadProfile()
  // API Key 仅管理员可见/可用；普通用户不请求该接口，避免无意义 403
  if (isAdmin.value) loadApiKeys()
  loadMemories()
})
</script>

<style scoped>
.settings-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

.settings-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  width: 100%;
  padding: 4px 28px 56px;
}

.settings-section {
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr);
  gap: 16px 32px;
  align-items: start;
  padding: 24px 0 26px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.settings-section:last-child {
  border-bottom: 0;
}

.settings-section__head {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-top: 2px;
}

.settings-section__head h2 {
  color: var(--content-primary);
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.settings-section__head span {
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.55;
}

.settings-section__content {
  min-width: 0;
  max-width: 560px;
}

.settings-section__content--wide {
  max-width: 760px;
}

.key-create-form {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.key-create-name {
  flex: 1 1 220px;
}

.key-create-expiry {
  width: 148px;
}

.secret-callout {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 14px;
  margin-bottom: 12px;
  border: 1px solid color-mix(in srgb, var(--status-success) 32%, transparent);
  border-radius: var(--radius-sm);
  background: var(--status-success-soft);
}

.secret-callout__copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.secret-callout__copy strong {
  color: var(--content-primary);
  font-size: var(--text-base);
}

.secret-callout__copy span {
  color: var(--content-secondary);
  font-size: var(--text-xs);
}

.secret-callout__value {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.secret-callout__value code {
  flex: 1;
  min-width: 0;
  padding: 6px 8px;
  border-radius: var(--radius-xs);
  background: var(--surface-1);
  color: var(--content-primary);
  font-size: var(--text-xs);
  word-break: break-all;
}

.key-name-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.key-name-cell strong {
  color: var(--content-primary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.key-prefix {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.key-revoked-tag {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.memory-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
}

.memory-count {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.memory-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.memory-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.memory-item__main {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.memory-item__meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.memory-item__content {
  margin: 0;
  color: var(--content-primary);
  font-size: var(--text-base);
  line-height: 1.6;
  word-break: break-word;
}

.settings-loading {
  padding: 6px 0;
}

.profile-row {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 14px;
}

.profile-copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.profile-name-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.profile-name-line strong {
  color: var(--content-primary);
  font-size: var(--text-subhead);
  font-weight: var(--weight-semibold);
}

.profile-copy > span {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.appearance-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.appearance-meta {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.account-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.account-row p {
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.6;
}

@media (max-width: 820px) {
  .settings-body {
    padding: 0 16px 40px;
  }

  .settings-section {
    grid-template-columns: minmax(0, 1fr);
    gap: 12px;
    padding: 20px 0 22px;
  }

  .settings-section__content {
    max-width: none;
  }

  .account-row {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
