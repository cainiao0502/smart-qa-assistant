<template>
  <section class="users-page">
    <AdminPageHeader
      title="用户管理"
      description="调整角色或停用账号会结束该用户的登录会话。"
    >
      <template #actions>
        <TextField
          v-model="query"
          class="users-search"
          placeholder="搜索用户名"
          clearable
          aria-label="搜索用户名"
          @enter="applySearch"
        />
        <Button variant="secondary" size="sm" :disabled="loading" @click="applySearch">搜索</Button>
        <IconButton label="刷新用户列表" :disabled="loading" @click="load">
          <Icon name="refresh" :size="15" />
        </IconButton>
      </template>
    </AdminPageHeader>

    <div class="users-body">
      <div v-if="error" class="ui-error-banner" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
        <div class="ui-error-banner__actions">
          <Button variant="secondary" size="sm" @click="load">重试</Button>
        </div>
      </div>

      <DataTable
        v-else
        :columns="columns"
        :rows="rows"
        :loading="loading"
        row-key="id"
      >
        <template #cell-username="{ row }">
          <div class="users-name-cell">
            <Avatar :name="row.username" :size="30" />
            <strong class="users-username" :title="row.username">{{ row.username }}</strong>
            <Chip v-if="row.id === currentUserId" tone="accent">当前账号</Chip>
          </div>
        </template>

        <template #cell-role="{ row }">
          <span class="users-role">{{ roleLabel(row.role) }}</span>
        </template>

        <template #cell-enabled="{ row }">
          <StatusBadge
            :label="row.enabled ? '启用' : '已停用'"
            :tone="row.enabled ? 'success' : 'danger'"
          />
        </template>

        <template #cell-loginState="{ row }">
          <div class="users-state-cell">
            <StatusBadge v-if="row.locked" label="已锁定" tone="warning" />
            <span v-else class="users-muted">正常</span>
            <span v-if="row.failedLoginAttempts > 0" class="users-attempts">
              失败 {{ row.failedLoginAttempts }} 次
            </span>
          </div>
        </template>

        <template #cell-createdAt="{ row }">
          <span>{{ formatDate(row.createdAt, { withTime: true }) }}</span>
        </template>

        <template #cell-actions="{ row }">
          <div class="users-actions">
            <span v-if="row.id === currentUserId" class="users-muted">不可修改自己</span>
            <template v-else>
              <Button
                variant="ghost"
                size="sm"
                :disabled="busyId === row.id"
                @click="toggleRole(row)"
              >
                {{ row.role === 'admin' ? '设为普通用户' : '设为管理员' }}
              </Button>
              <Button
                variant="ghost"
                :class="{ 'users-disable': row.enabled }"
                size="sm"
                :disabled="busyId === row.id"
                @click="toggleEnabled(row)"
              >
                {{ row.enabled ? '停用' : '启用' }}
              </Button>
              <Button
                v-if="row.locked"
                variant="ghost"
                size="sm"
                :disabled="busyId === row.id"
                @click="unlock(row)"
              >
                解锁
              </Button>
            </template>
          </div>
        </template>

        <template #empty>
          <EmptyState
            v-if="!error"
            :title="appliedQuery ? '没有匹配的用户' : '暂无用户'"
            :description="appliedQuery ? '换个用户名关键字再试试。' : '账号注册或管理员预置后会显示在这里。'"
          />
        </template>
      </DataTable>

      <div class="users-pager">
        <span class="users-pager__meta">
          共 {{ total }} 个用户 · 第 {{ pageIndex + 1 }} 页 · 当前展示 {{ rows.length }} 条
        </span>
        <div class="users-pager__actions">
          <SelectMenu
            v-model="limitStr"
            class="users-limit"
            :options="limitOptions"
            label="每页条数"
          />
          <Button variant="secondary" size="sm" :disabled="loading || offset <= 0" @click="prevPage">
            上一页
          </Button>
          <Button
            variant="secondary"
            size="sm"
            :disabled="loading || offset + rows.length >= total"
            @click="nextPage"
          >
            下一页
          </Button>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { userAdminApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useToast } from '@/composables/useToast'
import { formatDate } from '@/utils/format'
import { tokenStore } from '@/utils/auth'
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
import TextField from '@/ui/TextField.vue'

const toast = useToast()

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const error = ref('')
const busyId = ref(null)
let lastRequest = 0

const query = ref('')
const appliedQuery = ref('')
const limitStr = ref('50')
const offset = ref(0)

const currentUserId = computed(() => {
  const id = Number(tokenStore.getUser()?.userId)
  return Number.isFinite(id) && id > 0 ? id : null
})

const limitOptions = [
  { value: '20', label: '20 条/页' },
  { value: '50', label: '50 条/页' },
  { value: '100', label: '100 条/页' },
  { value: '200', label: '200 条/页' }
]

const columns = [
  { key: 'username', label: '用户名' },
  { key: 'role', label: '角色', width: 92 },
  { key: 'enabled', label: '状态', width: 96 },
  { key: 'loginState', label: '登录状态', width: 150 },
  { key: 'createdAt', label: '创建时间', width: 156, secondary: true },
  { key: 'actions', label: '操作', width: 248 }
]

const limit = computed(() => Number(limitStr.value) || 50)
const pageIndex = computed(() => Math.floor(offset.value / limit.value))

function roleLabel(role) {
  return String(role || '').toLowerCase() === 'admin' ? '管理员' : '普通用户'
}

async function load() {
  const request = ++lastRequest
  loading.value = true
  error.value = ''
  try {
    const params = { limit: limit.value, offset: offset.value }
    if (appliedQuery.value) {
      params.query = appliedQuery.value
    }
    const response = await userAdminApi.list(params)
    if (request !== lastRequest) return
    const data = response.data || {}
    rows.value = data.items || []
    total.value = Number(data.total) || 0
  } catch (loadError) {
    if (request === lastRequest) error.value = loadError.message || '加载用户列表失败'
  } finally {
    if (request === lastRequest) loading.value = false
  }
}

function applySearch() {
  appliedQuery.value = query.value.trim()
  offset.value = 0
  load()
}

function prevPage() {
  if (offset.value <= 0) return
  offset.value = Math.max(0, offset.value - limit.value)
  load()
}

function nextPage() {
  if (offset.value + rows.value.length >= total.value) return
  offset.value += limit.value
  load()
}

function replaceRow(updated) {
  if (!updated?.id) return
  const index = rows.value.findIndex((row) => row.id === updated.id)
  if (index >= 0) {
    rows.value.splice(index, 1, updated)
  }
}

async function toggleRole(row) {
  const nextRole = row.role === 'admin' ? 'user' : 'admin'
  const promoting = nextRole === 'admin'
  const ok = await confirm({
    title: promoting ? '设为管理员' : '降为普通用户',
    message: promoting
      ? `将 ${row.username} 设为管理员？该用户将获得管理控制台全部权限，并需要重新登录。`
      : `将 ${row.username} 降为普通用户？该用户将失去管理权限，并需要重新登录。`,
    confirmText: promoting ? '设为管理员' : '降为普通用户',
    tone: promoting ? 'default' : 'danger'
  })
  if (!ok) return

  busyId.value = row.id
  try {
    const response = await userAdminApi.updateRole(row.id, nextRole)
    replaceRow(response.data)
    toast.success(`已更新 ${row.username} 的角色，该用户需重新登录`)
  } catch (actionError) {
    toast.error(actionError.message || '修改角色失败')
  } finally {
    busyId.value = null
  }
}

async function toggleEnabled(row) {
  const nextEnabled = !row.enabled
  if (!nextEnabled) {
    const ok = await confirm({
      title: '停用账号',
      message: `停用 ${row.username}？该用户将被立即登出、无法登录，名下 API Key 全部吊销。`,
      confirmText: '停用',
      tone: 'danger'
    })
    if (!ok) return
  }

  busyId.value = row.id
  try {
    const response = await userAdminApi.updateStatus(row.id, nextEnabled)
    replaceRow(response.data)
    toast.success(nextEnabled ? `已启用 ${row.username}` : `已停用 ${row.username}`)
  } catch (actionError) {
    toast.error(actionError.message || (nextEnabled ? '启用账号失败' : '停用账号失败'))
  } finally {
    busyId.value = null
  }
}

async function unlock(row) {
  busyId.value = row.id
  try {
    const response = await userAdminApi.unlock(row.id)
    replaceRow(response.data)
    toast.success(`已解除 ${row.username} 的登录锁定`)
  } catch (actionError) {
    toast.error(actionError.message || '解除锁定失败')
  } finally {
    busyId.value = null
  }
}

watch(limitStr, () => {
  offset.value = 0
  load()
})

onMounted(load)
</script>

<style scoped>
.users-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

.users-search {
  width: 200px;
}

.users-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 20px var(--admin-gutter) 32px;
}

.users-name-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.users-username {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
}

.users-role {
  color: var(--content-secondary);
}

.users-state-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.users-attempts {
  color: var(--status-warning);
  font-size: var(--text-xs);
}

.users-muted {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.users-actions {
  display: flex;
  align-items: center;
  margin-left: -8px;
  flex-wrap: wrap;
}

.users-actions :deep(.ui-btn) {
  color: var(--accent);
  padding-inline: 8px;
}

.users-actions :deep(.ui-btn.users-disable) {
  color: var(--status-danger);
}

.users-actions :deep(.users-disable:hover:not(:disabled)) {
  background: var(--status-danger-soft);
}

.users-pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding-top: 4px;
}

.users-pager__meta {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.users-pager__actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.users-limit {
  width: 112px;
}

@container admin (max-width: 560px) {
  .users-body {
    padding-block: 14px;
  }

  .users-body :deep(.ui-table__td[data-column="actions"]) {
    margin-left: 0;
  }

  .users-pager {
    gap: 8px;
  }

  .users-pager__actions {
    flex-wrap: wrap;
  }
}
</style>
