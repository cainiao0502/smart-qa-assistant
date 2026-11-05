<template>
  <section class="mcp-page">
    <AdminPageHeader title="MCP 服务" :description="headerDescription">
      <template #actions>
        <Button variant="primary" size="sm" @click="openCreate">
          <template #icon>
            <svg width="12" height="12" viewBox="0 0 12 12" fill="none" aria-hidden="true">
              <path d="M6 1.6v8.8M1.6 6h8.8" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
            </svg>
          </template>
          添加 MCP
        </Button>
        <IconButton label="刷新 MCP 服务" :disabled="loading" @click="fetchOverview">
          <Spinner v-if="loading" :size="14" />
          <svg v-else width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M13.2 6.4A5.4 5.4 0 1 0 13 9.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
            <path d="M13.4 3v3.6H9.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </IconButton>
      </template>
    </AdminPageHeader>

    <div v-if="overviewReady && !overview.enabled" class="mcp-notice">
      <StatusBadge label="未启用" tone="danger" />
      <span>当前 `APP_MCP_ENABLED` 处于关闭状态。配置仍会显示，但 MCP 工具不会参与实际调用。</span>
      <span class="mcp-notice__meta">
        允许工具 {{ allowedToolCount }} 项 · 工具缓存 {{ overview.toolCacheSeconds || 0 }}s · 请求超时 {{ overview.requestTimeoutMs || 0 }}ms
      </span>
    </div>

    <SplitPane list-width="280px">
      <template #list>
        <div class="mcp-list-toolbar">
          <TextField
            v-model="query"
            placeholder="搜索服务 / 工具"
            clearable
            aria-label="搜索 MCP 服务"
          />
          <span class="mcp-list-count">{{ filteredServers.length }} / {{ servers.length }}</span>
        </div>

        <div class="mcp-list-body">
          <div v-if="loadError" class="ui-error-banner" role="alert">
            <span class="ui-error-banner__text">{{ loadError }}</span>
            <div class="ui-error-banner__actions">
              <Button variant="secondary" size="sm" @click="fetchOverview">重试</Button>
            </div>
          </div>

          <Skeleton v-if="loading && !servers.length" :rows="6" />

          <template v-else-if="filteredServers.length">
            <button
              v-for="server in filteredServers"
              :key="server.serverId"
              type="button"
              class="mcp-item"
              :class="{ 'is-selected': selectedServerId === server.serverId }"
              @click="selectedServerId = server.serverId"
            >
              <span class="mcp-item__main">
                <StatusDot
                  :status="serverDotStatus(server)"
                  :pulse="Boolean(server.processStatus?.running)"
                />
                <strong :title="server.serverId">{{ server.serverId }}</strong>
                <Chip>{{ server.custom ? '自定义' : '内置' }}</Chip>
              </span>
              <span class="mcp-item__meta">
                {{ transportLabel(server.transportType) }} · {{ server.toolCount || 0 }} 工具
              </span>
            </button>
          </template>

          <EmptyState
            v-else-if="servers.length"
            title="没有匹配的服务"
            description="换个关键词，或清空搜索。"
          />
          <EmptyState
            v-else-if="!loadError"
            title="还没有 MCP 服务"
            description="可以从右上角新增，也可以继续使用后端 application.yml / .env 配置。"
          />
        </div>

        <div v-if="overview.enabled" class="mcp-list-footer">
          超时 {{ overview.requestTimeoutMs || 0 }}ms · 缓存 {{ overview.toolCacheSeconds || 0 }}s
        </div>
      </template>

      <template v-if="selectedServer">
        <header class="mcp-detail-head">
          <div class="mcp-detail-title">
            <h2>{{ selectedServer.serverId }}</h2>
            <div class="mcp-detail-badges">
              <Chip>{{ transportLabel(selectedServer.transportType) }}</Chip>
              <Chip>{{ selectedServer.custom ? '自定义' : '内置' }}</Chip>
              <StatusBadge
                :label="primaryStatusText(selectedServer)"
                :tone="primaryStatusTone(selectedServer)"
                :pulse="Boolean(selectedServer.processStatus?.running)"
              />
            </div>
          </div>

          <div class="mcp-detail-actions">
            <Button
              v-if="!selectedServer.processStatus?.running"
              variant="primary"
              size="sm"
              :disabled="!selectedServer.processStatus?.launchConfigured"
              :loading="isAction(selectedServer.serverId, 'start')"
              @click="handleStart(selectedServer.serverId)"
            >
              启动
            </Button>
            <Button
              v-else
              variant="secondary"
              size="sm"
              :loading="isAction(selectedServer.serverId, 'stop')"
              @click="handleStop(selectedServer.serverId)"
            >
              停止
            </Button>
            <KebabMenu
              v-if="selectedServer.custom"
              :items="detailMenuItems"
              label="MCP 服务操作"
              @select="handleDetailMenu"
            />
          </div>
        </header>

        <div class="mcp-detail-body">
          <div v-if="selectedServer.errorMessage" class="mcp-error">
            {{ selectedServer.errorMessage }}
          </div>

          <DescriptionList :items="detailItems" dense />

          <div v-if="selectedServer.allowedTools?.length" class="mcp-allowed">
            <span class="mcp-section-label">允许的工具</span>
            <div class="mcp-tags">
              <Chip v-for="name in selectedServer.allowedTools" :key="name">{{ name }}</Chip>
            </div>
          </div>

          <p v-if="!selectedServer.processStatus?.launchConfigured" class="mcp-hint">
            当前服务还没有可用的启动命令，因此只能展示配置，无法直接启动。
          </p>

          <section class="mcp-tools">
            <header class="mcp-section-head">
              <span class="mcp-section-label">暴露工具</span>
              <span class="mcp-section-meta">{{ selectedServer.toolCount || 0 }} 个工具</span>
            </header>

            <div v-if="selectedServer.tools?.length" class="mcp-tool-list">
              <div
                v-for="tool in selectedServer.tools"
                :key="`${selectedServer.serverId}-${tool.exposedName}`"
                class="mcp-tool"
              >
                <div class="mcp-tool__top">
                  <strong>{{ tool.exposedName }}</strong>
                  <code v-if="tool.remoteName && tool.remoteName !== tool.exposedName">{{ tool.remoteName }}</code>
                </div>
                <p>{{ tool.description || '暂未提供工具描述。' }}</p>
              </div>
            </div>
            <p v-else class="mcp-empty-text">当前没有读取到这个 MCP 服务的可用工具。</p>
          </section>

          <Accordion v-model="advancedOpen" :items="advancedItems" class="mcp-advanced">
            <template #body-logs>
              <CodeBlock :code="logsText" language="log" max-height="240px" />
            </template>
            <template #body-config>
              <CodeBlock :code="configJson" language="json" max-height="320px" />
            </template>
          </Accordion>
        </div>
      </template>

      <EmptyState
        v-else
        title="选择一个 MCP 服务"
        description="左侧选择服务后，这里会显示传输配置、进程状态与工具清单。"
      />
    </SplitPane>

    <McpServerDrawer
      v-model="drawerOpen"
      :server="editingServer"
      @saved="onSaved"
    />
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { mcpApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useToast } from '@/composables/useToast'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import SplitPane from '@/components/admin/SplitPane.vue'
import McpServerDrawer from '@/components/admin/mcp/McpServerDrawer.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Chip from '@/ui/Chip.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import StatusDot from '@/ui/StatusDot.vue'
import TextField from '@/ui/TextField.vue'
import Skeleton from '@/ui/Skeleton.vue'
import Spinner from '@/ui/Spinner.vue'
import EmptyState from '@/ui/EmptyState.vue'
import DescriptionList from '@/ui/DescriptionList.vue'
import Accordion from '@/ui/Accordion.vue'
import CodeBlock from '@/ui/CodeBlock.vue'
import KebabMenu from '@/ui/KebabMenu.vue'

const toast = useToast()

const overview = ref({
  enabled: false,
  requestTimeoutMs: 0,
  toolCacheSeconds: 0,
  serverCount: 0,
  enabledServerCount: 0,
  availableServerCount: 0,
  totalToolCount: 0,
  servers: []
})

const loading = ref(false)
const loadError = ref('')
const overviewReady = ref(false)
const selectedServerId = ref('')
const query = ref('')
const actionServerId = ref('')
const actionType = ref('')

const drawerOpen = ref(false)
const editingServer = ref(null)
const advancedOpen = ref([])
let overviewRequestId = 0

const detailMenuItems = [
  { key: 'edit', label: '编辑' },
  { key: 'delete', label: '删除', danger: true, separatorBefore: true }
]

const servers = computed(() => overview.value.servers || [])

const selectedServer = computed(() => {
  return servers.value.find((server) => server.serverId === selectedServerId.value) || null
})

const filteredServers = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return servers.value
  return servers.value.filter((server) => {
    const haystack = [
      server.serverId,
      ...(server.allowedTools || []),
      ...(server.tools || []).flatMap((tool) => [tool.exposedName, tool.remoteName])
    ].filter(Boolean).join(' ').toLowerCase()
    return haystack.includes(keyword)
  })
})

const headerDescription = computed(() => {
  const total = overview.value.serverCount ?? servers.value.length
  const enabled = overview.value.enabledServerCount || 0
  const available = overview.value.availableServerCount || 0
  const tools = overview.value.totalToolCount || 0
  return `共 ${total} 个服务 · 已启用 ${enabled} · 可连接 ${available} · 暴露工具 ${tools} 个`
})

const allowedToolCount = computed(() => {
  return servers.value.reduce((sum, server) => sum + (server.allowedTools?.length || 0), 0)
})

const logsText = computed(() => (selectedServer.value?.processStatus?.recentLogs || []).join('\n'))

const configJson = computed(() => {
  const server = selectedServer.value
  if (!server) return ''
  return JSON.stringify({
    enabled: server.enabled,
    type: server.transportType,
    baseUrl: server.baseUrl || undefined,
    command: server.command || undefined,
    args: server.args?.length ? server.args : undefined,
    toolNamePrefix: server.toolNamePrefix || undefined,
    allowedTools: server.allowedTools?.length ? server.allowedTools : undefined,
    workingDirectory: server.workingDirectory || server.processStatus?.workingDirectory || undefined,
    headers: server.headers && Object.keys(server.headers).length ? server.headers : undefined,
    env: server.environment && Object.keys(server.environment).length ? server.environment : undefined
  }, null, 2)
})

const advancedItems = computed(() => {
  const items = []
  const logs = selectedServer.value?.processStatus?.recentLogs || []
  if (logs.length) {
    items.push({ key: 'logs', title: '最近日志', hint: `${logs.length} 行` })
  }
  items.push({ key: 'config', title: '原始配置', hint: 'JSON' })
  return items
})

const detailItems = computed(() => {
  const server = selectedServer.value
  if (!server) return []
  const process = server.processStatus || {}
  return [
    { label: '传输', value: transportLabel(server.transportType) },
    { label: '服务地址', value: server.baseUrl || '—' },
    { label: '启动命令', value: formatLaunchCommand(process.launchCommand) },
    { label: '原始命令', value: formatLaunchCommand([server.command, ...(server.args || [])].filter(Boolean)) },
    { label: '工具前缀', value: server.toolNamePrefix || '—' },
    { label: '允许工具', value: server.allowedTools?.length ? `${server.allowedTools.length} 项` : '不限制' },
    { label: 'API Key', value: server.hasApiKey ? '已配置' : '未填写' },
    { label: '启用状态', value: configSwitchText(server) },
    { label: '配置完整性', value: server.configured ? '已就绪' : '不完整' },
    { label: '进程状态', value: process.running ? '运行中' : '未运行' },
    { label: 'PID', value: process.pid || '—', mono: true },
    { label: '工作目录', value: process.workingDirectory || server.workingDirectory || '—' },
    { label: '退出码', value: process.exitCode ?? '—', mono: true }
  ]
})

watch(selectedServerId, () => {
  advancedOpen.value = []
})

function primaryStatusText(server) {
  if (server.processStatus?.running) return '运行中'
  return {
    AVAILABLE: '可用',
    UNAVAILABLE: '不可用',
    STOPPED: '已停止',
    DISABLED: '已禁用',
    DISABLED_GLOBAL: '全局关闭',
    NOT_CONFIGURED: '未配置'
  }[server.status] || server.status || '未知'
}

function primaryStatusTone(server) {
  if (server.processStatus?.running) return 'success'
  return {
    AVAILABLE: 'success',
    UNAVAILABLE: 'warning',
    STOPPED: 'info',
    DISABLED: 'neutral',
    DISABLED_GLOBAL: 'danger',
    NOT_CONFIGURED: 'info'
  }[server.status] || 'neutral'
}

function serverDotStatus(server) {
  if (server.processStatus?.running) return 'running'
  return {
    AVAILABLE: 'success',
    UNAVAILABLE: 'warning',
    DISABLED_GLOBAL: 'failed',
    DISABLED: 'paused',
    STOPPED: 'idle',
    NOT_CONFIGURED: 'idle'
  }[server.status] || 'idle'
}

function configSwitchText(server) {
  if (!overview.value.enabled) return '全局关闭'
  return server.enabled ? '已启用' : '已禁用'
}

function transportLabel(type) {
  const labels = { 'streamable-http': 'Streamable HTTP', 'sse': 'SSE', 'stdio': 'Stdio' }
  return labels[type] || type || 'unknown'
}

function formatLaunchCommand(command) {
  if (Array.isArray(command)) {
    return command.length ? command.join(' ') : '-'
  }
  return command || '-'
}

function isAction(serverId, type) {
  return actionServerId.value === serverId && actionType.value === type
}

function openCreate() {
  editingServer.value = null
  drawerOpen.value = true
}

function openEdit(server) {
  editingServer.value = server
  drawerOpen.value = true
}

function onSaved({ serverId }) {
  selectedServerId.value = serverId
  fetchOverview()
}

async function fetchOverview() {
  const requestId = ++overviewRequestId
  loading.value = true
  loadError.value = ''
  try {
    const response = await mcpApi.overview()
    if (requestId !== overviewRequestId) return
    overview.value = response.data || overview.value
    overviewReady.value = true
    const list = overview.value.servers || []
    if (!list.length) {
      selectedServerId.value = ''
    } else if (!list.some((server) => server.serverId === selectedServerId.value)) {
      selectedServerId.value = list[0].serverId
    }
  } catch (error) {
    if (requestId !== overviewRequestId) return
    loadError.value = error.message || '获取 MCP 概览失败'
  } finally {
    if (requestId === overviewRequestId) {
      loading.value = false
    }
  }
}

async function handleStart(serverId) {
  actionServerId.value = serverId
  actionType.value = 'start'
  try {
    await mcpApi.start(serverId)
    toast.success('MCP 服务已启动')
    await fetchOverview()
  } catch (error) {
    toast.error(error.message || '启动 MCP 服务失败')
  } finally {
    actionServerId.value = ''
    actionType.value = ''
  }
}

async function handleStop(serverId) {
  actionServerId.value = serverId
  actionType.value = 'stop'
  try {
    await mcpApi.stop(serverId)
    toast.success('MCP 服务已停止')
    await fetchOverview()
  } catch (error) {
    toast.error(error.message || '停止 MCP 服务失败')
  } finally {
    actionServerId.value = ''
    actionType.value = ''
  }
}

async function handleDelete(serverId) {
  const ok = await confirm({
    title: '删除 MCP',
    message: `确认删除自定义 MCP 服务“${serverId}”吗？`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  actionServerId.value = serverId
  actionType.value = 'delete'
  try {
    await mcpApi.delete(serverId)
    toast.success('已删除自定义 MCP')
    if (selectedServerId.value === serverId) {
      selectedServerId.value = ''
    }
    await fetchOverview()
  } catch (error) {
    toast.error(error.message || '删除 MCP 失败')
  } finally {
    actionServerId.value = ''
    actionType.value = ''
  }
}

function handleDetailMenu(command) {
  if (!selectedServer.value) return
  if (command === 'edit') openEdit(selectedServer.value)
  if (command === 'delete') handleDelete(selectedServer.value.serverId)
}

onMounted(fetchOverview)
</script>

<style scoped>
.mcp-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-2);
}

.mcp-notice {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 12px;
  flex: none;
  padding: 8px 20px;
  border-bottom: 1px solid var(--stroke-subtle);
  background: var(--status-danger-soft);
}

.mcp-notice > span {
  color: var(--content-secondary);
  font-size: var(--text-sm);
}

.mcp-notice__meta {
  margin-left: auto;
  color: var(--content-muted) !important;
  font-family: var(--font-mono);
  font-size: var(--text-xs) !important;
}

.mcp-list-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
  padding: 8px 10px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.mcp-list-toolbar :deep(.ui-field) {
  flex: 1;
}

.mcp-list-count {
  flex: none;
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.mcp-list-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 6px;
}

.mcp-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  padding: 8px 9px;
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

.mcp-item:hover {
  background: var(--surface-2);
}

.mcp-item.is-selected {
  background: var(--accent-soft);
  border-color: color-mix(in srgb, var(--accent) 18%, transparent);
  box-shadow: var(--elevation-inset-accent);
}

.mcp-item__main {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}

.mcp-item__main strong {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.mcp-item__meta {
  padding-left: 14px;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.mcp-list-footer {
  flex: none;
  padding: 8px 12px;
  border-top: 1px solid var(--stroke-subtle);
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.mcp-detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex: none;
  padding: 14px 20px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.mcp-detail-title {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}

.mcp-detail-title h2 {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.mcp-detail-badges {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.mcp-detail-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.mcp-detail-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px 20px 24px;
}

.mcp-error {
  padding: 9px 12px;
  border: 1px solid color-mix(in srgb, var(--status-danger) 30%, transparent);
  border-radius: var(--radius-sm);
  background: var(--status-danger-soft);
  color: var(--status-danger);
  font-size: var(--text-sm);
}

.mcp-allowed,
.mcp-tools,
.mcp-advanced {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mcp-section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.mcp-section-label {
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.mcp-section-meta {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.mcp-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.mcp-hint {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.mcp-tool-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.mcp-tool {
  padding: 10px 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.mcp-tool__top {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}

.mcp-tool__top strong {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.mcp-tool__top code {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.mcp-tool p {
  margin-top: 3px;
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.55;
}

.mcp-empty-text {
  padding: 12px;
  border: 1px dashed var(--stroke-default);
  border-radius: var(--radius-sm);
  color: var(--content-muted);
  font-size: var(--text-sm);
  text-align: center;
}

@media (max-width: 900px) {
  .mcp-notice {
    padding: 8px 12px;
  }

  .mcp-notice__meta {
    margin-left: 0;
  }

  .mcp-detail-head {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
    padding: 12px 14px;
  }

  .mcp-detail-body {
    padding: 12px 14px 18px;
  }

  .mcp-list-toolbar {
    padding: 8px;
  }
}
</style>