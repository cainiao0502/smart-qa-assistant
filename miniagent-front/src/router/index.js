import { createRouter, createWebHistory } from 'vue-router'
import { isAdminRole, tokenStore } from '@/utils/auth'

const isAdmin = () => isAdminRole(tokenStore.getUser()?.role)

function safeRedirect(value) {
  return typeof value === 'string'
    && value.startsWith('/')
    && !value.startsWith('//')
    && !value.startsWith('/login')
    ? value
    : '/'
}

const ADMIN_TAB_ROUTES = Object.freeze({
  overview: '/admin/overview',
  users: '/admin/users',
  audit: '/admin/audit',
  mcp: '/admin/mcp',
  skills: '/admin/skills',
  prompts: '/admin/prompts',
  retrieval: '/admin/retrieval',
  models: '/admin/models',
  features: '/admin/features'
})

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true, title: '登录' }
    },
    {
      path: '/',
      name: 'chat',
      component: () => import('@/views/ChatView.vue'),
      meta: { title: '对话' }
    },
    {
      path: '/knowledge',
      name: 'knowledge',
      component: () => import('@/views/KnowledgeBaseView.vue'),
      meta: { title: '知识库' }
    },
    {
      path: '/knowledge/:kbId',
      name: 'documents',
      component: () => import('@/views/DocumentView.vue'),
      meta: { title: '知识库工作台', roles: ['admin'] }
    },
    {
      path: '/usage',
      name: 'usage',
      component: () => import('@/views/UsageView.vue'),
      meta: { title: '用量' }
    },
    {
      path: '/settings',
      name: 'settings',
      component: () => import('@/views/SettingsView.vue'),
      meta: { title: '设置' }
    },
    {
      path: '/admin',
      component: () => import('@/views/admin/AdminLayout.vue'),
      meta: { title: '管理控制台', roles: ['admin'] },
      redirect: (to) => {
        const tab = String(to.query.tab || '')
        if (tab === 'kb') return { path: '/knowledge', query: {} }
        return { path: ADMIN_TAB_ROUTES[tab] || '/admin/overview', query: {} }
      },
      children: [
        {
          path: 'overview',
          name: 'admin-overview',
          component: () => import('@/views/admin/UsageOverviewPanel.vue'),
          meta: { title: '运营概览' }
        },
        {
          path: 'users',
          name: 'admin-users',
          component: () => import('@/views/admin/UserAdminPanel.vue'),
          meta: { title: '用户管理' }
        },
        {
          path: 'audit',
          name: 'admin-audit',
          component: () => import('@/views/admin/AuditLogPanel.vue'),
          meta: { title: '审计日志' }
        },
        {
          path: 'mcp',
          name: 'admin-mcp',
          component: () => import('@/views/McpView.vue'),
          meta: { title: 'MCP 服务' }
        },
        {
          path: 'skills',
          name: 'admin-skills',
          component: () => import('@/views/SkillView.vue'),
          meta: { title: 'Skill' }
        },
        {
          path: 'prompts',
          name: 'admin-prompts',
          component: () => import('@/views/manage/PromptTemplatePanel.vue'),
          meta: { title: 'Prompt 模板' }
        },
        {
          path: 'retrieval',
          name: 'admin-retrieval',
          component: () => import('@/views/manage/KbRetrievalConfigPanel.vue'),
          meta: { title: '检索配置' }
        },
        {
          path: 'models',
          name: 'admin-models',
          component: () => import('@/views/manage/ModelCandidatesPanel.vue'),
          meta: { title: '模型候选' }
        },
        {
          path: 'features',
          name: 'admin-features',
          component: () => import('@/views/admin/FeatureSettingsPanel.vue'),
          meta: { title: '功能开关' }
        }
      ]
    },
    {
      path: '/manage',
      redirect: (to) => {
        const tab = String(to.query.tab || 'kb')
        if (tab === 'kb') return { path: '/knowledge', query: {} }
        if (!isAdmin()) return { path: '/knowledge', query: {} }
        return { path: ADMIN_TAB_ROUTES[tab] || '/admin/overview', query: {} }
      }
    },
    {
      path: '/kb',
      redirect: '/knowledge'
    },
    {
      path: '/kb/:kbId/docs',
      redirect: (to) => `/knowledge/${to.params.kbId}`
    },
    {
      path: '/dashboard',
      redirect: '/usage'
    },
    {
      path: '/profile',
      redirect: '/settings'
    },
    {
      path: '/mcp',
      redirect: '/admin/mcp'
    },
    {
      path: '/skills',
      redirect: '/admin/skills'
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('@/views/NotFoundView.vue'),
      meta: { title: '页面不存在', public: true }
    }
  ]
})

router.beforeEach((to, from, next) => {
  const loggedIn = tokenStore.isLoggedIn()

  if (to.meta.public) {
    if (loggedIn && to.name === 'login') {
      const target = safeRedirect(to.query.redirect)
      next(target === '/' ? { name: 'chat' } : target)
    } else {
      next()
    }
    return
  }

  if (!loggedIn) {
    const redirect = safeRedirect(to.fullPath)
    next({
      name: 'login',
      query: redirect === '/' ? {} : { redirect }
    })
    return
  }

  const requiredRoles = to.meta.roles
  if (Array.isArray(requiredRoles) && requiredRoles.length) {
    const role = String(tokenStore.getUser()?.role || '').trim().toLowerCase()
    if (!requiredRoles.includes(role)) {
      next({ name: 'knowledge' })
      return
    }
  }

  next()
})

router.afterEach((to) => {
  document.title = to.meta?.title
    ? `${to.meta.title} · Ragent`
    : 'Ragent · 知识助手工作台'
})

export default router
