<template>
  <section ref="settingsPage" class="settings-page">
    <div class="settings-header">
      <PageHeader title="设置" />
      <Segmented v-model="activeTab" class="settings-tabs" :options="settingsTabs" label="设置分类">
        <template #default="{ option }">
          <Icon :name="option.icon" :size="18" />{{ option.label }}
        </template>
      </Segmented>
    </div>
    <div
      id="settings-panel"
      class="settings-body"
      role="tabpanel"
      :aria-labelledby="`settings-tab-${activeTab}`"
    >
      <template v-if="activeTab === 'general'">
        <section class="settings-section">
          <h2>个人资料</h2>
          <div class="profile-row">
            <Skeleton v-if="loading" :rows="2" />
            <div v-else-if="error" class="ui-error-banner" role="alert">
              <span class="ui-error-banner__text">{{ error }}</span>
              <div class="ui-error-banner__actions">
                <Button variant="secondary" size="sm" @click="loadProfile">重试</Button>
              </div>
            </div>
            <div v-else-if="profile" class="profile-identity">
              <Avatar :name="profile.username" :size="52" />
              <div class="profile-copy">
                <div class="profile-name-line">
                  <strong>{{ profile.username }}</strong>
                  <StatusBadge
                    :label="isAdminProfile ? '管理员' : '普通用户'"
                    :tone="isAdminProfile ? 'accent' : 'neutral'"
                    :dot="false"
                  />
                </div>
                <span>用户 ID {{ profile.userId ?? profile.id ?? '—' }}</span>
              </div>
            </div>
            <Button class="logout-button" :loading="loggingOut" @click="handleLogout">
              <template #icon><Icon name="logout" :size="16" /></template>
              退出登录
            </Button>
          </div>
        </section>

        <section class="settings-section">
          <header class="settings-section__head">
            <h2>外观</h2>
            <span v-if="theme === 'auto'" class="settings-caption">
              <Icon :name="resolvedTheme === 'dark' ? 'moon' : 'sun'" :size="16" />
              系统当前为{{ resolvedTheme === 'dark' ? '暗色' : '亮色' }}
            </span>
          </header>
          <Segmented
            class="theme-picker"
            :model-value="theme"
            :options="themeOptions"
            label="主题模式"
            @update:model-value="setTheme"
          >
            <template #default="{ option, selected }">
              <span class="theme-preview" aria-hidden="true">
                <span v-for="mode in option.modes" :key="mode" class="preview-window" :class="mode">
                  <span class="preview-sidebar"></span>
                  <span class="preview-chat"></span>
                </span>
              </span>
              <span class="theme-label">
                {{ option.label }}
                <span class="theme-check" aria-hidden="true">
                  <Icon v-if="selected" name="check" :size="14" />
                </span>
              </span>
            </template>
          </Segmented>
        </section>

        <details class="about">
          <summary>
            <BrandMark :size="22" />
            关于 Ragent
            <Icon class="about-chevron" name="chevron-down" :size="18" />
          </summary>
          <div class="about-copy">
            <strong>Ragent 智能知识助手</strong>
            <p>Vue 3、Spring Boot、PostgreSQL 和 pgvector</p>
          </div>
        </details>
      </template>

      <section v-else-if="activeTab === 'keys' && isAdmin" class="settings-section">
        <header class="settings-section__head">
          <h2>API Key</h2>
          <IconButton
            label="刷新 API Key 列表"
            :disabled="keysLoading || creatingKey || revokingKeyId !== null"
            @click="loadApiKeys"
          >
            <Icon name="refresh" :size="18" />
          </IconButton>
        </header>
        <p class="settings-description">用于调用 OpenAI 兼容接口，密钥仅在创建时完整显示一次。</p>
        <div class="settings-section__content">
          <form class="key-create-form" @submit.prevent="handleCreateKey">
            <TextField
              v-model="newKeyName"
              placeholder="密钥名称"
              aria-label="API Key 名称"
              maxlength="100"
              :disabled="creatingKey"
            />
            <SelectMenu
              v-model="newKeyExpiryDays"
              :options="expiryOptions"
              label="有效期"
              :disabled="creatingKey"
            />
            <Button
              type="submit"
              variant="primary"
              :loading="creatingKey"
              :disabled="!newKeyName.trim() || keysLoading || revokingKeyId !== null"
            >
              <template #icon><Icon name="plus" :size="16" /></template>
              生成密钥
            </Button>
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
                <strong :title="row.name">{{ row.name }}</strong>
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
                :disabled="creatingKey || revokingKeyId !== null"
                @click="handleRevokeKey(row)"
              >
                吊销
              </Button>
            </template>

            <template #empty>
              <EmptyState title="暂无 API Key">
                <template #icon><Icon name="key" :size="22" /></template>
              </EmptyState>
            </template>
          </DataTable>
        </div>
      </section>

      <section v-else class="settings-section">
        <header class="settings-section__head">
          <h2>长期记忆</h2>
          <span v-if="!memoriesError" class="settings-caption" role="status">
            <template v-if="memoriesLoading">正在加载…</template>
            <template v-else-if="memoryFilter.trim()">匹配 {{ visibleMemories.length }} 条</template>
            <template v-else>共 {{ memories.length }} 条</template>
          </span>
          <IconButton label="刷新长期记忆" :disabled="memoriesLoading || deletingMemoryId !== null" @click="loadMemories">
            <Icon name="refresh" :size="18" />
          </IconButton>
        </header>
        <p class="settings-description">助手会在后续对话中参考这些偏好与事实。</p>
        <div class="settings-section__content">
          <div v-if="memories.length || memoryFilter" class="memory-search">
            <Icon name="search" :size="18" />
            <TextField
              ref="memorySearch"
              v-model="memoryFilter"
              placeholder="搜索记忆"
              aria-label="搜索记忆"
              clearable
              @keydown.esc="clearMemorySearch"
            />
          </div>

          <div v-if="memoriesError" class="ui-error-banner" role="alert">
            <span class="ui-error-banner__text">{{ memoriesError }}</span>
            <div class="ui-error-banner__actions">
              <Button variant="secondary" size="sm" @click="loadMemories">重试</Button>
            </div>
          </div>

          <Skeleton v-else-if="memoriesLoading" :rows="3" />

          <div v-else-if="visibleMemories.length" class="memory-list">
            <article v-for="item in visibleMemories" :key="item.id" class="memory-item">
              <div class="memory-item__main">
                <p class="memory-item__content">{{ item.content }}</p>
                <div class="memory-item__meta">
                  <Chip :tone="item.memoryType === 'preference' ? 'accent' : 'info'">
                    {{ memoryTypeLabel(item.memoryType) }}
                  </Chip>
                  <span>更新于 {{ formatDate(item.updatedAt || item.createdAt, { withTime: true }) }}</span>
                  <span v-if="item.lastUsedAt">最近使用 {{ formatDate(item.lastUsedAt) }}</span>
                </div>
              </div>
              <Button
                variant="ghost"
                size="sm"
                class="memory-delete"
                :loading="deletingMemoryId === item.id"
                :disabled="deletingMemoryId !== null"
                @click="handleDeleteMemory(item)"
              >
                <template #icon><Icon name="trash" :size="15" /></template>
                删除
              </Button>
            </article>
          </div>

          <EmptyState v-else-if="memoryFilter.trim()" title="没有匹配的记忆" :illustration="searchArt">
            <template #action>
              <Button size="sm" @click="clearMemorySearch">清空搜索</Button>
            </template>
          </EmptyState>
          <EmptyState v-else title="暂无长期记忆" :illustration="libraryArt" />
        </div>
      </section>
    </div>
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { apiKeyApi, authApi, memoryApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useTheme } from '@/composables/useTheme'
import { useToast } from '@/composables/useToast'
import { isAdminRole, tokenStore } from '@/utils/auth'
import { formatDate } from '@/utils/format'
import BrandMark from '@/components/brand/BrandMark.vue'
import libraryArt from '@/assets/paper-library.webp'
import searchArt from '@/assets/paper-search.webp'
import PageHeader from '@/ui/PageHeader.vue'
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
const memoryFilter = ref('')
const memorySearch = ref(null)

const expiryOptions = [
  { value: '30', label: '30 天后过期' },
  { value: '90', label: '90 天后过期' },
  { value: '365', label: '1 年后过期' },
  { value: 'never', label: '永不过期' }
]

const keyColumns = [
  { key: 'name', label: '名称 / 前缀' },
  { key: 'status', label: '状态', width: 92 },
  { key: 'lastUsedAt', label: '最近使用', width: 164 },
  { key: 'expiresAt', label: '过期时间', width: 136 },
  { key: 'actions', label: '操作', width: 84, align: 'right' }
]

const themeOptions = [
  { value: 'auto', label: '跟随系统', modes: ['light', 'dark'] },
  { value: 'light', label: '亮色', modes: ['light'] },
  { value: 'dark', label: '暗色', modes: ['dark'] }
]

const isAdminProfile = computed(() => isAdminRole(profile.value?.role))
const isAdmin = computed(() => isAdminRole(tokenStore.getUser()?.role))

const settingsPage = ref(null)
const activeTab = ref('general')
const settingsTabs = computed(() => {
  const tabs = [
    { value: 'general', label: '常规', icon: 'settings' },
    { value: 'memory', label: '长期记忆', icon: 'layers' }
  ]
  if (isAdmin.value) tabs.push({ value: 'keys', label: 'API Key', icon: 'key' })
  return tabs.map(tab => ({ ...tab, tabId: `settings-tab-${tab.value}`, panelId: 'settings-panel' }))
})

watch(activeTab, () => {
  settingsPage.value?.scrollTo(0, 0)
})

function clearMemorySearch(event) {
  if (event.isComposing || event.keyCode === 229) return
  memoryFilter.value = ''
  memorySearch.value?.focus()
}

const visibleMemories = computed(() => {
  const keyword = memoryFilter.value.trim().toLowerCase()
  if (!keyword) return memories.value
  return memories.value.filter((item) =>
    `${memoryTypeLabel(item.memoryType)} ${item.content}`.toLowerCase().includes(keyword)
  )
})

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
  if (days === 'never') return null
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
  if (!name || creatingKey.value || keysLoading.value || revokingKeyId.value !== null) return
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
    if (createdSecret.value?.id === row.id) createdSecret.value = null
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
  container: settings / inline-size;
  height: 100%;
  overflow-y: auto;
  background: var(--surface-1);
}

.settings-header,
.settings-body {
  max-width: 916px;
  margin-inline: auto;
  padding-inline: clamp(16px, 4cqi, 40px);
}

.settings-header {
  position: sticky;
  top: 0;
  z-index: var(--z-sticky);
  background: var(--surface-1);
}

.settings-header .page-header {
  padding: 36px 0 18px;
  border: 0;
}

.settings-header :deep(.page-header__title) {
  font-size: var(--text-title);
  letter-spacing: 0;
}

.settings-tabs,
.theme-picker {
  display: flex;
  padding: 0;
  border: 0;
  border-radius: 0;
  background: transparent;
}

.settings-tabs {
  gap: clamp(18px, 4cqi, 34px);
  border-bottom: 1px solid var(--stroke-default);
}

.settings-tabs :deep(.ui-segmented__item) {
  display: flex;
  align-items: center;
  gap: 7px;
  height: 46px;
  padding: 0 2px;
  margin-bottom: -1px;
  border-radius: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  box-shadow: none;
  font-size: var(--text-body);
  white-space: nowrap;
}

.settings-tabs :deep(.ui-segmented__item.is-active) {
  color: var(--accent);
  border-color: currentColor;
  font-weight: var(--weight-semibold);
}

.settings-body {
  padding-bottom: 40px;
}

.settings-section {
  padding-block: 28px 32px;
}

.settings-section + .settings-section,
.about {
  border-top: 1px solid var(--stroke-subtle);
}

.settings-section__head,
.settings-caption {
  display: flex;
  align-items: center;
  gap: 6px;
}

.settings-section__head {
  justify-content: space-between;
}

.settings-section h2 {
  flex: 1;
  color: var(--content-primary);
  font-size: var(--text-subhead);
  font-weight: var(--weight-semibold);
}

.settings-caption,
.settings-description,
.about-copy p {
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.65;
}

.settings-description {
  margin-top: 4px;
}

.settings-section__content {
  margin-top: 20px;
}

.theme-picker {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: clamp(8px, 2cqi, 20px);
  margin-top: 16px;
}

.theme-picker :deep(.ui-segmented__item) {
  min-width: 0;
  height: auto;
  padding: 5px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-1);
  box-shadow: none;
  color: var(--content-secondary);
  font-size: var(--text-base);
  transition: border-color var(--dur-hover), background var(--dur-hover);
}

.theme-picker :deep(.ui-segmented__item:hover) {
  border-color: var(--stroke-strong);
  background: var(--surface-2);
}

.theme-picker :deep(.ui-segmented__item.is-active) {
  border-color: var(--accent);
  box-shadow: inset 0 0 0 1px var(--accent);
  color: var(--accent);
  font-weight: var(--weight-semibold);
}

.theme-preview {
  position: relative;
  display: block;
  overflow: hidden;
  aspect-ratio: 2;
  border-radius: var(--radius-sm);
  border: 1px solid var(--stroke-subtle);
}

/* 预览固定展示目标主题，跟随系统时叠放亮暗两层。 */
.preview-window {
  --preview-paper: #fff;
  --preview-rail: #f2f5fb;
  --preview-blue: #3459e6;
  --preview-line: #c9d3e7;
  --preview-border: #dde4f1;
  position: absolute;
  inset: 0;
  display: grid;
  grid-template-columns: 23% 1fr;
  background: var(--preview-paper);
}

.preview-window.dark {
  --preview-paper: #171b26;
  --preview-rail: #10131c;
  --preview-blue: #94afff;
  --preview-line: #505b73;
  --preview-border: #343c50;
}

.preview-window + .preview-window {
  clip-path: polygon(65% 0, 100% 0, 100% 100%, 40% 100%);
}

.preview-sidebar {
  border-right: 1px solid var(--preview-border);
  background:
    url('/favicon.svg') 18% 9% / 23% auto no-repeat,
    linear-gradient(var(--preview-blue) 0 0) center 29% / 74% 8% no-repeat,
    linear-gradient(var(--preview-line) 0 0) 24% 47% / 46% 3% no-repeat,
    linear-gradient(var(--preview-line) 0 0) 32% 57% / 60% 3% no-repeat,
    linear-gradient(var(--preview-line) 0 0) 24% 67% / 46% 3% no-repeat,
    var(--preview-rail);
}

.preview-chat {
  position: relative;
  background:
    url('@/assets/paper-plane.webp') center 22% / 42% auto no-repeat,
    linear-gradient(var(--preview-line) 0 0) center 55% / 35% 4% no-repeat;
}

.preview-chat::after {
  content: '';
  position: absolute;
  inset: 67% 12% 12%;
  background:
    radial-gradient(circle at center, var(--preview-blue) 45%, transparent 50%) 97% center / 12% 76% no-repeat,
    linear-gradient(var(--preview-line) 0 0) 10% center / 33% 14% no-repeat;
  border-radius: clamp(2px, .7cqi, 7px);
  border: 1px solid var(--preview-border);
}

.theme-label,
.theme-check {
  display: flex;
  align-items: center;
}

.theme-label {
  justify-content: space-between;
  padding: 10px 9px 5px;
}

.theme-check {
  justify-content: center;
  width: 17px;
  height: 17px;
  border-radius: 50%;
  border: 1px solid var(--stroke-strong);
}

.is-active .theme-check {
  border-color: var(--accent);
  background: var(--accent);
  color: var(--accent-contrast);
}

.about summary {
  display: flex;
  align-items: center;
  gap: 10px;
  cursor: pointer;
  min-height: 64px;
  color: var(--content-secondary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
  list-style: none;
}

.about summary::-webkit-details-marker {
  display: none;
}

.about summary:hover {
  color: var(--accent);
}

.about-chevron {
  margin-left: auto;
}

.about[open] .about-chevron {
  transform: rotate(180deg);
}

.about-copy {
  padding-left: 32px;
}

.about-copy p {
  margin-top: 4px;
}

.key-create-form {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 152px auto;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
}

.key-create-form :deep(.ui-btn) {
  height: 36px;
}

.settings-section__content :deep(.ui-table-wrap) {
  padding: 0;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
}

.settings-section__content :deep(.ui-table__td),
.settings-section__content :deep(.ui-table__th) {
  padding-inline: 10px;
}

.settings-section__content :deep(.ui-table__th) {
  height: 40px;
  letter-spacing: 0;
  background: var(--surface-2);
}

.settings-section__content :deep(.ui-table__th:last-child) {
  padding-right: 17px;
}

.settings-section__content :deep(.ui-table__td) {
  padding-block: 10px;
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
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
  overflow-wrap: anywhere;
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

.memory-search {
  position: relative;
  margin-bottom: 12px;
}

.memory-search > .ui-icon {
  position: absolute;
  z-index: 1;
  top: 9px;
  left: 12px;
  pointer-events: none;
  color: var(--content-muted);
}

.memory-search :deep(.ui-field__input) {
  padding-left: 38px;
}

.memory-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding-block: 16px;
}

.memory-item + .memory-item {
  border-top: 1px solid var(--stroke-subtle);
}

.memory-item .memory-delete {
  flex: none;
}

.memory-item .memory-delete:hover {
  color: var(--status-danger);
  background: var(--status-danger-soft);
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
  font-size: var(--text-md);
  line-height: 1.6;
  word-break: break-word;
}

.profile-row,
.profile-identity {
  display: flex;
  align-items: center;
  min-width: 0;
  gap: 14px;
}

.profile-row {
  justify-content: space-between;
  margin-top: 16px;
}

.profile-identity :deep(.ui-avatar) {
  background: var(--accent);
  color: var(--accent-contrast);
}

.logout-button {
  flex: none;
}

.logout-button:hover {
  color: var(--status-danger);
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
  overflow-wrap: anywhere;
}

.profile-copy > span {
  color: var(--content-muted);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.about-copy strong {
  font-weight: var(--weight-medium);
  font-size: var(--text-md);
}

@container settings (max-width: 680px) {
  .settings-header .page-header {
    padding-block: 22px 10px;
  }

  .settings-section {
    padding-block: 22px 24px;
  }

  .theme-label {
    padding: 8px 5px 3px;
  }
}

@container settings (max-width: 700px) {
  .settings-section__content :deep(.ui-table colgroup) {
    display: none;
  }

  .settings-section__content :deep(.ui-table thead) {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip-path: inset(50%);
  }

  .settings-section__content :deep(.ui-table),
  .settings-section__content :deep(.ui-table tbody) {
    display: block;
  }

  .settings-section__content :deep(.ui-table__row) {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto auto;
    align-items: center;
    padding: 14px;
    gap: 6px 10px;
  }

  .settings-section__content :deep(.ui-table__row + .ui-table__row) {
    border-top: 1px solid var(--stroke-subtle);
  }

  .settings-section__content :deep(.ui-table .ui-table__td) {
    height: auto;
    padding: 0;
    border: 0;
  }

  .settings-section__content :deep([data-column="actions"]) {
    grid-area: 1 / 3;
  }

  .settings-section__content :deep(.ui-table__td:is([data-column="lastUsedAt"], [data-column="expiresAt"])) {
    display: flex;
    justify-content: space-between;
    grid-column: 1 / -1;
    color: var(--content-secondary);
    font-size: var(--text-xs);
    font-variant-numeric: tabular-nums;
  }

  .settings-section__content :deep(.ui-table__td:is([data-column="lastUsedAt"], [data-column="expiresAt"]))::before {
    content: attr(data-label);
    color: var(--content-muted);
  }
}

@container settings (max-width: 540px) {
  .key-create-form {
    grid-template-columns: minmax(0, 1fr) auto;
  }

  .key-create-form :deep(.ui-field) {
    grid-column: 1 / -1;
  }

  .theme-picker :deep(.ui-segmented__item) {
    padding: 3px 3px 5px;
    border-radius: var(--radius-md);
    font-size: var(--text-xs);
  }

  .theme-preview {
    aspect-ratio: 1.55;
    border-radius: var(--radius-xs);
  }

  .theme-label {
    padding-inline: 4px;
  }

  .theme-check {
    width: 15px;
    height: 15px;
  }

  .profile-row,
  .profile-identity {
    gap: 10px;
  }

  .profile-copy {
    flex-flow: row wrap;
    align-items: center;
    gap: 4px 6px;
  }

  .profile-name-line {
    display: contents;
  }

  .profile-name-line strong {
    flex-basis: 100%;
    font-size: var(--text-body);
  }

  .logout-button {
    padding-inline: 9px;
  }

  .memory-item {
    gap: 4px;
  }

  .memory-item__meta {
    gap: 4px 8px;
  }

  .secret-callout__value code {
    flex-basis: 100%;
  }
}

@container settings (max-width: 380px) {
  .settings-tabs :deep(.ui-segmented__item) {
    gap: 4px;
    font-size: var(--text-sm);
    padding-inline: 0;
  }

  .theme-label {
    padding-inline: 2px;
  }

  .theme-check {
    width: 13px;
    height: 13px;
  }

  .profile-row,
  .profile-identity {
    gap: 8px;
  }

  .logout-button {
    padding-inline: 6px;
  }
}
</style>
