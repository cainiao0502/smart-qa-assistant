import { defineConfig, devices } from '@playwright/test'

const MOCK_PORT = 18090
const APP_PORT = 4173

export default defineConfig({
  testDir: './tests/e2e',
  timeout: 40_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  // mock-server 的会话/知识库状态是进程级全局变量，单 worker 避免用例互相污染。
  workers: 1,
  // 首次访问时 Vite 可能仍在预构建依赖（动态 import 失败），重试一次即可稳定
  retries: 1,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: `http://127.0.0.1:${APP_PORT}`,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure'
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } }
  ],
  webServer: [
    {
      command: 'node tests/e2e/mock-server.mjs',
      url: `http://127.0.0.1:${MOCK_PORT}/api/auth/me`,
      reuseExistingServer: false,
      timeout: 30_000
    },
    {
      command: `npm run dev -- --host 127.0.0.1 --port ${APP_PORT} --strictPort`,
      url: `http://127.0.0.1:${APP_PORT}`,
      reuseExistingServer: false,
      timeout: 60_000,
      env: {
        VITE_API_TARGET: `http://127.0.0.1:${MOCK_PORT}`,
        // 关闭 Vue DevTools 注入，避免第三方面板干扰可访问性扫描
        NODE_ENV: 'test'
      }
    }
  ]
})