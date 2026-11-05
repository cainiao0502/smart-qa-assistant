<template>
  <section class="admin-page">
    <aside class="admin-nav" aria-label="管理控制台导航">
      <div class="admin-brand">管理控制台</div>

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
        <svg width="13" height="13" viewBox="0 0 16 16" fill="none" aria-hidden="true">
          <path d="M9.6 3.2 5 8l4.6 4.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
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

const route = useRoute()
const router = useRouter()

const groups = [
  {
    label: '运营',
    items: [{ to: '/admin/overview', label: '运营概览' }]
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
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xl);
  background: var(--surface-2);
}

.admin-nav {
  display: flex;
  flex-direction: column;
  flex: none;
  width: 208px;
  padding: 14px 10px 10px;
  border-right: 1px solid var(--stroke-subtle);
  background: var(--surface-1);
}

.admin-brand {
  padding: 2px 10px 14px;
  color: var(--content-primary);
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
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
  padding: 0 10px 4px;
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  letter-spacing: 0.06em;
}

.admin-nav__item {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 32px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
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

.admin-nav__dot {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: currentColor;
  opacity: 0.35;
}

.admin-nav__item.is-active .admin-nav__dot {
  opacity: 1;
}

.admin-back {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: auto;
  padding: 8px 10px;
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
  background: var(--surface-2);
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