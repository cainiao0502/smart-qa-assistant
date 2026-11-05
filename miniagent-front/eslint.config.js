import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import globals from 'globals'

/**
 * 前端静态检查：只保留高信噪比规则。
 *
 * <p>目标是拦住「一定会炸」的问题——未定义变量、重复声明、Vue 模板语法错误、
 * 未使用的组件/指令——而不是争论风格（缩进/引号交给格式化工具）。因此
 * 不启用 stylistic 规则集，避免一次性引入上千条格式告警。</p>
 */
export default [
  {
    ignores: ['dist/**', 'node_modules/**', 'playwright-report/**', 'test-results/**', 'shots/**']
  },
  js.configs.recommended,
  ...pluginVue.configs['flat/essential'],
  {
    files: ['**/*.{js,vue}'],
    languageOptions: {
      ecmaVersion: 'latest',
      sourceType: 'module',
      globals: {
        ...globals.browser,
        ...globals.es2021
      }
    },
    rules: {
      // 未使用变量由构建/人工复核处理；此处只拦真正的错误
      'no-unused-vars': ['warn', { args: 'none', caughtErrors: 'none', varsIgnorePattern: '^_' }],
      'no-empty': ['error', { allowEmptyCatch: true }],
      'vue/multi-word-component-names': 'off'
    }
  },
  {
    files: ['tests/**/*.{js,mjs}', 'vite.config.js', 'vitest.config.js', 'playwright.config.js', 'eslint.config.js'],
    languageOptions: {
      globals: {
        ...globals.node
      }
    }
  }
]
