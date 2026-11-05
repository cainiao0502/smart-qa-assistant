<template>
  <div class="auth-page">
    <div class="auth-card">
      <IconButton
        class="auth-theme-toggle"
        :label="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
        @click="toggleTheme"
      >
        <svg v-if="resolvedTheme === 'dark'" width="16" height="16" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <circle cx="10" cy="10" r="3.6" stroke="currentColor" stroke-width="1.5" />
          <path d="M10 2.4v1.8M10 15.8v1.8M2.4 10h1.8M15.8 10h1.8M4.6 4.6l1.3 1.3M14.1 14.1l1.3 1.3M15.4 4.6l-1.3 1.3M5.9 14.1l-1.3 1.3" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
        </svg>
        <svg v-else width="16" height="16" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <path d="M16.4 12.2A6.8 6.8 0 0 1 7.8 3.6a6.8 6.8 0 1 0 8.6 8.6Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round" />
        </svg>
      </IconButton>

      <header class="auth-header">
        <div class="auth-brand" aria-hidden="true">问</div>
        <h1>Ragent</h1>
        <p>面向知识库的 Agent / RAG 工作台</p>
      </header>

      <div class="auth-mode">
        <h2>{{ isLogin ? '登录' : '创建账号' }}</h2>
        <p>{{ isLogin ? '登录后继续你的会话与知识库。' : '注册后即可创建知识库并开始对话。' }}</p>
      </div>

      <form class="auth-form" @submit.prevent="handleSubmit">
        <div class="form-field">
          <label class="field-label" for="auth-username">用户名</label>
          <input
            id="auth-username"
            v-model="form.username"
            type="text"
            class="field-input"
            placeholder="3-64 位字母数字下划线"
            autocomplete="username"
            :aria-invalid="Boolean(errorMessage)"
            :aria-describedby="errorMessage ? 'auth-error' : undefined"
          />
        </div>

        <div class="form-field">
          <label class="field-label" for="auth-password">密码</label>
          <input
            id="auth-password"
            v-model="form.password"
            type="password"
            class="field-input"
            placeholder="6-128 位"
            :autocomplete="isLogin ? 'current-password' : 'new-password'"
            :aria-invalid="Boolean(errorMessage)"
            :aria-describedby="errorMessage ? 'auth-error' : undefined"
          />
        </div>

        <div v-if="errorMessage" id="auth-error" class="form-error" role="alert">
          {{ errorMessage }}
        </div>

        <button type="submit" class="submit-btn" :disabled="loading">
          <Spinner v-if="loading" :size="16" />
          <span>{{ isLogin ? '登录' : '注册' }}</span>
        </button>
      </form>

      <div class="form-footer">
        <span>{{ isLogin ? '还没有账号？' : '已有账号？' }}</span>
        <button type="button" class="switch-btn" @click="toggleMode">
          {{ isLogin ? '去注册' : '去登录' }}
        </button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { authApi } from '@/api'
import { tokenStore } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'
import IconButton from '@/ui/IconButton.vue'
import Spinner from '@/ui/Spinner.vue'

const route = useRoute()
const router = useRouter()
const { resolvedTheme, toggleTheme } = useTheme()

function resolveRedirect(value) {
  return typeof value === 'string'
    && value.startsWith('/')
    && !value.startsWith('//')
    && !value.startsWith('/login')
    ? value
    : '/'
}

const isLogin = ref(true)
const loading = ref(false)
const errorMessage = ref('')

const form = reactive({
  username: '',
  password: ''
})

function toggleMode() {
  isLogin.value = !isLogin.value
  errorMessage.value = ''
}

async function handleSubmit() {
  errorMessage.value = ''

  if (!form.username || form.username.length < 3) {
    errorMessage.value = '用户名至少 3 个字符'
    return
  }
  if (!form.password || form.password.length < 6) {
    errorMessage.value = '密码至少 6 个字符'
    return
  }

  loading.value = true
  try {
    const apiCall = isLogin.value ? authApi.login : authApi.register
    const result = await apiCall({ username: form.username, password: form.password })
    const payload = result.data || {}

    tokenStore.setToken(payload.token)
    tokenStore.setUser({ userId: payload.userId, username: payload.username, role: payload.role })

    router.replace(resolveRedirect(route.query.redirect))
  } catch (error) {
    errorMessage.value = error.message || '操作失败，请重试'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.auth-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100dvh;
  padding: 24px;
  background: var(--bg-app-gradient), var(--surface-0);
}

.auth-card {
  position: relative;
  width: min(400px, 100%);
  padding: 30px 28px 26px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xl);
  background: var(--surface-3);
  box-shadow: var(--elevation-3);
}

.auth-theme-toggle {
  position: absolute;
  top: 14px;
  right: 14px;
}

.auth-header {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
  text-align: center;
}

.auth-brand {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  margin-bottom: 4px;
  border-radius: var(--radius-md);
  background: var(--accent);
  color: var(--accent-contrast);
  font-family: var(--font-serif);
  font-size: var(--text-title);
  font-weight: var(--weight-semibold);
  line-height: 1;
}

.auth-header h1 {
  color: var(--content-primary);
  font-size: var(--text-xl);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.auth-header p {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.auth-mode {
  margin: 22px 0 16px;
}

.auth-mode h2 {
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.auth-mode p {
  margin-top: 2px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.form-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field-label {
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.field-input {
  width: 100%;
  height: 42px;
  padding: 0 12px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
  color: var(--content-primary);
  font-family: inherit;
  font-size: var(--text-md);
  outline: none;
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

.field-input::placeholder {
  color: var(--content-muted);
}

.field-input:focus {
  border-color: var(--accent);
  box-shadow: var(--focus-ring);
}

.form-error {
  padding: 9px 11px;
  border: 1px solid color-mix(in srgb, var(--status-danger) 28%, transparent);
  border-radius: var(--radius-sm);
  background: var(--status-danger-soft);
  color: var(--status-danger);
  font-size: var(--text-sm);
  line-height: 1.5;
}

.submit-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  height: 42px;
  margin-top: 2px;
  border: 0;
  border-radius: var(--radius-sm);
  background: var(--accent);
  color: var(--accent-contrast);
  font-family: inherit;
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.submit-btn:hover:not(:disabled) {
  background: var(--accent-strong);
}

.submit-btn:active:not(:disabled) {
  transform: scale(0.98);
}

.submit-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.form-footer {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  margin-top: 20px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.switch-btn {
  padding: 0;
  border: 0;
  background: none;
  color: var(--accent);
  font-family: inherit;
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  cursor: pointer;
}

.switch-btn:hover {
  color: var(--accent-strong);
}

@media (max-width: 480px) {
  .auth-page {
    padding: 16px;
    align-items: flex-start;
    padding-top: 12vh;
  }

  .auth-card {
    padding: 24px 20px 20px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .submit-btn {
    transition: none;
  }

  .submit-btn:active:not(:disabled) {
    transform: none;
  }
}
</style>