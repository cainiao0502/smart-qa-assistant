<template>
  <aside class="app-rail" aria-label="主导航">
    <div class="app-rail__top">
      <router-link to="/" class="app-rail__brand" title="Ragent" aria-label="Ragent 首页">问</router-link>
      <button
        v-if="canHistory"
        type="button"
        class="app-rail__btn"
        :class="{ 'is-active': historyOpen }"
        :aria-pressed="historyOpen"
        :aria-expanded="historyOpen"
        aria-label="对话记录"
        title="对话记录"
        @click="$emit('toggle-history')"
      >
        <svg width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <path d="M3.2 5.2h13.6M3.2 10h13.6M3.2 14.8h8.4" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
        </svg>
      </button>
    </div>

    <nav class="app-rail__nav" aria-label="页面">
      <router-link
        v-for="item in navItems"
        :key="item.to"
        :to="item.to"
        class="app-rail__btn"
        :class="{ 'is-active': isActive(item) }"
        :aria-current="isActive(item) ? 'page' : undefined"
        :title="item.label"
        :aria-label="item.label"
      >
        <component :is="item.icon" />
      </router-link>

      <span class="app-rail__divider" aria-hidden="true"></span>

      <router-link
        v-if="isAdmin"
        to="/admin"
        class="app-rail__btn"
        :class="{ 'is-active': route.path.startsWith('/admin') }"
        :aria-current="route.path.startsWith('/admin') ? 'page' : undefined"
        title="管理控制台"
        aria-label="管理控制台"
      >
        <svg width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <path d="M10 2.6 16.2 5v4.4c0 3.7-2.4 6.5-6.2 8-3.8-1.5-6.2-4.3-6.2-8V5L10 2.6Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round" />
          <path d="M7.6 9.9 9.4 11.7l3.2-3.4" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </router-link>
    </nav>

    <div class="app-rail__bottom">
      <button
        type="button"
        class="app-rail__btn"
        aria-label="命令面板"
        title="命令面板 (Ctrl+K)"
        @click="$emit('open-palette')"
      >
        <svg width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <path d="M7 6.5 4.5 10 7 13.5M13 6.5 15.5 10 13 13.5" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </button>

      <button
        type="button"
        class="app-rail__btn"
        :aria-label="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
        :title="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
        @click="toggleTheme"
      >
        <svg v-if="resolvedTheme === 'dark'" width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <circle cx="10" cy="10" r="3.6" stroke="currentColor" stroke-width="1.5" />
          <path d="M10 2.4v1.8M10 15.8v1.8M2.4 10h1.8M15.8 10h1.8M4.6 4.6l1.3 1.3M14.1 14.1l1.3 1.3M15.4 4.6l-1.3 1.3M5.9 14.1l-1.3 1.3" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
        </svg>
        <svg v-else width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <path d="M16.4 12.2A6.8 6.8 0 0 1 7.8 3.6a6.8 6.8 0 1 0 8.6 8.6Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round" />
        </svg>
      </button>

      <router-link
        to="/settings"
        class="app-rail__avatar"
        :title="username || '个人设置'"
        :aria-label="username ? `${username} 的个人设置` : '个人设置'"
      >
        {{ initial }}
      </router-link>
    </div>
  </aside>
</template>

<script setup>
import { computed, h } from 'vue'
import { useRoute } from 'vue-router'
import { tokenStore } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'

defineProps({
  isAdmin: Boolean,
  canHistory: Boolean,
  historyOpen: Boolean
})

defineEmits(['toggle-history', 'open-palette'])

const route = useRoute()
const { resolvedTheme, toggleTheme } = useTheme()

const user = tokenStore.getUser()
const username = computed(() => user?.username || '')
const initial = computed(() => (username.value || 'U').charAt(0).toUpperCase())

const ChatIcon = () => h('svg', { width: 18, height: 18, viewBox: '0 0 20 20', fill: 'none', 'aria-hidden': 'true' }, [
  h('path', { d: 'M3.4 4.6h13.2v8.6H8.2L4.6 16v-2.8H3.4V4.6Z', stroke: 'currentColor', 'stroke-width': '1.5', 'stroke-linejoin': 'round' })
])
const BookIcon = () => h('svg', { width: 18, height: 18, viewBox: '0 0 20 20', fill: 'none', 'aria-hidden': 'true' }, [
  h('path', { d: 'M4 3.2h5.2c.9 0 1.6.7 1.6 1.6v11.8c0-.7-.6-1.2-1.3-1.2H4V3.2ZM16 3.2h-4.2c-.9 0-1.6.7-1.6 1.6v11.8c0-.7.6-1.2 1.3-1.2H16V3.2Z', stroke: 'currentColor', 'stroke-width': '1.4', 'stroke-linejoin': 'round' })
])
const ChartIcon = () => h('svg', { width: 18, height: 18, viewBox: '0 0 20 20', fill: 'none', 'aria-hidden': 'true' }, [
  h('path', { d: 'M4 16V9.5M8 16V5.5M12 16v-4M16 16V7.5', stroke: 'currentColor', 'stroke-width': '1.6', 'stroke-linecap': 'round' })
])

const navItems = [
  { to: '/', label: '对话', icon: ChatIcon, exact: true },
  { to: '/knowledge', label: '知识库', icon: BookIcon },
  { to: '/usage', label: '用量', icon: ChartIcon }
]

function isActive(item) {
  if (item.exact) return route.path === item.to
  return route.path.startsWith(item.to)
}
</script>

<style scoped>
.app-rail {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  flex: none;
  width: var(--rail-width);
  height: 100%;
  padding: 8px 0;
  border: 1px solid var(--glass-border);
  border-radius: var(--radius-xl);
  background: var(--glass-bg);
  box-shadow: var(--elevation-1);
  z-index: var(--z-sticky);
}

@supports (backdrop-filter: blur(1px)) {
  .app-rail {
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
    backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturate));
  }
}

.app-rail__top,
.app-rail__nav,
.app-rail__bottom {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  width: 100%;
}

.app-rail__nav {
  flex: 1;
  min-height: 0;
  padding-top: 4px;
}

.app-rail__bottom {
  margin-top: auto;
  padding-top: 6px;
  border-top: 1px solid var(--stroke-subtle);
}

.app-rail__brand {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  margin-bottom: 4px;
  border-radius: var(--radius-md);
  background: var(--accent);
  color: var(--accent-contrast);
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  font-weight: var(--weight-semibold);
  line-height: 1;
  box-shadow: var(--elevation-1);
  transition: transform var(--dur-press) var(--ease-standard);
}

.app-rail__brand:active {
  transform: scale(0.96);
}

.app-rail__btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 42px;
  height: 42px;
  padding: 0;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--content-muted);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.app-rail__btn:hover {
  background: var(--accent-soft);
  color: var(--content-primary);
}

.app-rail__btn:active {
  transform: scale(0.94);
}

.app-rail__btn.is-active {
  background: var(--accent-soft);
  color: var(--accent);
}

.app-rail__divider {
  display: block;
  width: 24px;
  height: 1px;
  margin: 4px 0;
  background: var(--stroke-subtle);
}

.app-rail__avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  margin-top: 4px;
  border: 1px solid color-mix(in srgb, var(--accent) 24%, transparent);
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  transition: transform var(--dur-press) var(--ease-standard);
}

.app-rail__avatar:active {
  transform: scale(0.94);
}

@media (prefers-reduced-motion: reduce) {
  .app-rail__brand:active,
  .app-rail__btn:active,
  .app-rail__avatar:active {
    transform: none;
  }
}

@media (max-width: 860px) {
  .app-rail {
    flex-direction: row;
    width: 100%;
    height: 52px;
    padding: 0 8px;
    border-radius: var(--radius-lg);
  }

  .app-rail__top,
  .app-rail__nav,
  .app-rail__bottom {
    flex-direction: row;
    width: auto;
    gap: 2px;
  }

  .app-rail__nav {
    flex: 1;
    justify-content: center;
    padding-top: 0;
  }

  .app-rail__bottom {
    margin-top: 0;
    padding-top: 0;
    border-top: 0;
    border-left: 1px solid var(--stroke-subtle);
    padding-left: 6px;
  }

  .app-rail__brand {
    width: 34px;
    height: 34px;
    margin-bottom: 0;
    font-size: var(--text-subhead);
  }

  .app-rail__btn {
    width: 38px;
    height: 38px;
  }

  .app-rail__divider {
    display: none;
  }

  .app-rail__avatar {
    width: 32px;
    height: 32px;
    margin-top: 0;
  }

  /* 移动端不需要命令面板入口，把空间留给导航与会话 */
  .app-rail__bottom > .app-rail__btn:first-child {
    display: none;
  }
}
</style>