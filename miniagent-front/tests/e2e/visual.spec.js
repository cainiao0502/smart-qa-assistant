import { expect, test } from '@playwright/test'

async function openLogin(page, theme) {
  await page.setViewportSize({ width: 1440, height: 900 })
  if (theme === 'dark') {
    await page.addInitScript(() => {
      localStorage.setItem('ragent.theme', 'dark')
    })
  }
  await page.goto('/login')
  await expect(page.locator('.auth-card')).toBeVisible()
  await page.evaluate(() => document.fonts.ready)
}

test('登录页亮色视觉基线', async ({ page }) => {
  await openLogin(page, 'light')
  await expect(page).toHaveScreenshot('login-light.png', {
    animations: 'disabled',
    maxDiffPixelRatio: 0.01
  })
})

test('登录页暗色视觉基线', async ({ page }) => {
  await openLogin(page, 'dark')
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')
  await expect(page).toHaveScreenshot('login-dark.png', {
    animations: 'disabled',
    maxDiffPixelRatio: 0.01
  })
})