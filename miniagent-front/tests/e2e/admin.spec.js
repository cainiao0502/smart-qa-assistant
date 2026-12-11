import { expect, test } from '@playwright/test'
import { login } from './helpers'

test('管理壳：深链、分组导航与旧链接重定向', async ({ page }) => {
  await login(page, 'e2e_admin')

  await page.goto('/admin')
  await expect(page).toHaveURL(/\/admin\/overview$/)
  await expect(page.locator('.admin-page h1')).toHaveText('运营概览')
  await expect(page.getByRole('link', { name: '运营概览' })).toBeVisible()

  await page.goto('/admin?tab=unknown')
  await expect(page).toHaveURL(/\/admin\/overview$/)

  await page.goto('/admin?tab=mcp')
  await expect(page).toHaveURL(/\/admin\/mcp$/)
  await expect(page.locator('.admin-page')).toBeVisible()
  await expect(page.getByRole('link', { name: 'MCP 服务' })).toBeVisible()

  await page.goto('/mcp')
  await expect(page).toHaveURL(/\/admin\/mcp$/)

  await page.goto('/skills')
  await expect(page).toHaveURL(/\/admin\/skills$/)
  await expect(page.locator('.admin-page')).toBeVisible()

  await page.goto('/admin/prompts')
  await expect(page).toHaveURL(/\/admin\/prompts$/)
  await expect(page.locator('.admin-page')).toBeVisible()

  await page.goto('/admin?tab=kb')
  await expect(page).toHaveURL(/\/knowledge$/)
})

test('管理端页面共用统一页头', async ({ page }) => {
  await login(page, 'e2e_admin')

  const sections = [
    ['/admin/overview', '运营概览'],
    ['/admin/mcp', 'MCP 服务'],
    ['/admin/skills', 'Skill'],
    ['/admin/prompts', 'Prompt 模板'],
    ['/admin/retrieval', '检索配置'],
    ['/admin/models', '模型候选']
  ]

  for (const [path, title] of sections) {
    await page.goto(path)
    await expect(page.locator('.admin-page h1')).toHaveText(title)
    await expect(page.locator('.el-button')).toHaveCount(0)
  }
})

test('Prompt 模板：编辑后可发布并刷新版本', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin/prompts')

  await expect(page.locator('.prompt-item')).toHaveCount(2)
  await page.locator('.prompt-item').first().click()

  const editor = page.locator('.prompt-content-input')
  await expect(editor).toBeVisible()
  const original = await editor.inputValue()
  await editor.fill(`${original}\n\n补充：引用时要标注来源。`)

  const publish = page.getByRole('button', { name: '发布并生效' })
  await expect(publish).toBeEnabled()
  await publish.click()

  await expect(page.locator('.ui-toast').filter({ hasText: '已发布 v' })).toBeVisible()
  await expect(page.locator('.editor-footer__state')).toContainText('无未保存修改')
})

test('MCP 服务：停止与重新启动', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin/mcp')

  await page.locator('.mcp-item').first().click()
  await page.getByRole('button', { name: '停止', exact: true }).click()
  await expect(page.locator('.ui-toast').filter({ hasText: 'MCP 服务已停止' })).toBeVisible()

  await page.getByRole('button', { name: '启动', exact: true }).click()
  await expect(page.locator('.ui-toast').filter({ hasText: 'MCP 服务已启动' })).toBeVisible()
})

test('检索配置：覆盖一项并保存', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin/retrieval')

  await expect(page.locator('.retrieval-field').first()).toBeVisible()
  await page.getByRole('switch', { name: '召回条数 topK：继承全局' }).click()
  await page.getByLabel('召回条数 topK', { exact: true }).fill('7')
  await page.getByRole('button', { name: '保存', exact: true }).click()
  await expect(page.locator('.ui-toast').filter({ hasText: '检索配置已保存' })).toBeVisible()
})

test('模型候选：新建候选并重载路由', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin/models')

  await page.getByRole('button', { name: '新建候选' }).click()
  await page.getByLabel('Provider', { exact: true }).fill('e2e-provider')
  await page.getByLabel('Model', { exact: true }).fill('e2e-model')
  await page.getByLabel('Base URL', { exact: true }).fill('https://e2e.example/v1')
  await page.getByLabel('API Key', { exact: true }).fill('sk-e2e-1234')
  await page.getByRole('button', { name: '保存', exact: true }).click()

  await expect(page.locator('.ui-toast').filter({ hasText: '候选已创建' })).toBeVisible()
  await expect(page.locator('.ui-toast').filter({ hasText: '路由已重载' })).toBeVisible()
})

test('知识库：管理员开关普通用户可检索', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/knowledge')

  const card = page.locator('.kb-card').filter({ hasText: 'E2E 知识库' }).first()
  const toggle = card.getByRole('switch', { name: '普通用户可检索' })
  await expect(toggle).toBeVisible()
  await toggle.click()

  await expect(page.locator('.ui-toast').filter({ hasText: '已允许普通用户检索' })).toBeVisible()
})

test('Skill：打开调试抽屉并执行', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin/skills')

  await page.locator('.skill-item').first().click()
  await page.getByRole('button', { name: '调试', exact: true }).click()
  await page.getByLabel('调试问题').fill('请审查这段代码')
  await page.getByLabel('最多问题数').fill('3')
  await page.getByRole('button', { name: '调试执行', exact: true }).click()

  await expect(page.locator('.ui-toast').filter({ hasText: 'Skill 调试执行完成' })).toBeVisible()
  await expect(page.getByText('这是 E2E 调试输出。')).toBeVisible()
})

test('普通用户访问管理端回落到知识库', async ({ page }) => {
  await login(page)

  await page.goto('/admin/mcp')
  await expect(page).toHaveURL(/\/knowledge$/)
  await expect(page.locator('.knowledge-page')).toBeVisible()
})