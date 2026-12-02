<template>
  <div class="app-shell" :class="{ 'is-auth': isAuthLayout }">
    <template v-if="!isAuthLayout">
      <a class="skip-link" href="#main-content">跳到主要内容</a>
      <AppRail
        :is-admin="isAdmin"
        :can-history="isChatRoute"
        :history-open="historyOpen"
        @toggle-history="toggleHistory"
        @open-palette="paletteOpen = true"
      />
      <SessionFlyout :open="historyOpen && isChatRoute" @close="historyOpen = false" />
      <main id="main-content" class="app-main" tabindex="-1">
        <router-view />
      </main>
    </template>
    <router-view v-else />

    <CommandPalette v-model="paletteOpen" :commands="commands" />
    <ConfirmDialog />
    <ToastHost />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { tokenStore } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'
import AppRail from '@/components/shell/AppRail.vue'
import SessionFlyout from '@/components/shell/SessionFlyout.vue'
import CommandPalette from '@/ui/CommandPalette.vue'
import ConfirmDialog from '@/ui/ConfirmDialog.vue'
import ToastHost from '@/ui/ToastHost.vue'

const HISTORY_KEY = 'ragent.history.open'
const NEW_CHAT_EVENT = 'ragent:new-chat'

const route = useRoute()
const router = useRouter()
const { resolvedTheme, toggleTheme } = useTheme()

const isAuthLayout = computed(() => route.name === 'login')
const isChatRoute = computed(() => route.name === 'chat')
const isAdmin = ref(tokenStore.getUser()?.role === 'admin')

watch(
  () => route.fullPath,
  () => {
    isAdmin.value = tokenStore.getUser()?.role === 'admin'
  },
  { immediate: true }
)

const defaultHistoryOpen = (() => {
  try {
    const saved = window.localStorage.getItem(HISTORY_KEY)
    if (saved === 'true' || saved === 'false') return saved === 'true'
  } catch {
    /* ignore */
  }
  return false
})()

const historyOpen = ref(defaultHistoryOpen)
const paletteOpen = ref(false)

function toggleHistory() {
  historyOpen.value = !historyOpen.value
}

watch(historyOpen, (value) => {
  try {
    window.localStorage.setItem(HISTORY_KEY, String(value))
  } catch {
    /* ignore */
  }
})

function startNewChat() {
  window.dispatchEvent(new CustomEvent(NEW_CHAT_EVENT))
  router.push('/')
}

function openContext() {
  router.replace({
    path: '/',
    query: { ...route.query, panel: 'context' }
  })
}

const commands = computed(() => {
  const list = [
    {
      id: 'new-chat',
      label: '新建对话',
      hint: 'Alt N',
      keywords: ['new', 'chat', '新对话'],
      run: startNewChat
    },
    {
      id: 'context',
      label: '打开对话上下文设置',
      hint: 'Ctrl Shift K',
      keywords: ['context', '检索', '知识库', 'skill'],
      run: openContext
    },
    {
      id: 'theme',
      label: resolvedTheme.value === 'dark' ? '切换到亮色主题' : '切换到暗色主题',
      hint: 'Theme',
      keywords: ['theme', 'dark', 'light', '主题'],
      run: toggleTheme
    },
    {
      id: 'knowledge',
      label: '打开知识库',
      hint: 'Knowledge',
      keywords: ['kb', '文档', '知识库'],
      run: () => router.push('/knowledge')
    },
    {
      id: 'usage',
      label: '打开用量看板',
      hint: 'Usage',
      keywords: ['dashboard', '用量', '看板'],
      run: () => router.push('/usage')
    },
    {
      id: 'settings',
      label: '个人设置',
      hint: 'Settings',
      keywords: ['profile', '设置', '账号'],
      run: () => router.push('/settings')
    }
  ]

  if (isAdmin.value) {
    list.push({
      id: 'admin',
      label: '打开管理控制台',
      hint: 'Admin',
      keywords: ['admin', '管理', 'mcp', 'skill'],
      run: () => router.push('/admin')
    })
  }

  return list
})

function focusMain() {
  const main = document.getElementById('main-content')
  if (!main) return
  main.focus({ preventScroll: true })
  main.scrollTop = 0
}

watch(
  () => route.name,
  () => {
    if (!isAuthLayout.value) {
      window.requestAnimationFrame(focusMain)
    }
  }
)

function onKeydown(event) {
  const mod = event.metaKey || event.ctrlKey
  const alt = event.altKey

  if (mod && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    if (event.shiftKey) {
      if (isChatRoute.value) openContext()
      return
    }
    paletteOpen.value = !paletteOpen.value
    return
  }

  if (alt && event.key.toLowerCase() === 'n') {
    event.preventDefault()
    startNewChat()
    return
  }

  if (event.key === 'Escape' && historyOpen.value) {
    historyOpen.value = false
  }
}

onMounted(() => {
  document.addEventListener('keydown', onKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onKeydown)
})
</script>

<style>
.app-shell {
  position: relative;
  display: flex;
  height: 100dvh;
  min-height: 100dvh;
  overflow: hidden;
  background: var(--surface-0);
}

.app-main {
  position: relative;
  z-index: 1;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: auto;
  background: var(--surface-1);
  outline: none;
}

.app-shell.is-auth {
  display: block;
  overflow: auto;
  background: none;
}

.skip-link {
  position: absolute;
  top: -48px;
  left: 12px;
  z-index: 100;
  padding: 8px 14px;
  border-radius: var(--radius-sm);
  background: var(--content-primary);
  color: var(--surface-1);
  font-size: var(--text-sm);
  transition: top var(--dur-hover) var(--ease-standard);
}

.skip-link:focus-visible {
  top: 12px;
}

@media (max-width: 860px) {
  .app-shell {
    flex-direction: column;
  }

  .app-main {
    height: auto;
    min-height: 0;
    padding-bottom: calc(60px + env(safe-area-inset-bottom, 0px));
  }
}
</style>
