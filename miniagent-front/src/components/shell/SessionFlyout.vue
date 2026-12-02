<template>
  <Transition name="flyout">
    <div v-if="open" class="flyout-root">
      <div class="flyout-scrim" @click="$emit('close')"></div>
      <aside
        ref="panelRef"
        class="session-flyout"
        aria-label="对话记录"
        :role="isMobile ? 'dialog' : undefined"
        :aria-modal="isMobile ? 'true' : undefined"
        tabindex="-1"
      >
        <header class="flyout-header">
          <div class="flyout-heading">
            <h2 class="flyout-title">对话记录</h2>
            <span class="flyout-count">{{ sessions.length }}</span>
          </div>
          <div class="flyout-actions">
            <IconButton label="刷新对话记录" size="sm" @click="refresh">
              <Icon name="refresh" :size="15" />
            </IconButton>
            <Button variant="primary" size="sm" @click="createNew">
              <template #icon>
                <Icon name="plus" :size="13" />
              </template>
              新建
            </Button>
          </div>
        </header>

        <div class="flyout-search">
          <TextField v-model="query" placeholder="搜索对话…" aria-label="搜索对话" clearable />
        </div>

        <div class="flyout-list">
          <Skeleton v-if="loading" :rows="5" />

          <template v-else-if="filteredSessions.length">
            <div
              v-for="session in filteredSessions"
              :key="session.id"
              class="session-item"
              :class="{ 'is-active': currentSessionId === session.id }"
            >
              <button
                type="button"
                class="session-main"
                :title="session.title"
                @click="selectSession(session.id)"
              >
                <span class="session-dot" aria-hidden="true"></span>
                <span class="session-copy">
                  <span class="session-title">{{ session.title }}</span>
                  <span class="session-meta">
                    {{ session.kbName || '通用助手' }} · {{ formatTime(session.updatedAt) }}
                  </span>
                </span>
              </button>
              <IconButton
                label="删除会话"
                size="sm"
                variant="danger"
                class="session-delete"
                @click="removeSession(session)"
              >
                <Icon name="trash" :size="14" />
              </IconButton>
            </div>
          </template>

          <EmptyState
            v-else-if="query"
            title="没有匹配的对话"
            description="换个关键词试试。"
          />
          <EmptyState
            v-else
            title="还没有对话"
            description="发起第一个问题后，这里会自动出现可继续的对话记录。"
          >
            <template #icon>
              <Icon name="message" :size="20" />
            </template>
          </EmptyState>
        </div>

        <footer v-if="sessions.length" class="flyout-footer">
          <button type="button" class="flyout-clear" @click="clearAll">清空记录</button>
          <span class="flyout-hint">仅移除快捷入口，不删除消息</span>
        </footer>
      </aside>
    </div>
  </Transition>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { chatApi } from '@/api'
import { tokenStore } from '@/utils/auth'
import { useToast } from '@/composables/useToast'
import { confirm } from '@/composables/useConfirm'
import { isTopOverlay, nextOverlayId, popOverlay, pushOverlay } from '@/ui/overlayStack'
import {
  clearRecentSessions,
  listRecentSessions,
  removeRecentSession,
  subscribeRecentSessions
} from '@/utils/chatSessions'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import TextField from '@/ui/TextField.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'
import Icon from '@/ui/Icon.vue'

const props = defineProps({
  open: Boolean
})

const emit = defineEmits(['close'])

const route = useRoute()
const router = useRouter()
const toast = useToast()

const sessions = ref([])
const loading = ref(false)
const query = ref('')
const panelRef = ref(null)
let unsubscribe = null

// 移动端这里是覆盖页面的弹层：需要 dialog 语义与焦点圈定，
// 否则键盘 Tab 会跑到被遮住的页面里。
const layerId = nextOverlayId()
const mobileQuery = window.matchMedia('(max-width: 860px)')
const isMobile = ref(mobileQuery.matches)
let previousFocus = null

const FOCUSABLE = [
  'a[href]',
  'button:not([disabled])',
  'input:not([disabled])',
  'textarea:not([disabled])',
  'select:not([disabled])',
  '[tabindex]:not([tabindex="-1"])'
].join(',')

function focusableElements() {
  const nodes = panelRef.value?.querySelectorAll(FOCUSABLE) || []
  return [...nodes].filter((element) => {
    if (element.getAttribute('aria-hidden') === 'true') return false
    const style = window.getComputedStyle(element)
    return style.display !== 'none' && style.visibility !== 'hidden'
  })
}

function onViewportChange(event) {
  isMobile.value = event.matches
}

const currentSessionId = computed(() => {
  return typeof route.query.session === 'string' ? route.query.session : ''
})

const filteredSessions = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return sessions.value
  return sessions.value.filter((session) => {
    return `${session.title} ${session.kbName || ''}`.toLowerCase().includes(keyword)
  })
})

function mapSession(session) {
  return {
    id: session.sessionId || session.id,
    title: session.title || '未命名会话',
    kbName: session.kbName || '',
    updatedAt: session.lastActivityAt || session.updatedAt || ''
  }
}

async function refresh() {
  // 登录页初始化时壳层可能短暂挂载，此时没有 token，不应发起 401 请求。
  if (!tokenStore.isLoggedIn()) {
    sessions.value = listRecentSessions()
    return
  }
  loading.value = true
  try {
    const response = await chatApi.listSessions()
    sessions.value = (response.data || []).map(mapSession)
  } catch {
    sessions.value = listRecentSessions()
  } finally {
    loading.value = false
  }
}

function createNew() {
  window.dispatchEvent(new CustomEvent('ragent:new-chat'))
  router.push('/')
  if (window.matchMedia('(max-width: 860px)').matches) {
    emit('close')
  }
}

function selectSession(sessionId) {
  router.push({ path: '/', query: { session: sessionId } })
  if (window.matchMedia('(max-width: 860px)').matches) {
    emit('close')
  }
}

async function removeSession(session) {
  const ok = await confirm({
    title: '删除会话',
    message: `删除「${session.title}」将同时清除数据库中的消息记录，此操作不可撤销。`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await chatApi.deleteSession(session.id)
  } catch {
    /* 后端不存在时仍允许清理本地快捷入口 */
  }
  removeRecentSession(session.id)
  sessions.value = sessions.value.filter((item) => item.id !== session.id)
  toast.success('会话已删除')
  if (currentSessionId.value === session.id) {
    router.push('/')
  }
}

async function clearAll() {
  const ok = await confirm({
    title: '清空对话记录',
    message: '清空最近会话列表不会删除数据库消息，只会移除这里的快捷入口。确定继续吗？',
    confirmText: '清空',
    tone: 'danger'
  })
  if (!ok) return
  clearRecentSessions()
  sessions.value = []
  toast.success('记录已清空')
}

function formatTime(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  const now = new Date()
  const sameDay = date.toDateString() === now.toDateString()
  if (sameDay) {
    return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
  }
  const yesterday = new Date(now)
  yesterday.setDate(now.getDate() - 1)
  if (date.toDateString() === yesterday.toDateString()) return '昨天'
  return date.toLocaleDateString('zh-CN', { month: '2-digit', day: '2-digit' })
}

function onKeydown(event) {
  if (!props.open) return
  // 叠开的弹层只让最上层响应
  if (isMobile.value && !isTopOverlay(layerId)) return

  if (event.key === 'Escape') {
    emit('close')
    return
  }

  // 移动端为模态弹层：Tab 必须被圈在面板内
  if (!isMobile.value || event.key !== 'Tab') return
  const focusable = focusableElements()
  if (!focusable.length) {
    event.preventDefault()
    panelRef.value?.focus()
    return
  }
  const first = focusable[0]
  const last = focusable[focusable.length - 1]
  const active = document.activeElement
  if (!panelRef.value?.contains(active)) {
    event.preventDefault()
    ;(event.shiftKey ? last : first).focus()
    return
  }
  if (event.shiftKey && active === first) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && active === last) {
    event.preventDefault()
    first.focus()
  }
}

function onPointerDown(event) {
  if (!props.open) return
  if (panelRef.value?.contains(event.target)) return
  if (event.target.closest?.('.app-rail, .ui-confirm, .ui-toast')) return
  emit('close')
}

watch(
  () => props.open,
  async (value) => {
    if (value) {
      refresh()
      document.addEventListener('pointerdown', onPointerDown, true)
      if (isMobile.value) {
        previousFocus = document.activeElement
        pushOverlay(layerId)
        await nextTick()
        const target = focusableElements()[0] || panelRef.value
        target?.focus?.()
      }
    } else {
      document.removeEventListener('pointerdown', onPointerDown, true)
      if (isMobile.value) {
        popOverlay(layerId)
        previousFocus?.focus?.()
        previousFocus = null
      }
    }
  },
  { immediate: true }
)

onMounted(() => {
  // open=true 时 immediate watcher 已负责首次刷新，避免重复请求。
  if (!props.open) {
    refresh()
  }
  unsubscribe = subscribeRecentSessions((list) => {
    if (list.length || !sessions.value.length) {
      sessions.value = list
    }
  })
  document.addEventListener('keydown', onKeydown)
  mobileQuery.addEventListener?.('change', onViewportChange)
})

onBeforeUnmount(() => {
  unsubscribe?.()
  document.removeEventListener('keydown', onKeydown)
  document.removeEventListener('pointerdown', onPointerDown, true)
  mobileQuery.removeEventListener?.('change', onViewportChange)
  popOverlay(layerId)
  previousFocus?.focus?.()
  previousFocus = null
})
</script>

<style scoped>
.flyout-root {
  position: fixed;
  inset: 0;
  z-index: var(--z-dropdown);
  pointer-events: none;
}

.session-flyout {
  position: fixed;
  left: calc(var(--rail-width) + 8px);
  top: 8px;
  bottom: 8px;
  display: flex;
  flex-direction: column;
  width: var(--flyout-width);
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-3);
  box-shadow: var(--elevation-3);
  pointer-events: auto;
  overflow: hidden;
}

.flyout-scrim {
  display: none;
}

.flyout-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 14px 10px;
}

.flyout-heading {
  display: flex;
  align-items: baseline;
  gap: 7px;
}

.flyout-title {
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  color: var(--content-primary);
}

.flyout-count {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.flyout-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.flyout-search {
  padding: 0 14px 10px;
}

.flyout-list {
  flex: 1;
  min-height: 0;
  padding: 2px 8px 10px;
  overflow-y: auto;
}

.session-item {
  display: flex;
  align-items: center;
  gap: 2px;
  width: 100%;
  padding-right: 2px;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard);
}

.session-item:hover {
  background: var(--surface-2);
}

.session-item.is-active {
  background: var(--accent-soft);
  border-color: color-mix(in srgb, var(--accent) 18%, transparent);
}

.session-main {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  flex: 1;
  min-width: 0;
  padding: 9px 8px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
}

.session-main:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}

.session-dot {
  flex: none;
  width: 6px;
  height: 6px;
  margin-top: 7px;
  border-radius: 50%;
  background: var(--stroke-strong);
}

.session-item.is-active .session-dot {
  background: var(--accent);
}

.session-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-width: 0;
}

.session-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
  color: var(--content-primary);
}

.session-meta {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.session-delete {
  flex: none;
  opacity: 0.35;
}

.session-item:hover .session-delete,
.session-main:focus-visible ~ .session-delete,
.session-delete:focus-visible {
  opacity: 1;
}

.flyout-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 14px;
  border-top: 1px solid var(--stroke-subtle);
}

.flyout-clear {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
}

.flyout-clear:hover {
  color: var(--status-danger);
}

.flyout-hint {
  font-size: var(--text-xs);
  color: var(--content-muted);
  text-align: right;
}

.flyout-enter-active,
.flyout-leave-active {
  transition: opacity var(--dur-pop) var(--ease-standard);
}

.flyout-enter-active .session-flyout,
.flyout-leave-active .session-flyout {
  transition:
    transform var(--dur-pop) var(--ease-standard),
    opacity var(--dur-pop) var(--ease-standard);
}

.flyout-enter-from,
.flyout-leave-to {
  opacity: 0;
}

.flyout-enter-from .session-flyout,
.flyout-leave-to .session-flyout {
  opacity: 0;
  transform: translateX(-8px) scale(0.99);
}

@media (max-width: 860px) {
  .flyout-scrim {
    position: fixed;
    inset: 0;
    display: block;
    background: var(--scrim-soft);
    pointer-events: auto;
  }

  .session-flyout {
    left: 8px;
    top: 68px;
    bottom: 8px;
    width: min(320px, calc(100vw - 16px));
  }

  .session-delete {
    opacity: 0.7;
  }
}

@media (prefers-reduced-motion: reduce) {
  .flyout-enter-active .session-flyout,
  .flyout-leave-active .session-flyout {
    transition: none;
  }
}
</style>