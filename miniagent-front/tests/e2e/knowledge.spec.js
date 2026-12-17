import { expect, test } from '@playwright/test'
import { login } from './helpers'

test('知识库列表：普通用户搜索并进入问答，隐藏管理信息', async ({ page }) => {
  const documentRequests = []
  page.on('request', request => {
    if (/\/api\/kb\/[^/]+\/documents(?:\?|$)/.test(request.url())) documentRequests.push(request.url())
  })
  await login(page)
  await page.goto('/knowledge')

  await expect(page.locator('.knowledge-page')).toBeVisible()
  await expect(page.locator('.knowledge-page h1')).toHaveText('知识库')
  await expect(page.getByText('共 2 个知识库')).toBeVisible()
  await expect(page.locator('.kb-grid .kb-card:not(.kb-card--new)')).toHaveCount(2)
  await expect(page.getByText('索引异常', { exact: true })).toHaveCount(0)
  expect(documentRequests).toHaveLength(0)
  await expect(page.getByText('只读', { exact: true }).first()).toBeVisible()

  // 服务化权限：普通用户没有创建入口
  await expect(page.locator('.page-header').getByRole('button', { name: '新建知识库' })).toHaveCount(0)
  await expect(page.locator('.kb-card--new')).toHaveCount(0)

  await page.getByLabel('搜索知识库').fill('不存在')
  await expect(page.getByText('没有匹配的知识库')).toBeVisible()
  await page.getByLabel('搜索知识库').fill('')
  await expect(page.locator('.kb-grid .kb-card:not(.kb-card--new)')).toHaveCount(2)

  await page.getByText('E2E 知识库', { exact: true }).click()
  await expect(page).toHaveURL(/\/\?kb=1$/)
  await expect(page.locator('.chat-page')).toBeVisible()
  await expect(page.getByRole('button', { name: '选择知识库' })).toContainText('E2E 知识库')
})

test('知识库创建：仅管理员可新建', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/knowledge')

  await page.locator('.page-header').getByRole('button', { name: '新建知识库' }).click()
  await expect(page.getByRole('heading', { name: '新建知识库' })).toBeVisible()
  await page.getByLabel('知识库名称').fill('E2E 新建库')
  await page.getByRole('button', { name: '创建知识库' }).click()
  await expect(page.getByText('E2E 新建库')).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('.kb-grid .kb-card:not(.kb-card--new)')).toHaveCount(3)
})
