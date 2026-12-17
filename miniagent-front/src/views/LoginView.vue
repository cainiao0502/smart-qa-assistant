<template>
  <div class="auth-page">
    <aside class="auth-aside">
      <div class="auth-brand">
        <BrandMark :size="38" />
        Ragent
      </div>
      <div class="auth-caption">
        <p class="auth-caption__title">和你的文档对话</p>
        <p>跨知识库查找答案，点击引用即可回到原文。</p>
      </div>
    </aside>

    <main class="auth-main">
      <IconButton
        class="auth-theme-toggle"
        :label="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
        @click="toggleTheme"
      >
        <Icon :name="resolvedTheme === 'dark' ? 'sun' : 'moon'" :size="20" />
      </IconButton>

      <div class="auth-card">
        <header class="auth-header">
          <h1>{{ isLogin ? '欢迎回来' : '创建账号' }}</h1>
          <p>{{ isLogin ? '登录你的 Ragent 工作台' : '注册后即可开始使用 Ragent' }}</p>
        </header>

        <form class="auth-form" @submit.prevent="handleSubmit">
          <div class="form-field">
            <label for="auth-username">用户名</label>
            <div class="field-box">
              <Icon name="user" :size="21" />
              <input
                id="auth-username"
                v-model="form.username"
                class="field-input"
                name="username"
                placeholder="请输入用户名"
                maxlength="64"
                autocomplete="username"
                autocapitalize="none"
                spellcheck="false"
                required
                :aria-invalid="errorField === 'username'"
                :aria-describedby="describedBy('username')"
                @input="clearFieldError('username')"
              />
            </div>
            <p v-if="!isLogin" id="auth-username-hint" class="field-hint">
              3–64 位字母、数字或下划线
            </p>
          </div>

          <div class="form-field">
            <label for="auth-password">密码</label>
            <div class="field-box">
              <Icon name="lock" :size="21" />
              <input
                id="auth-password"
                v-model="form.password"
                :type="showPassword ? 'text' : 'password'"
                class="field-input"
                name="password"
                :placeholder="isLogin ? '请输入密码' : '请设置密码'"
                :maxlength="isLogin ? 128 : 72"
                :autocomplete="isLogin ? 'current-password' : 'new-password'"
                required
                :aria-invalid="errorField === 'password'"
                :aria-describedby="describedBy('password')"
                @input="clearFieldError('password')"
              />
              <IconButton
                :label="showPassword ? '隐藏密码' : '显示密码'"
                @click="showPassword = !showPassword"
              >
                <Icon :name="showPassword ? 'eye-off' : 'eye'" :size="21" />
              </IconButton>
            </div>
            <p v-if="!isLogin" id="auth-password-hint" class="field-hint">8–72 个字符</p>
          </div>

          <div v-if="errorMessage" id="auth-error" class="form-error" role="alert">
            <Icon name="warning" :size="16" />
            {{ errorMessage }}
          </div>

          <button type="submit" class="submit-btn" :disabled="loading">
            <Spinner v-if="loading" :size="18" />
            <span>{{ isLogin ? '登录' : '注册' }}</span>
            <Icon v-if="!loading" name="arrow-right" :size="19" />
          </button>
        </form>

        <div class="form-footer">
          <span>{{ isLogin ? '还没有账号？' : '已有账号？' }}</span>
          <button type="button" class="switch-btn" :disabled="loading" @click="toggleMode">
            {{ isLogin ? '去注册' : '去登录' }}
          </button>
        </div>
      </div>
    </main>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { authApi } from '@/api'
import { tokenStore } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'
import BrandMark from '@/components/brand/BrandMark.vue'
import Icon from '@/ui/Icon.vue'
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

const showPassword = ref(false)
const isLogin = ref(true)
const loading = ref(false)
const errorMessage = ref('')
const errorField = ref(null)

const form = reactive({
  username: '',
  password: ''
})

function describedBy(field) {
  const parts = []
  if (!isLogin.value) {
    parts.push(`auth-${field}-hint`)
  }
  if (errorMessage.value && (!errorField.value || errorField.value === field)) {
    parts.push('auth-error')
  }
  return parts.length ? parts.join(' ') : undefined
}

function clearFieldError(field) {
  if (!errorField.value || errorField.value === field) {
    errorMessage.value = ''
    errorField.value = null
  }
}

function toggleMode() {
  isLogin.value = !isLogin.value
  showPassword.value = false
  errorMessage.value = ''
  errorField.value = null
}

function focusField(field) {
  document.getElementById(`auth-${field}`)?.focus()
}

async function handleSubmit() {
  if (loading.value) return
  errorMessage.value = ''
  errorField.value = null

  if (!/^[A-Za-z0-9_]{3,64}$/.test(form.username)) {
    errorMessage.value = '用户名需为 3–64 位字母、数字或下划线'
    errorField.value = 'username'
    focusField('username')
    return
  }
  if (form.password.length < (isLogin.value ? 6 : 8)
      || form.password.length > (isLogin.value ? 128 : 72)) {
    errorMessage.value = isLogin.value ? '密码需为 6–128 个字符' : '密码需为 8–72 个字符'
    errorField.value = 'password'
    focusField('password')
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
  --edge: clamp(14px, 1.4vw, 28px);
  display: grid;
  grid-template-columns: 51% minmax(0, 1fr);
  min-height: 100dvh;
  padding: var(--edge);
  background: var(--surface-1);
}

.auth-aside {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: clamp(28px, 3.2vw, 64px) clamp(30px, 4vw, 80px) clamp(44px, 8vh, 100px);
  border-radius: 26px;
  background: #152977;
}

.auth-aside::before {
  content: '';
  position: absolute;
  z-index: -1;
  inset: 0;
  background: url('@/assets/knowledge-flight.webp') center 38% / cover;
}

[data-theme="dark"] .auth-aside::before {
  filter: brightness(.77) saturate(.92);
}

.auth-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  color: #101d41;
  font-size: 28px;
  line-height: 1;
  font-weight: 700;
  letter-spacing: -.045em;
}

.auth-caption {
  color: white;
  font-size: clamp(14px, 1.1vw, 19px);
  text-wrap: pretty;
}

.auth-caption__title {
  margin-bottom: 14px;
  font-size: clamp(30px, 2.83vw, 54px);
  font-weight: 600;
  letter-spacing: .01em;
  line-height: 1.32;
}

.auth-main {
  display: grid;
  place-items: center;
  padding: 76px clamp(30px, 5vw, 80px);
}

.auth-theme-toggle {
  position: absolute;
  right: calc(var(--edge) + 18px);
  top: calc(var(--edge) + 12px);
  width: 38px;
  height: 38px;
  border-radius: 50%;
  border-color: var(--stroke-default);
  background: var(--surface-3);
}

.auth-card {
  width: min(100%, 388px);
}

.auth-header h1 {
  font-size: clamp(30px, 2.35vw, 38px);
  font-weight: 650;
  letter-spacing: -.025em;
  line-height: 1.3;
}

.auth-header p {
  margin-top: 10px;
  color: var(--content-muted);
  font-size: var(--text-body);
}

.auth-form,
.form-field {
  display: flex;
  flex-direction: column;
}

.auth-form {
  gap: 22px;
  margin-top: 36px;
}

.form-field {
  gap: 9px;
}

.form-field label {
  font-weight: var(--weight-medium);
}

.field-box {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 10px 0 14px;
  color: var(--content-muted);
  border: 1px solid var(--stroke-default);
  box-shadow: var(--elevation-1);
  border-radius: 11px;
  background: var(--surface-3);
  transition: border-color var(--dur-hover), box-shadow var(--dur-hover);
}

.field-box:focus-within {
  border-color: var(--accent);
  box-shadow: var(--focus-ring);
  color: var(--accent);
}

.field-box:has([aria-invalid="true"]) {
  border-color: var(--status-danger);
  box-shadow: 0 0 0 3px var(--status-danger-soft);
}

.field-input {
  flex: 1;
  min-width: 0;
  height: 48px;
  padding: 0;
  border: 0;
  outline: 0;
  font-size: var(--text-body);
  color: var(--content-primary);
  background: transparent;
}

.field-input::placeholder {
  color: var(--content-muted);
  font-size: var(--text-md);
}

.field-hint {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.form-error {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--status-danger);
  font-size: var(--text-sm);
}

.submit-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  height: 50px;
  margin-top: 8px;
  border-radius: 11px;
  border: 1px solid var(--accent);
  color: var(--accent-contrast);
  background: var(--accent);
  box-shadow: inset 0 1px 0 #ffffff30, 0 4px 12px var(--accent-soft-hover);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  cursor: pointer;
  transition: background var(--dur-hover), transform var(--dur-press);
}

.submit-btn:hover:not(:disabled) {
  background: var(--accent-strong);
}

.submit-btn:active:not(:disabled) {
  transform: scale(.985);
}

.submit-btn:disabled {
  opacity: .65;
  cursor: wait;
}

.form-footer {
  display: flex;
  align-items: center;
  justify-content: center;
  margin-top: 20px;
  color: var(--content-muted);
}

.switch-btn {
  min-height: 40px;
  border: 0;
  padding: 0 4px;
  font-weight: var(--weight-semibold);
  background: none;
  color: var(--accent);
  cursor: pointer;
}

.switch-btn:hover {
  color: var(--accent-strong);
  text-decoration: underline;
}

@media (max-width: 860px) {
  .auth-page {
    grid-template-columns: 100%;
    grid-template-rows: clamp(152px, 25dvh, 240px) 1fr;
    padding: 10px;
  }

  .auth-aside {
    padding: 22px;
    border-radius: 18px;
  }

  .auth-aside::before {
    background-position: center 36%;
  }

  .auth-brand {
    gap: 6px;
    font-size: 22px;
  }

  .auth-brand img {
    width: 29px;
    height: 29px;
  }

  .auth-caption {
    display: none;
  }

  .auth-main {
    padding: 32px 18px;
  }

  .auth-theme-toggle {
    top: 28px;
    right: 28px;
    border-color: transparent;
  }

  .auth-form {
    margin-top: 26px;
    gap: 18px;
  }

  .field-input {
    font-size: 16px;
  }
}

@media (max-width: 860px) and (max-height: 660px) {
  .auth-page {
    grid-template-rows: 86px 1fr;
  }

  .auth-aside::before {
    background-position: center 20%;
  }
}
</style>
