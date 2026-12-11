import { expect, test } from '@playwright/test'

test('登录页：单卡、校验、模式切换与主题', async ({ page }) => {
  await page.goto('/login')

  await expect(page.locator('.auth-form')).toBeVisible()
  await expect(page.locator('.field-input')).toHaveCount(2)
  await expect(page.locator('.submit-btn')).toBeVisible()

  await page.locator('.field-input').first().fill('ab')
  await page.locator('.field-input').nth(1).fill('123456')
  await page.locator('.submit-btn').click()
  await expect(page.locator('.form-error')).toContainText('用户名需为 3–64 位字母、数字或下划线')

  await page.getByRole('button', { name: '去注册' }).click()
  await expect(page.getByRole('heading', { name: '创建账号' })).toBeVisible()
  await expect(page.locator('.form-error')).toHaveCount(0)

  await page.getByRole('button', { name: '切换到暗色主题' }).click()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')
})

test('未登录深链保留回跳目标，登录后返回原页面', async ({ page }) => {
  await page.goto('/knowledge')
  await expect(page).toHaveURL((url) => (
    url.pathname === '/login' && url.searchParams.get('redirect') === '/knowledge'
  ))

  await page.locator('.field-input').first().fill('e2e_user')
  await page.locator('.field-input').nth(1).fill('password1234')
  await page.locator('.submit-btn').click()

  await expect(page).toHaveURL(/\/knowledge$/)
  await expect(page.locator('.knowledge-page')).toBeVisible()
})

test('未登录访问未知路径时显示 404', async ({ page }) => {
  await page.goto('/no-such-page')
  await expect(page.getByText('页面不存在')).toBeVisible()
  await expect(page.locator('.knowledge-page')).toHaveCount(0)
})