<template>
  <div class="auth-page">
    <section class="auth-shell">
      <aside class="auth-aside">
        <div class="auth-aside__brand">
          <BrandMark :size="32" />
          <span class="auth-aside__wordmark">Ragent</span>
        </div>

        <div class="auth-aside__body">
          <p class="auth-aside__title">把文档变成可以追问的答案。</p>
        </div>
      </aside>

      <main class="auth-main">
        <IconButton
          class="auth-theme-toggle"
          :label="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
          @click="toggleTheme"
        >
          <Icon :name="resolvedTheme === 'dark' ? 'sun' : 'moon'" :size="16" />
        </IconButton>

        <div class="auth-card">
          <div class="auth-mobile-brand">
            <BrandMark :size="40" />
          </div>

          <header class="auth-header">
            <h1>{{ isLogin ? '登录' : '创建账号' }}</h1>
          </header>

          <form class="auth-form" @submit.prevent="handleSubmit">
            <div class="form-field">
              <label class="field-label" for="auth-username">用户名</label>
              <input
                id="auth-username"
                v-model="form.username"
                type="text"
                class="field-input"
                name="username"
                placeholder="3-64 位字母数字下划线"
                maxlength="64"
                autocomplete="username"
                required
                :aria-invalid="errorField === 'username'"
                :aria-describedby="describedBy('username')"
                @input="clearFieldError('username')"
              />
              <p v-if="!isLogin" id="auth-username-hint" class="field-hint">
                3–64 位字母、数字或下划线
              </p>
            </div>

            <div class="form-field">
              <label class="field-label" for="auth-password">密码</label>
              <input
                id="auth-password"
                v-model="form.password"
                type="password"
                class="field-input"
                name="password"
                :placeholder="isLogin ? '6-128 位' : '8-72 位'"
                :maxlength="isLogin ? 128 : 72"
                :autocomplete="isLogin ? 'current-password' : 'new-password'"
                required
                :aria-invalid="errorField === 'password'"
                :aria-describedby="describedBy('password')"
                @input="clearFieldError('password')"
              />
              <p v-if="!isLogin" id="auth-password-hint" class="field-hint">
                8–72 个字符
              </p>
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
      </main>
    </section>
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
  if (errorField.value === field) {
    parts.push('auth-error')
  }
  return parts.length ? parts.join(' ') : undefined
}

function clearFieldError(field) {
  if (errorField.value === field) {
    errorMessage.value = ''
    errorField.value = null
  }
}

function toggleMode() {
  isLogin.value = !isLogin.value
  errorMessage.value = ''
  errorField.value = null
}

function focusField(field) {
  document.getElementById(`auth-${field}`)?.focus()
}

async function handleSubmit() {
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
  display: grid;
  place-items: center;
  min-height: 100dvh;
  padding: clamp(20px, 4vh, 48px) 24px;
  background: var(--surface-0);
  font-family: "MiSans", "DengXian", "等线", "HarmonyOS Sans SC", "PingFang SC",
    "Microsoft YaHei UI", "Microsoft YaHei", sans-serif;
}

/* 居中的双栏工作台入口：左叙事、右表单，收在同一张卡里 */
.auth-shell {
  display: grid;
  grid-template-columns: minmax(0, 1.02fr) minmax(0, 0.98fr);
  width: min(1040px, 100%);
  min-height: 460px;
  overflow: hidden;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-lg);
  background: var(--surface-3);
  box-shadow: var(--elevation-2);
}

/* ---------- 左侧：品牌与产品主张 ---------- */
.auth-aside {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: var(--space-9);
  overflow: hidden;
  padding: clamp(32px, 5vh, 56px) clamp(32px, 4vw, 52px);
  border-right: 1px solid var(--stroke-subtle);
  background: var(--surface-1);
  color: var(--content-primary);
}

.auth-aside__brand {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 10px;
}

.auth-aside__brand :deep(.brand-mark) {
  color: var(--accent);
}

.auth-aside__wordmark {
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.auth-aside__body {
  position: relative;
  z-index: 1;
  max-width: 400px;
}

.auth-aside__title {
  font-family: "DengXian Light", "等线 Light", "DengXian", "等线", var(--font-sans);
  font-size: clamp(22px, 2vw, 26px);
  font-weight: 400;
  line-height: 1.35;
  letter-spacing: 0.01em;
  color: var(--content-primary);
  text-wrap: balance;
}

/* ---------- 右侧：表单 ---------- */
.auth-main {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: clamp(32px, 5vh, 56px) clamp(28px, 4vw, 48px);
}

.auth-theme-toggle {
  position: absolute;
  top: 16px;
  right: 16px;
}

.auth-card {
  width: min(360px, 100%);
}

.auth-mobile-brand {
  display: none;
  justify-content: center;
  margin-bottom: 18px;
  color: var(--accent);
}

.auth-header {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

.auth-header h1 {
  color: var(--content-primary);
  font-size: var(--text-title);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.02em;
  line-height: 1.25;
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: var(--space-8);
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
    background var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

.field-input::placeholder {
  color: var(--content-muted);
}

.field-input:focus {
  border-color: color-mix(in srgb, var(--accent) 48%, transparent);
  box-shadow: var(--focus-ring);
}

.field-hint {
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.5;
}

.form-error {
  padding: 9px 11px;
  border: 1px solid color-mix(in srgb, var(--status-danger) 26%, transparent);
  border-left-width: 3px;
  border-radius: var(--radius-xs);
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
  height: 44px;
  margin-top: 4px;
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
  transform: scale(0.985);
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
  min-height: 40px;
  margin-top: 12px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.switch-btn {
  display: inline-flex;
  align-items: center;
  min-height: 40px;
  padding: 0 4px;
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

@media (max-width: 900px) {
  .auth-page {
    padding: 16px;
  }

  .auth-shell {
    grid-template-columns: minmax(0, 1fr);
    width: min(420px, 100%);
    min-height: 0;
  }

  .auth-aside {
    display: none;
  }

  .auth-main {
    padding: 36px 24px 30px;
  }

  .auth-theme-toggle {
    top: 12px;
    right: 12px;
  }

  .auth-mobile-brand {
    display: flex;
  }

  .auth-header {
    align-items: center;
    text-align: center;
  }

  .auth-card {
    width: 100%;
  }
}

@media (max-width: 480px) {
  .auth-page {
    padding: 10px;
  }

  .auth-main {
    padding: 30px 18px 24px;
  }

  .auth-form {
    gap: 10px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .submit-btn:active:not(:disabled) {
    transform: none;
  }
}
</style>
