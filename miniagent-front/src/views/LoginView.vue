<template>
  <div class="auth-page">
    <aside class="auth-aside">
      <div class="auth-aside__brand">
        <BrandMark :size="34" />
        <span class="auth-aside__wordmark">Ragent</span>
        <span class="auth-aside__tag">智能问答工作台</span>
      </div>

      <div class="auth-aside__body">
        <p class="auth-aside__eyebrow">RAG · Agent · MCP</p>
        <h1 class="auth-aside__title">把文档<br />变成可以追问的答案。</h1>
        <p class="auth-aside__desc">
          上传、切分、检索、多步执行，一条链路跑完。每一次回答都能回到原文。
        </p>
      </div>

      <ol class="auth-points">
        <li>
          <span class="auth-points__index mono">01</span>
          <span>混合检索：关键词 + 向量 + 重排</span>
        </li>
        <li>
          <span class="auth-points__index mono">02</span>
          <span>Agent 执行轨迹可回放、可插话</span>
        </li>
        <li>
          <span class="auth-points__index mono">03</span>
          <span>引用定位到页码与切片</span>
        </li>
      </ol>

      <footer class="auth-aside__foot mono">本地部署 · 数据不出内网</footer>
    </aside>

    <main class="auth-main">
      <div class="auth-card">
        <IconButton
          class="auth-theme-toggle"
          :label="resolvedTheme === 'dark' ? '切换到亮色主题' : '切换到暗色主题'"
          @click="toggleTheme"
        >
          <Icon :name="resolvedTheme === 'dark' ? 'sun' : 'moon'" :size="16" />
        </IconButton>

        <div class="auth-mobile-brand">
          <BrandMark :size="40" />
        </div>

        <header class="auth-header">
          <h1>{{ isLogin ? '登录' : '创建账号' }}</h1>
          <p>{{ isLogin ? '登录后继续你的会话与知识库。' : '注册后即可创建知识库并开始对话。' }}</p>
        </header>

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
              placeholder="12-72 位"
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
  if (!form.password || form.password.length < 12) {
    errorMessage.value = '密码至少 12 个字符'
    return
  }
  if (form.password.length > 72) {
    errorMessage.value = '密码最多 72 个字符'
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
  grid-template-columns: minmax(0, 1.04fr) minmax(0, 0.96fr);
  min-height: 100dvh;
  background: var(--surface-0);
}

/* ---------- 左侧：品牌与产品主张 ---------- */
.auth-aside {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 40px;
  overflow: hidden;
  padding: 44px 48px 32px;
  border-right: 1px solid var(--stroke-subtle);
  background: var(--surface-1);
  color: var(--content-primary);
}

/* 点阵底纹：工作台的坐标纸感，只做氛围不抢内容 */
.auth-aside::before {
  content: "";
  position: absolute;
  inset: 0;
  background-image: radial-gradient(circle, var(--accent) 1px, transparent 1px);
  background-size: 22px 22px;
  opacity: 0.15;
  pointer-events: none;
}

.auth-aside__brand {
  display: flex;
  align-items: center;
  gap: 10px;
  z-index: 1;
}

.auth-aside__brand :deep(.brand-mark) {
  color: var(--accent);
}

.auth-aside__wordmark {
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.01em;
}

.auth-aside__tag {
  margin-left: 2px;
  padding-left: 10px;
  border-left: 1px solid var(--stroke-default);
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-2xs);
  letter-spacing: 0.06em;
}

.auth-aside__body {
  position: relative;
  z-index: 1;
  max-width: 460px;
}

.auth-aside__eyebrow {
  margin-bottom: 18px;
  color: var(--accent);
  font-family: var(--font-mono);
  font-size: var(--text-2xs);
  letter-spacing: 0.16em;
}

.auth-aside__title {
  font-size: 44px;
  font-weight: var(--weight-semibold);
  line-height: 1.24;
  letter-spacing: -0.03em;
  color: var(--content-primary);
}

.auth-aside__desc {
  max-width: 400px;
  margin-top: 16px;
  color: var(--content-muted);
  font-size: var(--text-md);
  line-height: 1.75;
}

.auth-points {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  margin: 0;
  padding: 0;
  list-style: none;
  max-width: 460px;
}

.auth-points li {
  display: flex;
  align-items: baseline;
  gap: 14px;
  padding: 11px 0;
  border-top: 1px solid var(--stroke-subtle);
  color: var(--content-secondary);
  font-size: var(--text-sm);
}

.auth-points__index {
  color: var(--accent);
  font-size: var(--text-2xs);
  letter-spacing: 0.1em;
}

.auth-aside__foot {
  position: relative;
  z-index: 1;
  color: var(--content-muted);
  font-size: var(--text-2xs);
  letter-spacing: 0.1em;
}

/* ---------- 右侧：表单 ---------- */
.auth-main {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 24px;
}

.auth-card {
  position: relative;
  width: min(392px, 100%);
  padding: 30px 28px 24px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-lg);
  background: var(--surface-3);
  box-shadow: var(--elevation-2);
}

.auth-theme-toggle {
  position: absolute;
  top: 14px;
  right: 14px;
}

.auth-mobile-brand {
  display: none;
  justify-content: center;
  margin-bottom: 16px;
  color: var(--accent);
}

.auth-header {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding-right: 34px;
}

.auth-header h1 {
  color: var(--content-primary);
  font-size: var(--text-title);
  font-weight: var(--weight-semibold);
  letter-spacing: -0.02em;
  line-height: 1.25;
}

.auth-header p {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 22px;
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
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-soft);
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
  margin-top: 18px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.switch-btn {
  padding: 2px 0;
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
    grid-template-columns: minmax(0, 1fr);
  }

  .auth-aside {
    display: none;
  }

  .auth-main {
    padding: 24px 16px;
  }

  .auth-card {
    padding: 26px 20px 20px;
    box-shadow: none;
  }

  .auth-mobile-brand {
    display: flex;
  }

  .auth-header {
    padding-right: 0;
    text-align: center;
    align-items: center;
  }
}

@media (prefers-reduced-motion: reduce) {
  .submit-btn:active:not(:disabled) {
    transform: none;
  }
}
</style>
