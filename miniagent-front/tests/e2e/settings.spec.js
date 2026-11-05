import { expect, test } from '@playwright/test'
import { login } from './helpers'

test('设置：资料、主题持久化与退出确认', async ({ page }) => {
  await login(page)
  await page.goto('/settings')

  await expect(page.locator('.settings-page h1')).toHaveText('设置')
  await expect(page.locator('.profile-name-line strong')).toHaveText('e2e')
  await expect(page.getByText('普通用户').first()).toBeVisible()

  await page.getByRole('tab', { name: '暗色' }).click()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')

  await page.reload()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')

  await page.getByRole('tab', { name: '跟随系统' }).click()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'light')

  await page.getByRole('button', { name: '退出登录' }).click()
  await expect(page.getByRole('alertdialog')).toBeVisible()
  await page.getByRole('button', { name: '取消', exact: true }).click()
  await expect(page).toHaveURL(/\/settings$/)

  await page.getByRole('button', { name: '退出登录' }).click()
  await page.getByRole('button', { name: '退出', exact: true }).click()
  await expect(page).toHaveURL(/\/login$/)
})