import AxeBuilder from '@axe-core/playwright'
import { expect, test } from '@playwright/test'
import { login } from './helpers'

function summarize(violations) {
  return violations.map((violation) => {
    const targets = violation.nodes
      .slice(0, 3)
      .map((node) => node.target.join(' '))
      .join(', ')
    return `${violation.id} (${violation.impact}) × ${violation.nodes.length}: ${targets}`
  }).join('\n')
}

async function scan(page, label) {
  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa'])
    .analyze()
  const serious = results.violations.filter((item) => ['serious', 'critical'].includes(item.impact))
  expect(serious, `${label}:\n${summarize(serious)}`).toEqual([])
}

test('登录页无严重可访问性问题', async ({ page }) => {
  await page.goto('/login')
  await expect(page.locator('.auth-card')).toBeVisible()
  await scan(page, 'login')
})

test('用户页无严重可访问性问题', async ({ page }) => {
  await login(page, 'e2e_admin')
  for (const path of ['/', '/knowledge', '/usage', '/settings']) {
    await page.goto(path)
    await expect(page.locator('.app-shell')).toBeVisible()
    await scan(page, path)
  }
})

test('暗色关键页无严重可访问性问题', async ({ page }) => {
  await page.addInitScript(() => {
    localStorage.setItem('ragent.theme', 'dark')
  })
  await login(page, 'e2e_admin')
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')

  for (const path of ['/', '/admin/prompts', '/admin/models']) {
    await page.goto(path)
    await expect(page.locator('.app-shell')).toBeVisible()
    await scan(page, `dark:${path}`)
  }
})

test('管理页无严重可访问性问题', async ({ page }) => {
  await login(page, 'e2e_admin')
  for (const path of [
    '/admin/overview',
    '/admin/mcp',
    '/admin/skills',
    '/admin/prompts',
    '/admin/retrieval',
    '/admin/models'
  ]) {
    await page.goto(path)
    await expect(page.locator('.admin-page')).toBeVisible()
    await scan(page, path)
  }
})