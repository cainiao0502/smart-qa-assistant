<template>
  <section class="session-history" aria-label="最近对话">
    <header class="history-heading">
      <h2>最近对话</h2>
      <IconButton ref="searchButton" label="搜索对话" size="sm" :active="searching" :aria-expanded="searching" @click="toggleSearch">
        <Icon name="search" :size="17" />
      </IconButton>
      <IconButton label="刷新对话记录" size="sm" :disabled="loading" @click="refresh">
        <Icon name="refresh" :size="17" />
      </IconButton>
    </header>
    <div v-if="searching" class="history-search">
      <TextField
        ref="searchRef"
        v-model="query"
        placeholder="搜索对话或知识库"
        aria-label="搜索对话"
        clearable
        @keydown="onSearchKey"
      />
      <span v-if="query.trim()" role="status" class="match-count">{{ filteredSessions.length }} 条结果</span>
    </div>

    <div ref="historyList" class="history-list">
      <Skeleton v-if="loading && !sessions.length" :rows="3" />
      <template v-else-if="filteredSessions.length">
        <div
          v-for="(session, index) in filteredSessions"
          :key="session.id"
          class="session-item"
          :class="{ 'is-active': route.query.session === session.id }"
        >
          <router-link
            :to="{ path: '/', query: { session: session.id } }"
            class="session-main"
            :title="session.title"
            :aria-current="route.query.session === session.id ? 'page' : undefined"
            @keydown.down.prevent="focusResult(index + 1)"
            @keydown.up.prevent="focusResult(index - 1)"
            @keydown.esc="returnToSearch"
            @click="$emit('close')"
          >
            <Icon name="message" :size="17" />
            <span class="session-copy">
              <span v-if="!session.match?.inTitle" class="session-title">{{ session.title }}</span>
              <span v-if="session.match" :class="session.match.inTitle ? 'session-title' : 'match-preview'">
                {{ session.match.before }}<mark>{{ session.match.text }}</mark>{{ session.match.after }}
              </span>
            </span>
            <time v-if="session.updatedAt && !session.match" :datetime="session.updatedAt">{{ formatTime(session.updatedAt) }}</time>
          </router-link>
          <IconButton
            label="删除会话"
            variant="danger"
            size="sm"
            class="session-delete"
            :disabled="loading"
            @click="removeSession(session)"
          >
            <Icon name="trash" :size="16" />
          </IconButton>
        </div>
      </template>
      <p v-else class="history-empty">
        <Icon :name="query.trim() ? 'search' : 'history'" :size="20" />
        {{ query.trim() ? '没有匹配的对话' : '暂无对话记录' }}
      </p>
    </div>

    <footer v-if="sessions.length && (searching || inDrawer)" class="history-footer">
      <button type="button" @click="clearAll">清空本地记录</button>
    </footer>
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { chatApi } from '@/api'
import { tokenStore } from '@/utils/auth'
import { useToast } from '@/composables/useToast'
import { confirm } from '@/composables/useConfirm'
import {
  clearRecentSessions,
  listRecentSessions,
  removeRecentSession,
  subscribeRecentSessions
} from '@/utils/chatSessions'
import IconButton from '@/ui/IconButton.vue'
import TextField from '@/ui/TextField.vue'
import Skeleton from '@/ui/Skeleton.vue'
import Icon from '@/ui/Icon.vue'

defineProps({ inDrawer: Boolean })
const emit = defineEmits(['close'])
const route = useRoute()
const router = useRouter()
const toast = useToast()
const sessions = ref([])
const loading = ref(false)
const searching = ref(false)
const query = ref('')
const searchRef = ref(null)
const searchButton = ref(null)
const historyList = ref(null)
let unsubscribe

async function toggleSearch() {
  searching.value = !searching.value
  query.value = ''
  await nextTick()
  if (searching.value) searchRef.value?.focus()
  else searchButton.value?.$el.focus()
}

function focusResult(index) {
  const results = historyList.value.querySelectorAll('.session-main')
  if (index < 0 && searching.value) searchRef.value?.focus()
  else results[index]?.focus()
}

function returnToSearch(event) {
  if (!searching.value) return
  event.stopPropagation()
  searchRef.value?.focus()
}

function onSearchKey(event) {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape') {
    event.stopPropagation()
    toggleSearch()
  } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault()
    focusResult(event.key === 'ArrowDown' ? 0 : filteredSessions.value.length - 1)
  } else if (event.key === 'Enter') {
    historyList.value.querySelector('.session-main')?.click()
  }
}

const filteredSessions = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return sessions.value
  const results = []
  for (const session of sessions.value) {
    const value = [session.title, session.kbName, session.preview].find(text => text?.toLowerCase().includes(keyword))
    if (!value) continue
    const start = value.toLowerCase().indexOf(keyword)
    const end = start + keyword.length
    const match = {
      inTitle: value === session.title,
      before: start > 5 ? '…' + value.slice(start - 4, start) : value.slice(0, start),
      text: value.slice(start, end),
      after: value.slice(end)
    }
    results.push({ ...session, match })
  }
  return results
})

function mapSession(session) {
  return {
    id: String(session.sessionId || session.id),
    title: session.title || '未命名会话',
    preview: session.preview,
    kbName: session.kbName,
    updatedAt: session.lastActivityAt || session.updatedAt
  }
}

// 流式回复更新本地摘要时，保留服务器返回的更早会话。
function mergeRecent(recent) {
  const ids = new Set(recent.map(item => item.id))
  sessions.value = [...recent, ...sessions.value.filter(item => !ids.has(item.id))]
}

async function refresh() {
  if (loading.value || !tokenStore.isLoggedIn()) return
  loading.value = true
  const recentBefore = listRecentSessions()
  try {
    const response = await chatApi.listSessions()
    sessions.value = (response.data || []).map(mapSession)
    const recentUpdates = listRecentSessions().filter(item =>
      !recentBefore.some(prev => prev.id === item.id && prev.updatedAt === item.updatedAt)
    )
    mergeRecent(recentUpdates)
  } catch {
    sessions.value = listRecentSessions()
    toast.warning('暂时无法刷新，已显示本地对话记录')
  } finally {
    loading.value = false
  }
}

async function removeSession(session) {
  const ok = await confirm({
    title: '删除会话',
    message: `删除「${session.title}」会一并删除所有消息，且无法恢复。`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await chatApi.deleteSession(session.id)
    if (route.query.session === session.id) {
      await router.push('/')
      emit('close')
    }
    removeRecentSession(session.id)
    sessions.value = sessions.value.filter(item => item.id !== session.id)
    toast.success('会话已删除')
  } catch (error) {
    toast.error(error.message || '删除会话失败，请重试')
  }
}

async function clearAll() {
  const ok = await confirm({
    title: '清空本地记录',
    message: '仅清空此浏览器上的会话快捷入口。刷新列表后可重新获取服务器上的记录。',
    confirmText: '清空',
    tone: 'danger'
  })
  if (!ok) return
  clearRecentSessions()
  sessions.value = []
  toast.success('已清空本地记录')
}

function formatTime(value) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  const today = new Date()
  if (date.toDateString() === today.toDateString()) {
    return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
  }
  today.setDate(today.getDate() - 1)
  if (date.toDateString() === today.toDateString()) return '昨天'
  return date.toLocaleDateString('zh-CN', { month: '2-digit', day: '2-digit' })
}

onMounted(() => {
  refresh()
  unsubscribe = subscribeRecentSessions(mergeRecent)
})
onBeforeUnmount(() => unsubscribe?.())
</script>

<style scoped>
.session-history {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.history-heading {
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 14px 5px 10px 12px;
}

.history-heading h2 {
  flex: 1;
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  color: var(--content-muted);
}

.history-heading :deep(.ui-icon-btn) {
  color: var(--content-muted);
}

.history-search {
  padding: 0 3px 8px;
}

.match-count {
  display: block;
  padding: 8px 8px 0;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.history-list {
  flex: 1;
  overflow-y: auto;
  min-height: 0;
  scrollbar-width: thin;
}

.history-empty {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.session-item {
  position: relative;
  border-radius: var(--radius-sm);
  color: var(--content-secondary);
  transition: color var(--dur-hover), background var(--dur-hover);
}

.session-main {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 40px;
  padding: 0 10px 0 12px;
  border-radius: inherit;
  font-size: var(--text-sm);
}

.session-main:focus-visible {
  outline-offset: -2px;
}

.session-copy {
  display: grid;
  min-width: 0;
  flex: 1;
  gap: 2px;
  padding-block: 7px;
}

.session-copy mark {
  color: var(--accent-strong);
  background: var(--accent-soft-hover);
  border-radius: 3px;
}

.match-preview {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.session-title,
.match-preview {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.session-main time {
  font-size: var(--text-2xs);
  font-variant-numeric: tabular-nums;
  color: var(--content-muted);
}

.is-active time {
  color: var(--content-secondary);
}

.session-item:is(:focus-within, :hover) {
  color: var(--content-primary);
  background: var(--surface-sunken);
}

.session-item.is-active {
  color: var(--accent-strong);
  background: var(--accent-soft);
}

.session-item:is(:hover, :focus-within) .session-main {
  padding-right: 37px;
}

.session-item:is(:hover, :focus-within) time {
  display: none;
}

.session-delete {
  position: absolute;
  top: 50%;
  translate: 0 -50%;
  right: 6px;
  opacity: 0;
  pointer-events: none;
}

.session-item:is(:hover, :focus-within) .session-delete {
  pointer-events: auto;
  opacity: 1;
}

.history-footer {
  padding: 6px;
}

.history-footer button {
  border: 0;
  background: none;
  cursor: pointer;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.history-footer button:hover {
  color: var(--status-danger);
}

@media (hover: none), (max-width: 860px) {
  .session-main {
    padding-right: 42px;
    min-height: 48px;
    font-size: var(--text-md);
  }

  .session-main time {
    display: none;
  }

  .session-delete {
    width: 34px;
    height: 34px;
    opacity: 1;
    pointer-events: auto;
  }
}
</style>
