import { expect, test } from '@playwright/test'
import { login } from './helpers'

test('个人用量：指标卡与时间范围', async ({ page }) => {
  await login(page)
  await page.goto('/usage')

  await expect(page.locator('.usage-page h1')).toHaveText('我的用量')
  await expect(page.locator('.ui-metric-card')).toHaveCount(4)
  await expect(page.getByText('我的运行')).toBeVisible()

  const range = page.getByRole('tab', { name: '30 天' })
  await range.click()
  await expect(range).toHaveAttribute('aria-selected', 'true')
  await expect(page.locator('.ui-metric-card')).toHaveCount(4)
})

test('管理员运营概览：指标、图表与反馈', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin')

  await expect(page).toHaveURL(/\/admin\/overview$/)
  await expect(page.locator('.admin-page h1')).toHaveText('运营概览')
  await expect(page.getByRole('link', { name: '运营概览' })).toBeVisible()
  await expect(page.locator('.ui-metric-card')).toHaveCount(4)
  await expect(page.locator('.usage-chart__bars')).toBeVisible()
  await expect(page.getByRole('heading', { name: '回答反馈' })).toBeVisible()
  await expect(page.getByText('好评率').first()).toBeVisible()
})