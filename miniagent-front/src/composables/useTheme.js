import { computed, ref, watchEffect } from 'vue'

const THEME_KEY = 'ragent.theme'
const VALID_THEMES = ['light', 'dark', 'auto']

function readStoredTheme() {
  try {
    const saved = window.localStorage.getItem(THEME_KEY)
    return VALID_THEMES.includes(saved) ? saved : 'auto'
  } catch {
    return 'auto'
  }
}

const theme = ref(readStoredTheme())
const mediaQuery = typeof window !== 'undefined'
  ? window.matchMedia('(prefers-color-scheme: dark)')
  : null
const systemDark = ref(mediaQuery?.matches || false)

mediaQuery?.addEventListener?.('change', (event) => {
  systemDark.value = event.matches
})

const resolvedTheme = computed(() => {
  if (theme.value === 'auto') {
    return systemDark.value ? 'dark' : 'light'
  }
  return theme.value
})

watchEffect(() => {
  // 始终写入解析后的主题：auto 也要落成 light/dark，
  // 否则依赖 [data-theme="dark"] 的兼容样式（旧页面浅色岛、暗色代码高亮）会失效。
  document.documentElement.dataset.theme = resolvedTheme.value
  try {
    window.localStorage.setItem(THEME_KEY, theme.value)
  } catch {
    /* 隐私模式下忽略 */
  }
})

export function useTheme() {
  function setTheme(next) {
    if (VALID_THEMES.includes(next)) {
      theme.value = next
    }
  }

  function toggleTheme() {
    theme.value = resolvedTheme.value === 'dark' ? 'light' : 'dark'
  }

  return {
    theme,
    resolvedTheme,
    setTheme,
    toggleTheme
  }
}