<template>
  <div class="app-shell" :class="{ 'is-auth': isAuthLayout }">
    <template v-if="!isAuthLayout">
      <a class="skip-link" href="#main-content">跳到主要内容</a>
      <AppRail
        :is-admin="isAdmin"
        @new-chat="startNewChat"
        @open-palette="paletteOpen = true"
      />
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
import { isAdminRole, tokenStore } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'
import AppRail from '@/components/shell/AppRail.vue'
import CommandPalette from '@/ui/CommandPalette.vue'
import ConfirmDialog from '@/ui/ConfirmDialog.vue'
import ToastHost from '@/ui/ToastHost.vue'

const NEW_CHAT_EVENT = 'ragent:new-chat'

const route = useRoute()
const router = useRouter()
const { resolvedTheme, toggleTheme } = useTheme()

const isAuthLayout = computed(() => !route.name || route.name === 'login'
  || (route.name === 'not-found' && !tokenStore.isLoggedIn()))
const isChatRoute = computed(() => route.name === 'chat')
const isAdmin = ref(isAdminRole(tokenStore.getUser()?.role))

watch(
  () => route.fullPath,
  () => {
    isAdmin.value = isAdminRole(tokenStore.getUser()?.role)
  },
  { immediate: true }
)

const paletteOpen = ref(false)

function startNewChat() {
  if (isChatRoute.value) window.dispatchEvent(new CustomEvent(NEW_CHAT_EVENT))
  else router.push('/')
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
      group: '快捷操作',
      icon: 'compose',
      label: '新建对话',
      hint: 'Alt N',
      keywords: ['new', 'chat', '新对话'],
      run: startNewChat
    },
    {
      id: 'context',
      group: '快捷操作',
      icon: 'layers',
      label: '打开对话上下文设置',
      hint: 'Ctrl Shift K',
      keywords: ['context', '检索', '知识库', 'skill'],
      run: openContext
    },
    {
      id: 'theme',
      group: '快捷操作',
      icon: resolvedTheme.value === 'dark' ? 'sun' : 'moon',
      label: resolvedTheme.value === 'dark' ? '切换到亮色主题' : '切换到暗色主题',
      hint: 'Theme',
      keywords: ['theme', 'dark', 'light', '主题'],
      run: toggleTheme
    },
    {
      id: 'knowledge',
      group: '页面导航',
      icon: 'book',
      label: '打开知识库',
      hint: 'Knowledge',
      keywords: ['kb', '文档', '知识库'],
      run: () => router.push('/knowledge')
    },
    {
      id: 'usage',
      group: '页面导航',
      icon: 'chart',
      label: '打开用量看板',
      hint: 'Usage',
      keywords: ['dashboard', '用量', '看板'],
      run: () => router.push('/usage')
    },
    {
      id: 'settings',
      group: '页面导航',
      icon: 'user',
      label: '个人设置',
      hint: 'Settings',
      keywords: ['profile', '设置', '账号'],
      run: () => router.push('/settings')
    }
  ]

  if (isAdmin.value) {
    list.push({
      id: 'admin',
      group: '页面导航',
      icon: 'shield',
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
  if (isAuthLayout.value || event.isComposing || event.defaultPrevented) return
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

.app-main:focus-visible {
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
  /* The Vite devtools launcher otherwise intercepts taps on the middle tab. */
  #__vue-devtools-container__ .vue-devtools__panel {
    display: none;
  }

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
