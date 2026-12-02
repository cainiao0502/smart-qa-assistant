<template>
  <aside class="app-rail" aria-label="主导航">
    <div class="app-rail__top">
      <router-link to="/" class="app-rail__brand" title="Ragent 首页" aria-label="Ragent 首页">
        <BrandMark :size="34" />
      </router-link>

      <button
        v-if="canHistory"
        type="button"
        class="app-rail__btn app-rail__btn--icon"
        :class="{ 'is-active': historyOpen }"
        :aria-pressed="historyOpen"
        :aria-expanded="historyOpen"
        aria-label="对话记录"
        title="对话记录"
        @click="$emit('toggle-history')"
      >
        <Icon name="history" :size="19" />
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
      >
        <Icon :name="item.icon" :size="19" />
        <span class="app-rail__label">{{ item.label }}</span>
      </router-link>

      <span class="app-rail__divider" aria-hidden="true"></span>

      <router-link
        v-if="isAdmin"
        to="/admin"
        class="app-rail__btn"
        :class="{ 'is-active': route.path.startsWith('/admin') }"
        :aria-current="route.path.startsWith('/admin') ? 'page' : undefined"
        title="管理控制台"
      >
        <Icon name="shield" :size="19" />
        <span class="app-rail__label">管理</span>
      </router-link>
    </nav>

    <div class="app-rail__bottom">
      <button
        type="button"
        class="app-rail__btn app-rail__btn--icon"
        aria-label="命令面板"
        title="命令面板 (Ctrl+K)"
        @click="$emit('open-palette')"
      >
        <Icon name="command" :size="19" />
      </button>

      <button
        type="button"
        class="app-rail__btn app-rail__btn--icon"
        :aria-label="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
        :title="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
        @click="toggleTheme"
      >
        <Icon :name="resolvedTheme === 'dark' ? 'sun' : 'moon'" :size="19" />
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
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { tokenStore } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'
import BrandMark from '@/components/brand/BrandMark.vue'
import Icon from '@/ui/Icon.vue'

defineProps({
  isAdmin: Boolean,
  canHistory: Boolean,
  historyOpen: Boolean
})

defineEmits(['toggle-history', 'open-palette'])

const route = useRoute()
const { resolvedTheme, toggleTheme } = useTheme()

const user = computed(() => {
  void route.fullPath
  return tokenStore.getUser()
})
const username = computed(() => user.value?.username || '')
const initial = computed(() => (username.value || 'U').charAt(0).toUpperCase())

const navItems = [
  { to: '/', label: '对话', icon: 'message', exact: true },
  { to: '/knowledge', label: '知识库', icon: 'book' },
  { to: '/usage', label: '用量', icon: 'chart' }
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
  align-items: stretch;
  flex: none;
  width: var(--rail-width);
  height: 100%;
  padding: 12px 0 10px;
  border-right: 1px solid var(--stroke-subtle);
  background: color-mix(in srgb, var(--surface-0) 72%, transparent);
  z-index: var(--z-sticky);
}

.app-rail__top,
.app-rail__nav,
.app-rail__bottom {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  width: 100%;
}

.app-rail__top {
  gap: 10px;
  padding-bottom: 10px;
}

.app-rail__nav {
  flex: 1;
  min-height: 0;
  padding-top: 2px;
}

.app-rail__bottom {
  margin-top: auto;
  gap: 2px;
  padding-top: 10px;
  border-top: 1px solid var(--stroke-subtle);
}

.app-rail__brand {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  border-radius: var(--radius-md);
  color: var(--accent);
  transition: transform var(--dur-press) var(--ease-standard);
}

.app-rail__brand:active {
  transform: scale(0.96);
}

.app-rail__btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  width: 52px;
  min-height: 46px;
  padding: 5px 0 4px;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--content-muted);
  font-size: 11px;
  line-height: 1.2;
  letter-spacing: 0.02em;
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.app-rail__btn--icon {
  width: 40px;
  min-height: 40px;
  padding: 0;
}

.app-rail__label {
  white-space: nowrap;
}

.app-rail__btn:hover {
  background: var(--surface-2);
  color: var(--content-primary);
}

.app-rail__btn:active {
  transform: scale(0.95);
}

.app-rail__btn.is-active {
  background: var(--accent-soft);
  color: var(--accent);
}

.app-rail__btn.is-active .app-rail__label {
  font-weight: var(--weight-medium);
}

.app-rail__divider {
  display: block;
  width: 22px;
  height: 1px;
  margin: 6px 0;
  background: var(--stroke-subtle);
}

.app-rail__avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  margin-top: 6px;
  border-radius: 50%;
  background: var(--surface-2);
  color: var(--content-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.app-rail__avatar:hover {
  background: var(--accent-soft);
  color: var(--accent);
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
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    flex-direction: row;
    align-items: center;
    width: 100%;
    height: calc(56px + env(safe-area-inset-bottom, 0px));
    padding: 0 10px env(safe-area-inset-bottom, 0px);
    border-right: 0;
    border-top: 1px solid var(--stroke-subtle);
    background: var(--surface-1);
    box-shadow: 0 -1px 0 rgba(46, 38, 26, 0.02);
    z-index: var(--z-topbar);
  }

  .app-rail__top,
  .app-rail__nav,
  .app-rail__bottom {
    flex-direction: row;
    width: auto;
    gap: 2px;
  }

  .app-rail__top {
    padding-bottom: 0;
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
    border-left: 0;
    padding-left: 0;
  }

  .app-rail__brand {
    width: 38px;
    height: 38px;
    flex-shrink: 0;
  }

  .app-rail__nav {
    min-width: 0;
  }

  .app-rail__btn {
    width: 58px;
    min-height: 44px;
    padding: 4px 0 2px;
  }

  .app-rail__nav .app-rail__btn {
    flex: 1 1 0;
    width: auto;
    min-width: 36px;
    max-width: 58px;
  }

  .app-rail__btn--icon {
    width: 40px;
    flex-shrink: 0;
  }

  .app-rail__divider {
    display: none;
  }

  .app-rail__avatar {
    width: 30px;
    height: 30px;
    margin-top: 0;
    flex-shrink: 0;
  }

  /* 移动端把命令面板入口让给导航，命令面板仍可用硬件键盘唤起 */
  .app-rail__bottom > .app-rail__btn:first-child {
    display: none;
  }
}

@media (max-width: 420px) {
  .app-rail {
    padding: 0 6px env(safe-area-inset-bottom, 0px);
    gap: 4px;
  }

  .app-rail__nav,
  .app-rail__bottom {
    gap: 2px;
  }

  .app-rail__btn--icon {
    width: 36px;
  }
}
</style>
