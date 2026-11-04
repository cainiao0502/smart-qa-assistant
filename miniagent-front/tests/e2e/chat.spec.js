import { expect, test } from '@playwright/test'

test('登录 → 流式提问 → 反馈 → 刷新恢复历史', async ({ page }) => {
  await page.goto('/')
  await expect(page).toHaveURL(/\/login/)

  await page.locator('.field-input').first().fill('e2e_user')
  await page.locator('.field-input').nth(1).fill('password123')
  await page.locator('.submit-btn').click()

  await expect(page).toHaveURL(/\/$/)
  await expect(page.locator('.chat-page')).toBeVisible()

  await page.locator('.chat-textarea').fill('你好')
  await page.locator('.chat-textarea').press('Enter')

  await expect(page.locator('.message-row.user .message-bubble')).toContainText('你好')
  await expect(page.locator('.message-row.assistant .message-bubble').last())
    .toContainText('E2E 模拟答案', { timeout: 15_000 })

  const helpful = page.getByRole('button', { name: '有帮助' })
  await expect(helpful).toBeVisible()
  await helpful.click()
  await expect(helpful).toHaveClass(/active/)

  const sessionUrl = page.url()
  expect(sessionUrl).toContain('session=')

  await page.reload()
  await expect(page.locator('.message-row.user .message-bubble')).toContainText('你好')
  await expect(page.locator('.message-row.assistant .message-bubble').last())
    .toContainText('E2E 模拟答案')
  await expect(page.getByRole('button', { name: '有帮助' })).toHaveClass(/active/)
})