import { expect, test } from '@playwright/test'
import { login } from './helpers'

test('普通用户直接访问文档工作台时返回知识库', async ({ page }) => {
  await login(page)
  await page.goto('/knowledge/1')
  await expect(page).toHaveURL(/\/knowledge$/)
  await expect(page.locator('.knowledge-page')).toBeVisible()
  await expect(page.locator('.workspace-page')).toHaveCount(0)
})

test('文档工作台：管理员搜索、筛选与查看详情', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/knowledge/1')

  await expect(page.locator('.workspace-page')).toBeVisible()
  await expect(page.locator('.workspace-page h1')).toHaveText('E2E 知识库')
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(3)
  await expect(page.getByText('索引异常')).toBeVisible()
  await expect(page.getByRole('button', { name: '上传文档' })).toBeVisible()

  await page.getByLabel('搜索文档').fill('FAQ')
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(1)
  await page.getByLabel('搜索文档').fill('')
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(3)

  await page.getByRole('button', { name: '文档状态筛选' }).click()
  await page.getByRole('option', { name: '索引异常', exact: true }).click()
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(1)
  await expect(page.locator('.ui-table tbody tr')).toContainText('FAQ.md')

  await page.getByRole('button', { name: '文档状态筛选' }).click()
  await page.getByRole('option', { name: '已索引', exact: true }).click()
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(1)
  await expect(page.locator('.ui-table tbody tr')).toContainText('部署手册.pdf')

  await page.getByRole('button', { name: '文档状态筛选' }).click()
  await page.getByRole('option', { name: '全部状态' }).click()
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(3)

  await page.getByText('部署手册.pdf', { exact: true }).click()
  await expect(page.getByRole('heading', { name: '部署手册.pdf' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '原文' })).toBeVisible()
  await page.getByRole('tab', { name: /切片/ }).click()
  await expect(page.getByText('这是第一段切片，用于验证切片页签。')).toBeVisible()
  await page.getByLabel('搜索切片').fill('第二章')
  await expect(page.locator('.chunk-card')).toHaveCount(1)
  await expect(page.getByText('这是第二段切片。')).toBeVisible()
  await page.getByRole('button', { name: '预览第 2 页' }).click()
  await expect(page.getByRole('tab', { name: '预览' })).toHaveAttribute('aria-selected', 'true')
  await expect(page.locator('.pdf-preview')).toBeVisible({ timeout: 15_000 })
  await page.getByRole('button', { name: '关闭', exact: true }).click()
  await expect(page.getByRole('heading', { name: '部署手册.pdf' })).toBeHidden()
})

test('文档工作台：管理员可上传并索引文档', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/knowledge/1')
  await expect(page.getByRole('button', { name: '上传文档' })).toBeVisible()
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(3)
  await page.locator('.ui-file-drop__input').setInputFiles({
    name: 'e2e-upload.txt',
    mimeType: 'text/plain',
    buffer: Buffer.from('hello e2e')
  })
  await expect(
    page.locator('.ui-table tbody tr', { hasText: 'e2e-upload.txt' })
  ).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('.ui-table tbody tr')).toHaveCount(4)
  const uploadedRow = page.locator('.ui-table tbody tr', { hasText: 'e2e-upload.txt' })
  await uploadedRow.getByRole('button', { name: '开始索引' }).click()
  await expect(uploadedRow.getByText('已索引')).toBeVisible()
})
