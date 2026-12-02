<template>
  <section class="admin-page">
    <aside class="admin-nav" aria-label="管理控制台导航">
      <div class="admin-brand">
        <span class="admin-brand__label mono">ADMIN</span>
        <span class="admin-brand__name">管理控制台</span>
      </div>

      <nav class="admin-nav__groups">
        <div v-for="group in groups" :key="group.label" class="admin-group">
          <span class="admin-group__label">{{ group.label }}</span>
          <router-link
            v-for="item in group.items"
            :key="item.to"
            :to="item.to"
            class="admin-nav__item"
            :class="{ 'is-active': route.path === item.to }"
            :aria-current="route.path === item.to ? 'page' : undefined"
          >
            <span class="admin-nav__dot" aria-hidden="true"></span>
            {{ item.label }}
          </router-link>
        </div>
      </nav>

      <router-link to="/knowledge" class="admin-back">
        <Icon name="chevron-left" :size="14" />
        返回知识库
      </router-link>
    </aside>

    <div class="admin-content">
      <header class="admin-topbar">
        <div class="admin-topbar__title">
          <span>管理</span>
          <span class="admin-topbar__sep">/</span>
          <strong>{{ currentLabel }}</strong>
        </div>

        <div class="admin-topbar__mobile">
          <SelectMenu
            :model-value="currentPath"
            :options="sectionOptions"
            label="切换管理页面"
            class="admin-select"
            @update:model-value="goTo"
          />
          <router-link to="/knowledge" class="admin-mobile-back">知识库</router-link>
        </div>
      </header>

      <div class="admin-legacy">
        <router-view />
      </div>
    </div>
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import SelectMenu from '@/ui/SelectMenu.vue'
import Icon from '@/ui/Icon.vue'

const route = useRoute()
const router = useRouter()

const groups = [
  {
    label: '运营',
    items: [
      { to: '/admin/overview', label: '运营概览' },
      { to: '/admin/audit', label: '审计日志' }
    ]
  },
  {
    label: '接入',
    items: [{ to: '/admin/mcp', label: 'MCP 服务' }]
  },
  {
    label: '能力',
    items: [
      { to: '/admin/skills', label: 'Skill' },
      { to: '/admin/prompts', label: 'Prompt 模板' }
    ]
  },
  {
    label: '检索与模型',
    items: [
      { to: '/admin/retrieval', label: '检索配置' },
      { to: '/admin/models', label: '模型候选' }
    ]
  }
]

const sectionOptions = groups.flatMap((group) =>
  group.items.map((item) => ({ value: item.to, label: item.label }))
)

const currentPath = computed(() => {
  return sectionOptions.some((option) => option.value === route.path)
    ? route.path
    : '/admin/overview'
})

const currentLabel = computed(() => {
  return sectionOptions.find((option) => option.value === currentPath.value)?.label || '运营概览'
})

function goTo(path) {
  if (path && path !== route.path) {
    router.push(path)
  }
}
</script>

<style scoped>
.admin-page {
  display: flex;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

.admin-nav {
  display: flex;
  flex-direction: column;
  flex: none;
  width: 204px;
  padding: 18px 12px 12px;
  border-right: 1px solid var(--stroke-subtle);
  background: color-mix(in srgb, var(--surface-0) 46%, var(--surface-1));
}

.admin-brand {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 0 8px 16px;
}

.admin-brand__label {
  color: var(--content-muted);
  font-size: 11px;
  letter-spacing: 0.16em;
}

.admin-brand__name {
  color: var(--content-primary);
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.admin-nav__groups {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.admin-group {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.admin-group__label {
  padding: 0 8px 5px;
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: var(--weight-medium);
  letter-spacing: 0.1em;
}

.admin-nav__item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 8px;
  height: 34px;
  padding: 0 8px;
  border-radius: var(--radius-xs);
  color: var(--content-secondary);
  font-size: var(--text-base);
  text-decoration: none;
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard);
}

.admin-nav__item:hover {
  background: var(--surface-2);
  color: var(--content-primary);
}

.admin-nav__item.is-active {
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: var(--weight-medium);
}

.admin-nav__item.is-active::before {
  content: "";
  position: absolute;
  left: -12px;
  top: 8px;
  bottom: 8px;
  width: 2px;
  border-radius: 2px;
  background: var(--accent);
}

.admin-nav__dot {
  width: 3px;
  height: 3px;
  border-radius: 50%;
  background: currentColor;
  opacity: 0.3;
}

.admin-nav__item.is-active .admin-nav__dot {
  opacity: 0.9;
}

.admin-back {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: auto;
  padding: 10px 8px 2px;
  border-top: 1px solid var(--stroke-subtle);
  color: var(--content-muted);
  font-size: var(--text-sm);
  text-decoration: none;
}

.admin-back:hover {
  color: var(--content-primary);
}

.admin-content {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
}

.admin-topbar {
  display: none;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex: none;
  height: 46px;
  padding: 0 16px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.admin-topbar__title {
  display: flex;
  align-items: baseline;
  gap: 6px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.admin-topbar__title strong {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.admin-topbar__sep {
  opacity: 0.5;
}

.admin-topbar__mobile {
  display: none;
  align-items: center;
  gap: 8px;
}

.admin-select {
  width: 168px;
}

.admin-mobile-back {
  color: var(--content-muted);
  font-size: var(--text-sm);
  text-decoration: none;
  white-space: nowrap;
}

.admin-legacy {
  flex: 1;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-1);
}

@media (max-width: 1100px) {
  .admin-nav {
    display: none;
  }

  .admin-topbar {
    display: flex;
  }

  .admin-topbar__mobile {
    display: flex;
  }
}

@media (max-width: 720px) {
  .admin-topbar {
    height: auto;
    padding: 8px 12px;
    flex-wrap: wrap;
  }

  .admin-topbar__title {
    display: none;
  }

  .admin-topbar__mobile {
    width: 100%;
    justify-content: space-between;
  }

  .admin-select {
    flex: 1;
    width: auto;
  }
}
</style>