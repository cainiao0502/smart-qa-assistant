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
    ['/admin/users', '用户管理'],
    ['/admin/audit', '审计日志'],
    ['/admin/mcp', 'MCP 服务'],
    ['/admin/skills', 'Skill'],
    ['/admin/prompts', 'Prompt 模板'],
    ['/admin/retrieval', '检索配置'],
    ['/admin/models', '模型候选'],
    ['/admin/features', '功能开关']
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
  await page.goto('/admin/features')
  await expect(page).toHaveURL(/\/knowledge$/)
})

test('管理员功能开关：Skill 依赖 Agent，关闭 Agent 同时关闭关联能力', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin/features')
  const agent = page.getByRole('switch', { name: '启用 Agent 模式' })
  const skills = page.getByRole('switch', { name: '启用 Skill', exact: true })
  const mcp = page.getByRole('switch', { name: '启用 MCP 外部工具' })
  await expect(agent).toHaveAttribute('aria-checked', 'false')
  await expect(skills).toBeDisabled()
  await expect(mcp).toBeDisabled()

  await agent.click()
  await expect(skills).toBeEnabled()
  await skills.click()
  await expect(skills).toHaveAttribute('aria-checked', 'true')
  await expect(agent).toBeEnabled()
  const saved = page.waitForResponse(response => response.url().endsWith('/api/admin/features') && response.request().method() === 'PUT')
  await agent.click()
  expect((await (await saved).json()).data).toMatchObject({ agentEnabled: false, skillsEnabled: false, mcpEnabled: false })
  await expect(skills).toHaveAttribute('aria-checked', 'false')
  await expect(skills).toBeDisabled()
  await expect(mcp).toBeDisabled()
})
test('用户管理：列表、搜索与改角色/启停流程', async ({ page }) => {
  await login(page, 'e2e_admin')
  await page.goto('/admin/users')

  await expect(page.locator('.users-page h1')).toHaveText('用户管理')
  await expect(page.getByRole('link', { name: '用户管理' })).toBeVisible()

  // 当前登录账号不可在控制台修改自己
  const selfRow = page.locator('.ui-table__row').filter({ hasText: 'e2e_admin' })
  await expect(selfRow).toContainText('当前账号')
  await expect(selfRow).toContainText('不可修改自己')
  await expect(selfRow.getByRole('button')).toHaveCount(0)

  // 锁定 / 停用状态在列表里可见
  await expect(page.locator('.ui-table__row').filter({ hasText: 'bob_locked' })).toContainText('已锁定')
  await expect(page.locator('.ui-table__row').filter({ hasText: 'carol_disabled' })).toContainText('已停用')

  // 搜索用户名
  await page.getByLabel('搜索用户名').fill('alice')
  await page.getByRole('button', { name: '搜索', exact: true }).click()
  await expect(page.locator('.ui-table__row')).toHaveCount(1)

  const aliceRow = page.locator('.ui-table__row').filter({ hasText: 'alice' })
  await expect(aliceRow).toContainText('普通用户')

  // 设为管理员 → 确认 → 角色更新
  await aliceRow.getByRole('button', { name: '设为管理员' }).click()
  await page.locator('.ui-confirm').getByRole('button', { name: '设为管理员' }).click()
  await expect(page.locator('.ui-toast').filter({ hasText: '已更新 alice 的角色' })).toBeVisible()
  await expect(aliceRow).toContainText('管理员')

  // 再降回普通用户，恢复初始状态
  await aliceRow.getByRole('button', { name: '设为普通用户' }).click()
  await page.locator('.ui-confirm').getByRole('button', { name: '降为普通用户' }).click()
  await expect(aliceRow).toContainText('普通用户')

  // 停用 → 启用，恢复初始状态
  await aliceRow.getByRole('button', { name: '停用', exact: true }).click()
  await page.locator('.ui-confirm').getByRole('button', { name: '停用', exact: true }).click()
  await expect(page.locator('.ui-toast').filter({ hasText: '已停用 alice' })).toBeVisible()
  await expect(aliceRow).toContainText('已停用')

  await aliceRow.getByRole('button', { name: '启用', exact: true }).click()
  await expect(page.locator('.ui-toast').filter({ hasText: '已启用 alice' })).toBeVisible()
  await expect(aliceRow).toContainText('启用')
})
