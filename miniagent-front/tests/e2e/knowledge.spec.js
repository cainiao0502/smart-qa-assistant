import { expect, test } from '@playwright/test'
import { login } from './helpers'

test('知识库列表：搜索、空态、创建与进入文档', async ({ page }) => {
  await login(page)
  await page.goto('/knowledge')

  await expect(page.locator('.knowledge-page')).toBeVisible()
  await expect(page.locator('.knowledge-page h1')).toHaveText('知识库')
  await expect(page.getByText('共 2 个知识库')).toBeVisible()
  await expect(page.locator('.kb-grid .kb-card:not(.kb-card--new)')).toHaveCount(2)
  await expect(page.getByText('索引异常').first()).toBeVisible()
  await expect(page.getByText('只读', { exact: true }).first()).toBeVisible()

  await page.getByLabel('搜索知识库').fill('不存在')
  await expect(page.getByText('没有匹配的知识库')).toBeVisible()
  await page.getByLabel('搜索知识库').fill('')
  await expect(page.locator('.kb-grid .kb-card:not(.kb-card--new)')).toHaveCount(2)

  await page.locator('.page-header').getByRole('button', { name: '新建知识库' }).click()
  await expect(page.getByRole('heading', { name: '新建知识库' })).toBeVisible()
  await page.getByLabel('知识库名称').fill('E2E 新建库')
  await page.getByRole('button', { name: '创建知识库' }).click()
  await expect(page.getByText('E2E 新建库')).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('.kb-grid .kb-card:not(.kb-card--new)')).toHaveCount(3)

  await page.getByText('E2E 知识库', { exact: true }).click()
  await expect(page).toHaveURL(/\/knowledge\/1$/)
  await expect(page.locator('.workspace-page')).toBeVisible()
})