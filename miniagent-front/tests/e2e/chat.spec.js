import { expect, test } from '@playwright/test'

test('登录 → 流式提问 → 反馈 → 刷新恢复历史', async ({ page }) => {
  await page.goto('/')
  await expect(page).toHaveURL(/\/login/)

  await page.locator('.field-input').first().fill('e2e_user')
  await page.locator('.field-input').nth(1).fill('password1234')
  await page.locator('.submit-btn').click()

  await expect(page).toHaveURL(/\/$/)
  await expect(page.locator('.chat-page')).toBeVisible()

  await page.locator('.chat-textarea').fill('你好')
  await page.locator('.chat-textarea').press('Enter')

  await expect(page.locator('.message-row.user .message-bubble')).toContainText('你好')
  await expect(page.locator('.message-row.assistant .message-bubble').last())
    .toContainText('E2E 模拟答案', { timeout: 15_000 })

  // 上下文抽屉：高级检索默认折叠，展开后显示细分参数
  await page.locator('.context-chip').click()
  await expect(page.getByRole('dialog', { name: '对话上下文' })).toBeVisible()
  const advanced = page.locator('.context-advanced')
  await expect(advanced).not.toHaveAttribute('open', '')
  await advanced.locator('summary').click()
  await expect(advanced.getByText('文档类型', { exact: true })).toBeVisible()
  await page.getByRole('dialog', { name: '对话上下文' }).getByRole('button', { name: '关闭' }).click()

  const helpful = page.getByRole('button', { name: '有帮助' })
  await expect(helpful).toBeVisible()
  await helpful.click()
  await expect(helpful).toHaveClass(/active/)

  // 来源收敛到运行检查器：消息行只保留入口，片段列表在“来源”页签
  await page.locator('.message-actions').last().getByRole('button', { name: /来源/ }).click()
  await expect(page.getByRole('dialog', { name: '运行检查器' })).toBeVisible()
  await expect(page.getByRole('button', { name: '参考来源' })).toBeVisible()
  await page.getByRole('dialog', { name: '运行检查器' }).getByRole('button', { name: '关闭' }).click()

  const sessionUrl = page.url()
  expect(sessionUrl).toContain('session=')

  await page.reload()
  await expect(page.locator('.message-row.user .message-bubble')).toContainText('你好')
  await expect(page.locator('.message-row.assistant .message-bubble').last())
    .toContainText('E2E 模拟答案')
  await expect(page.getByRole('button', { name: '有帮助' })).toHaveClass(/active/)
})