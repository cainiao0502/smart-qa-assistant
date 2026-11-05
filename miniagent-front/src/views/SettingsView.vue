<template>
  <section class="settings-page">
    <AdminPageHeader title="设置" description="管理你的账号信息、外观与登录状态" />

    <div class="settings-body">
      <section class="settings-section">
        <header class="settings-section__head">
          <h2>个人资料</h2>
          <span>账号信息只读，暂不支持在线修改</span>
        </header>

        <div v-if="loading" class="settings-loading">
          <Skeleton :rows="4" />
        </div>

        <div v-else-if="error" class="ui-error-banner" role="alert">
          <span class="ui-error-banner__text">{{ error }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="loadProfile">重试</Button>
          </div>
        </div>

        <div v-else-if="profile" class="profile-row">
          <Avatar :name="profile.username" :size="56" />
          <div class="profile-copy">
            <div class="profile-name-line">
              <strong>{{ profile.username }}</strong>
              <StatusBadge
                :label="isAdminProfile ? '管理员' : '普通用户'"
                :tone="isAdminProfile ? 'accent' : 'neutral'"
                :dot="false"
              />
            </div>
            <span>个人知识库与对话数据按账号隔离</span>
          </div>
        </div>

        <DescriptionList v-if="profile && !loading && !error" :items="profileItems" dense />
      </section>

      <section class="settings-section">
        <header class="settings-section__head">
          <h2>外观</h2>
          <span>跟随系统时会随操作系统自动切换</span>
        </header>
        <div class="appearance-row">
          <Segmented
            :model-value="theme"
            :options="themeOptions"
            label="主题模式"
            @update:model-value="setTheme"
          />
          <span class="appearance-meta">
            当前显示：{{ resolvedTheme === 'dark' ? '暗色' : '亮色' }}
          </span>
        </div>
      </section>

      <section class="settings-section">
        <header class="settings-section__head">
          <h2>会话与账号</h2>
          <span>退出后需要重新输入用户名和密码</span>
        </header>
        <div class="account-row">
          <p>退出登录只会清除本地会话凭证，不会删除你的知识库与消息记录。</p>
          <Button variant="danger" size="sm" :loading="loggingOut" @click="handleLogout">
            退出登录
          </Button>
        </div>
      </section>

      <section class="settings-section">
        <header class="settings-section__head">
          <h2>关于</h2>
        </header>
        <DescriptionList :items="aboutItems" dense />
      </section>
    </div>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authApi } from '@/api'
import packageInfo from '../../package.json'
import { confirm } from '@/composables/useConfirm'
import { useTheme } from '@/composables/useTheme'
import { tokenStore } from '@/utils/auth'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Avatar from '@/ui/Avatar.vue'
import Button from '@/ui/Button.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import DescriptionList from '@/ui/DescriptionList.vue'

const router = useRouter()
const { theme, resolvedTheme, setTheme } = useTheme()

const profile = ref(null)
const loading = ref(false)
const error = ref('')
const loggingOut = ref(false)

const themeOptions = [
  { value: 'auto', label: '跟随系统' },
  { value: 'light', label: '亮色' },
  { value: 'dark', label: '暗色' }
]

const isAdminProfile = computed(() => profile.value?.role === 'admin')

const profileItems = computed(() => {
  const user = profile.value
  if (!user) return []
  return [
    { label: '用户 ID', value: user.userId ?? '—', mono: true },
    { label: '用户名', value: user.username || '—' },
    { label: '角色', value: user.role === 'admin' ? '管理员' : '普通用户' }
  ]
})

const aboutItems = [
  { label: '产品', value: 'Ragent · 智能知识助手' },
  { label: '版本', value: packageInfo.version || '—', mono: true },
  { label: '技术栈', value: 'Vue 3 · Spring Boot · PostgreSQL + pgvector' }
]

async function loadProfile() {
  loading.value = true
  error.value = ''
  try {
    const result = await authApi.me()
    profile.value = result.data || null
  } catch (loadError) {
    if (!tokenStore.isLoggedIn()) {
      router.replace('/login')
      return
    }
    error.value = loadError.message || '加载个人资料失败'
  } finally {
    loading.value = false
  }
}

async function handleLogout() {
  const ok = await confirm({
    title: '退出登录',
    message: '退出后需要重新输入用户名和密码。',
    confirmText: '退出',
    tone: 'danger'
  })
  if (!ok) return

  loggingOut.value = true
  try {
    await authApi.logout()
  } catch {
    /* 服务端失败也允许清理本地凭证 */
  }
  tokenStore.clear()
  loggingOut.value = false
  router.replace('/login')
}

onMounted(loadProfile)
</script>

<style scoped>
.settings-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xl);
  background: var(--surface-2);
}

.settings-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  width: 100%;
  max-width: 820px;
  margin: 0 auto;
  padding: 18px 20px 32px;
}

.settings-section {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 18px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
}

.settings-section__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.settings-section__head h2 {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.settings-section__head span {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.settings-loading {
  padding: 6px 0;
}


.profile-row {
  display: flex;
  align-items: center;
  gap: 14px;
}

.profile-copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.profile-name-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.profile-name-line strong {
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.profile-copy > span {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.appearance-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.appearance-meta {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.account-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.account-row p {
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.55;
}

.settings-section :deep(.ui-desc) {
  border-top: 0;
}

@media (max-width: 720px) {
  .settings-body {
    padding: 12px;
  }

  .settings-section__head {
    flex-direction: column;
    align-items: flex-start;
    gap: 2px;
  }

  .account-row {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>