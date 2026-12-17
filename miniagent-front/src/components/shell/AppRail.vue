<template>
  <aside class="app-rail" :class="{ 'is-compact': compact }" aria-label="主导航">
    <header class="rail-header">
      <router-link class="rail-brand" to="/" aria-label="Ragent 首页">
        <BrandMark :size="33" />
        <span v-if="!compact">Ragent</span>
      </router-link>
      <IconButton v-if="!adminRoute" :label="compact ? '展开侧栏' : '收起侧栏'" @click="toggleRail">
        <Icon name="panel-left" :size="21" />
      </IconButton>
    </header>

    <button class="rail-action new-chat" title="新建对话 (Alt+N)" aria-label="新建对话" @click="$emit('new-chat')">
      <Icon name="compose" :size="19" />
      <span v-if="!compact">新建对话</span>
    </button>

    <nav class="rail-nav" aria-label="页面">
      <router-link v-if="mobile" to="/" class="rail-action" :class="{ 'is-active': route.name === 'chat' }">
        <Icon name="message" :size="21" />
        <span>对话</span>
      </router-link>
      <button
        v-if="compact || mobile"
        class="rail-action"
        aria-label="对话记录"
        title="对话记录"
        :aria-expanded="historyOpen"
        @click="historyOpen = true"
      >
        <Icon name="history" :size="21" />
        <span v-if="mobile">历史</span>
      </button>
      <button v-if="!mobile" class="rail-action" aria-label="命令面板" title="命令面板 (Ctrl+K)" @click="$emit('open-palette')">
        <Icon name="command" :size="20" />
        <template v-if="!compact">
          快捷指令
          <kbd>Ctrl K</kbd>
        </template>
      </button>
      <router-link
        v-for="item in navItems"
        :key="item.to"
        :to="item.to"
        class="rail-action"
        :class="{ 'is-active': route.path.startsWith(item.to) }"
        :aria-current="route.path.startsWith(item.to) ? 'page' : undefined"
        :aria-label="item.label"
        :title="item.label"
      >
        <Icon :name="item.icon" :size="21" />
        <span v-if="mobile || !compact">{{ mobile ? item.short : item.label }}</span>
      </router-link>
    </nav>

    <SessionFlyout v-if="!compact && !mobile" class="rail-history" />

    <div class="rail-user">
      <router-link
        to="/settings"
        class="rail-profile"
        :title="`${username} 的个人设置`"
        :aria-label="`${username} 的个人设置`"
      >
        <span class="rail-avatar">{{ username.charAt(0).toUpperCase() }}</span>
        <span v-if="!compact" class="rail-identity">
          <strong>{{ username }}</strong>
          <span>{{ isAdmin ? '管理员' : '个人账户' }}</span>
        </span>
      </router-link>
      <IconButton
        :label="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
        @click="toggleTheme"
      >
        <Icon :name="resolvedTheme === 'dark' ? 'sun' : 'moon'" :size="20" />
      </IconButton>
    </div>
  </aside>

  <Drawer v-model="historyOpen" title="对话记录" side="left" width="340px">
    <SessionFlyout in-drawer @close="historyOpen = false" />
  </Drawer>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { tokenStore } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'
import BrandMark from '@/components/brand/BrandMark.vue'
import SessionFlyout from './SessionFlyout.vue'
import Drawer from '@/ui/Drawer.vue'
import IconButton from '@/ui/IconButton.vue'
import Icon from '@/ui/Icon.vue'

const props = defineProps({ isAdmin: Boolean })
defineEmits(['new-chat', 'open-palette'])

const route = useRoute()
const { resolvedTheme, toggleTheme } = useTheme()
const mobileQuery = window.matchMedia('(max-width: 860px)')
const mobile = ref(mobileQuery.matches)
const historyOpen = ref(false)
const username = tokenStore.getUser()?.username || '用户'
const adminRoute = computed(() => route.path.startsWith('/admin'))
const preferenceKey = 'ragent.sidebar.collapsed'
const collapsed = ref(false)
try {
  collapsed.value = localStorage.getItem(preferenceKey) === 'true'
} catch {
  // Browsers with storage disabled can still use the sidebar for this visit.
}
const compact = computed(() => !mobile.value && (adminRoute.value || collapsed.value))

function toggleRail() {
  collapsed.value = !collapsed.value
  try {
    localStorage.setItem(preferenceKey, String(collapsed.value))
  } catch {
    // The in-memory preference is sufficient.
  }
}

const navItems = computed(() => {
  const items = [
    { to: '/knowledge', label: '知识库', short: '知识库', icon: 'book' },
    { to: '/usage', label: '我的用量', short: '用量', icon: 'chart' }
  ]
  if (props.isAdmin) items.push({ to: '/admin', label: '管理控制台', short: '管理', icon: 'shield' })
  if (mobile.value) items.push({ to: '/settings', label: '个人设置', short: '设置', icon: 'user' })
  return items
})

function syncMobile(event) {
  mobile.value = event.matches
}
mobileQuery.addEventListener('change', syncMobile)
onBeforeUnmount(() => mobileQuery.removeEventListener('change', syncMobile))
watch([mobile, () => route.name], () => { historyOpen.value = false })
</script>

<style scoped>
.app-rail {
  display: flex;
  flex: none;
  flex-direction: column;
  width: var(--sidebar-width);
  height: 100%;
  padding: 0 15px;
  border-right: 1px solid var(--stroke-subtle);
  background: var(--surface-0);
  overflow-y: auto;
}

.rail-header,
.rail-brand,
.rail-profile,
.rail-user,
.rail-action {
  display: flex;
  align-items: center;
  flex: none;
}

.rail-header {
  justify-content: space-between;
  padding: 0 3px 0 8px;
  height: 83px;
}

.rail-brand {
  gap: 9px;
  color: var(--content-primary);
  font-weight: 700;
  font-size: 23px;
  letter-spacing: -.045em;
}

.rail-nav {
  display: flex;
  flex: none;
  flex-direction: column;
  gap: 2px;
  margin: 16px 0;
}

.rail-action {
  gap: 12px;
  min-height: 42px;
  padding: 0 13px;
  border: 0;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--content-secondary);
  font-weight: var(--weight-medium);
  cursor: pointer;
  transition: color var(--dur-hover), background var(--dur-hover);
}

.rail-action kbd {
  font: inherit;
  font-weight: 400;
  font-size: var(--text-xs);
  margin-left: auto;
  padding: 1px 6px;
  border-radius: var(--radius-xs);
  border: 1px solid var(--stroke-default);
  color: var(--content-muted);
}

.rail-profile:hover,
.rail-action:hover {
  color: var(--content-primary);
  background: var(--surface-sunken);
}

.rail-action.is-active,
.rail-profile.router-link-active {
  background: var(--accent-soft);
  color: var(--accent-strong);
}

.new-chat {
  justify-content: center;
  gap: 9px;
  color: var(--accent-contrast);
  background: var(--accent);
  box-shadow: inset 0 1px 0 #ffffff30, 0 3px 8px var(--accent-soft-hover);
}

.new-chat:hover {
  color: var(--accent-contrast);
  background: var(--accent-strong);
}

.rail-history {
  flex: 1;
  min-height: 132px;
  border-top: 1px solid var(--stroke-subtle);
}

.rail-user {
  gap: 5px;
  margin-top: auto;
  padding: 12px 2px 14px;
  border-top: 1px solid var(--stroke-subtle);
}

.rail-profile {
  flex: 1;
  gap: 11px;
  min-width: 0;
  padding: 6px;
  border-radius: var(--radius-md);
}

.rail-avatar {
  display: grid;
  place-items: center;
  flex: none;
  width: 35px;
  height: 35px;
  border-radius: 50%;
  background: var(--accent-soft-hover);
  color: var(--accent-strong);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.rail-identity {
  min-width: 0;
  font-size: var(--text-xs);
  color: var(--content-secondary);
}

.rail-identity strong {
  display: block;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  color: var(--content-primary);
  font-weight: var(--weight-semibold);
  font-size: var(--text-md);
}

.is-compact {
  width: var(--rail-width);
  padding: 0 10px;
}

.is-compact .rail-header,
.is-compact .rail-user {
  flex-direction: column;
  gap: 14px;
  height: auto;
  padding: 20px 0 16px;
}

.is-compact .rail-action {
  justify-content: center;
  padding: 0;
}

.is-compact .rail-user {
  flex-direction: column-reverse;
}

@media (max-width: 860px) {
  .app-rail {
    position: fixed;
    z-index: var(--z-topbar);
    inset: auto 0 0;
    height: calc(60px + env(safe-area-inset-bottom, 0px));
    width: 100%;
    border-right: 0;
    border-top: 1px solid var(--stroke-subtle);
    padding: 0 5px env(safe-area-inset-bottom, 0px);
    background: var(--surface-1);
  }

  .rail-nav {
    flex-direction: row;
    justify-content: space-evenly;
    align-items: center;
    margin: 0;
    height: 100%;
  }

  .rail-header,
  .new-chat,
  .rail-user {
    display: none;
  }

  .rail-action {
    flex: 1;
    flex-direction: column;
    justify-content: center;
    gap: 2px;
    min-height: 48px;
    padding: 0;
    font-size: var(--text-xs);
    line-height: 1.4;
    color: var(--content-muted);
  }

  .rail-action.is-active {
    color: var(--accent);
    background: transparent;
  }
}
</style>
