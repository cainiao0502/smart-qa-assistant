<template>
  <section class="admin-page">
    <aside class="admin-nav" aria-label="管理控制台导航">
      <div class="admin-brand">
        管理控制台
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
            <Icon :name="item.icon" :size="19" />
            {{ item.label }}
          </router-link>
        </div>
      </nav>

      <router-link to="/knowledge" class="admin-back">
        <Icon name="chevron-left" :size="17" />
        返回知识库
      </router-link>
    </aside>

    <div class="admin-content">
      <header class="admin-topbar">
        <span>管理控制台</span>
        <SelectMenu
          :model-value="route.path"
          :options="sectionOptions"
          label="切换管理页面"
          class="admin-select"
          @update:model-value="goTo"
        />
      </header>

      <div class="admin-panel">
        <router-view />
      </div>
    </div>
  </section>
</template>

<script setup>
import { useRoute, useRouter } from 'vue-router'
import SelectMenu from '@/ui/SelectMenu.vue'
import Icon from '@/ui/Icon.vue'

const route = useRoute()
const router = useRouter()

const groups = [
  {
    label: '运营与账号',
    items: [
      { to: '/admin/overview', label: '运营概览', icon: 'grid' },
      { to: '/admin/users', label: '用户管理', icon: 'user' },
      { to: '/admin/audit', label: '审计日志', icon: 'history' }
    ]
  },
  {
    label: '助手能力',
    items: [
      { to: '/admin/mcp', label: 'MCP 服务', icon: 'server' },
      { to: '/admin/skills', label: 'Skill', icon: 'tool' },
      { to: '/admin/prompts', label: 'Prompt 模板', icon: 'file' }
    ]
  },
  {
    label: '检索与模型',
    items: [
      { to: '/admin/retrieval', label: '检索配置', icon: 'settings' },
      { to: '/admin/models', label: '模型候选', icon: 'bot' },
      { to: '/admin/features', label: '功能开关', icon: 'settings' }
    ]
  }
]

const sectionOptions = groups.flatMap((group) =>
  group.items.map((item) => ({ value: item.to, label: item.label }))
)

function goTo(path) {
  if (path && path !== route.path) {
    router.push(path)
  }
}
</script>

<style scoped>
.admin-page {
  --admin-gutter: clamp(24px, 2.25vw, 40px);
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
  width: clamp(188px, 15vw, 224px);
  padding: 0 14px 16px;
  overflow-y: auto;
  border-right: 1px solid var(--stroke-subtle);
  background: color-mix(in srgb, var(--surface-0) 64%, var(--surface-1));
}

.admin-brand {
  padding: 24px 10px 28px;
  font-size: var(--text-subhead);
  font-weight: var(--weight-semibold);
}

.admin-nav__groups {
  display: flex;
  flex-direction: column;
  gap: 24px;
  padding-bottom: 32px;
}

.admin-group {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.admin-group__label {
  padding: 0 10px 6px;
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

.admin-nav__item {
  display: flex;
  align-items: center;
  gap: 11px;
  height: 40px;
  padding: 0 10px;
  border-radius: var(--radius-md);
  color: var(--content-secondary);
  font-size: var(--text-md);
  transition:
    background var(--dur-hover) var(--ease-standard),
    color var(--dur-hover) var(--ease-standard);
}

.admin-nav__item:hover {
  background: var(--surface-sunken);
  color: var(--content-primary);
}

.admin-nav__item.is-active {
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: var(--weight-semibold);
}

.admin-back {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: auto;
  padding: 16px 8px 2px;
  border-top: 1px solid var(--stroke-subtle);
  color: var(--content-muted);
  font-size: var(--text-base);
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
  padding: 8px var(--admin-gutter);
  border-bottom: 1px solid var(--stroke-subtle);
  background: var(--surface-0);
  color: var(--content-secondary);
  font-weight: var(--weight-medium);
}

.admin-select {
  width: 168px;
}

.admin-panel {
  flex: 1;
  min-height: 0;
  overflow: auto;
  container: admin / inline-size;
  background: var(--surface-1);
}

.admin-panel :deep(.page-header) {
  align-items: center;
  padding: 26px var(--admin-gutter) 20px;
}

.admin-panel :deep(.page-header__copy) {
  flex: 1 1 220px;
}

.admin-panel :deep(.page-header__title) {
  font-size: var(--text-title);
}

.admin-panel :deep(.page-header__actions) {
  flex-wrap: wrap;
  max-width: 100%;
  padding-top: 0;
  gap: 8px;
}

.admin-panel :deep(.ui-table-wrap) {
  padding: 0;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  flex: 0 1 auto;
}

.admin-panel :deep(.ui-table__th) {
  height: 42px;
  padding-inline: 12px;
  background: var(--surface-2);
  letter-spacing: 0;
  color: var(--content-secondary);
}

.admin-panel :deep(.ui-table .ui-table__td) {
  height: 58px;
  padding: 10px 12px;
  overflow-wrap: anywhere;
}

.admin-panel :deep(.ui-table__row:hover .ui-table__td) {
  background: var(--surface-2);
}

@media (max-width: 1050px) {
  .admin-nav {
    display: none;
  }

  .admin-topbar {
    display: flex;
  }
}

@media (max-width: 860px) {
  .admin-page {
    --admin-gutter: 16px;
  }
}

@container admin (max-width: 996px) {
  .admin-panel :deep(.ui-table) {
    display: block;
  }

  .admin-panel :deep(.ui-table colgroup) {
    display: none;
  }

  .admin-panel :deep(.ui-table thead) {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip-path: inset(50%);
  }

  .admin-panel :deep(.ui-table tbody) {
    display: block;
  }

  .admin-panel :deep(.ui-table__row) {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px 10px;
    padding: 16px;
  }

  .admin-panel :deep(.ui-table__row + .ui-table__row) {
    border-top: 1px solid var(--stroke-default);
  }

  .admin-panel :deep(.ui-table__row:hover .ui-table__td) {
    background: transparent;
  }

  .admin-panel :deep(.ui-table .ui-table__td) {
    display: flex;
    align-items: center;
    min-width: 0;
    max-width: 100%;
    height: auto;
    padding: 0;
    border: 0;
    gap: 4px;
    font-size: var(--text-xs);
  }

  .admin-panel :deep(.ui-table__td:is([data-column="username"], [data-column="action"], [data-column="providerModel"])) {
    order: -1;
    flex-basis: 100%;
  }

  .admin-panel :deep(.ui-table__td:is([data-column="priority"], [data-column="actorUserId"], [data-column="loginState"], [data-column="createdAt"], [data-column="circuit"])::before) {
    content: attr(data-label);
    font-family: var(--font-sans);
    color: var(--content-muted);
  }

  .admin-panel :deep(.ui-table__td:is([data-column="createdAt"], [data-column="detailJson"], [data-column="baseUrl"])) {
    flex-basis: 100%;
    color: var(--content-muted);
  }

  .admin-panel :deep(.ui-table__td[data-column="actions"]) {
    margin-left: auto;
  }
}

@container admin (min-width: 620px) and (max-width: 996px) {
  .admin-panel :deep(.ui-table__td:is([data-column="username"], [data-column="action"], [data-column="providerModel"])) {
    flex: 1 1 44%;
  }

  .admin-panel :deep(.ui-table__td:is([data-column="createdAt"], [data-column="baseUrl"])) {
    order: -1;
    flex: 1 1 46%;
    justify-content: flex-end;
  }

  .admin-panel :deep(.ui-table__td[data-column="detailJson"]) {
    flex: 1;
    margin-left: 10px;
  }
}

@media (max-width: 720px) {
  .admin-panel :deep(.page-header) {
    padding-block: 16px 14px;
  }

  .admin-panel :deep(.page-header__copy) {
    flex-basis: 96px;
  }

  .admin-panel :deep(.page-header__title) {
    font-size: var(--text-heading);
  }

  .admin-panel :deep(.page-header__desc) {
    display: none;
  }

  .admin-panel :deep(.page-header__actions:has(.ui-field)) {
    flex-basis: 100%;
  }

  .admin-panel :deep(.page-header__actions .ui-field) {
    flex: 1;
    min-width: 0;
  }
}

@media (max-height: 600px) {
  .admin-panel :deep(> section) {
    min-height: 560px;
  }
}
</style>
