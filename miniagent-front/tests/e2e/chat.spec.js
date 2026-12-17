import { expect, test } from '@playwright/test'
import { login } from './helpers'

test('紧凑输入框可以切换和撤下模板，重新编辑后恢复原草稿', async ({ page }) => {
  await login(page)
  const input = page.locator('.chat-textarea')
  const composer = page.locator('.composer')
  const initialHeight = (await composer.boundingBox()).height
  expect(initialHeight).toBeLessThan(112)
  const draft = '  需要保留缩进的正文'
  await input.fill(draft)
  const summary = page.getByRole('button', { name: /总结长文/ })
  const compare = page.getByRole('button', { name: /对比分析/ })
  await summary.click()
  await expect(summary).toHaveAttribute('aria-pressed', 'true')
  await expect.poll(async () => (await composer.boundingBox()).height).toBeGreaterThan(initialHeight)
  await compare.click()
  await expect(summary).toHaveAttribute('aria-pressed', 'false')
  await compare.click()
  await expect(input).toHaveValue(draft)
  await input.fill('先问一个问题')
  await input.press('Enter')
  await expect(page.locator('.message-actions')).toBeVisible()
  expect((await composer.boundingBox()).height).toBeLessThan(100)
  await input.fill('尚未发出的草稿')
  const edit = page.getByRole('button', { name: '重新编辑问题' }).first()
  await edit.click()
  await expect(input).toHaveValue('先问一个问题')
  await input.press('Escape')
  await expect(input).toHaveValue('尚未发出的草稿')
  await edit.click()
  await input.fill('修改后的提问')
  await input.press('Enter')
  await expect(page.locator('.user-bubble').last()).toHaveText('修改后的提问')
  await expect(input).toHaveValue('尚未发出的草稿')
  await expect(page.getByRole('button', { name: '取消编辑' })).toHaveCount(0)
})

test('历史搜索可查看命中摘要并用键盘导航', async ({ page }) => {
  await page.route('**/api/chat/sessions', route => route.fulfill({
    json: { code: 'SUCCESS', data: [
      { sessionId: 'notes', title: '入门指南', preview: '安装完成后检查部署结果' },
      { sessionId: 'docs', title: '部署文档' }
    ] }
  }))
  await page.route('**/api/chat/sessions/docs/messages', route => route.fulfill({
    json: { code: 'SUCCESS', data: [{ role: 'user', content: '部署文档' }] }
  }))
  await login(page)
  const toggle = page.getByRole('button', { name: '搜索对话' })
  await toggle.click()
  const search = page.getByRole('textbox', { name: '搜索对话' })
  await expect(search).toBeFocused()
  await search.fill('部署')
  await expect(page.locator('.match-preview mark')).toHaveText('部署')
  await search.press('ArrowDown')
  await expect(page.locator('.session-main').first()).toBeFocused()
  await page.keyboard.press('ArrowDown')
  await expect(page.locator('.session-main').last()).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page).toHaveURL(/session=docs/)
  await search.press('Escape')
  await expect(toggle).toBeFocused()
})

test('快速切回原会话时丢弃迟到的历史，保留原会话的知识库', async ({ page }) => {
  const sessions = [
    { sessionId: 'first', title: '入门指南', kbId: 1 },
    { sessionId: 'second', title: '常见问题', kbId: 2 }
  ]
  await page.route('**/api/chat/sessions', route => route.fulfill({
    json: { code: 'SUCCESS', data: sessions }
  }))
  let releaseSecond
  const holdSecond = new Promise(resolve => { releaseSecond = resolve })
  await page.route('**/api/chat/sessions/*/messages', async route => {
    const id = route.request().url().split('/').at(-2)
    const session = sessions.find(item => item.sessionId === id)
    if (id === 'second') await holdSecond
    await route.fulfill({ json: {
      code: 'SUCCESS',
      data: [{ role: 'USER', content: session.title, kbId: session.kbId }]
    } })
  })
  await login(page)
  const first = page.getByRole('link', { name: /入门指南/ })
  await first.click()
  await expect(page.locator('.kb-name')).toHaveText('E2E 知识库')
  const pending = page.waitForRequest('**/second/messages')
  await page.getByRole('link', { name: /常见问题/ }).click()
  await pending
  await first.click()
  await expect(page).toHaveURL(/session=first/)
  const finished = page.waitForResponse('**/second/messages')
  releaseSecond()
  await finished
  await expect(page.locator('.message-row.user')).toContainText('入门指南')
  await expect(page.locator('.kb-name')).toHaveText('E2E 知识库')
})

test('从知识库发起多库提问，开启 Agent 后新对话恢复默认设置', async ({ page }) => {
  await page.route('**/api/features', route => route.fulfill({
    json: { code: 'SUCCESS', data: { agentEnabled: true, skillsEnabled: false, mcpEnabled: false, mcpConfigured: false } }
  }))
  await login(page)
  await page.getByRole('link', { name: '知识库', exact: true }).click()
  await page.getByRole('link', { name: '在E2E 知识库中开始提问' }).click()
  const scope = page.getByRole('button', { name: '选择知识库' })
  await expect(scope).toContainText('E2E 知识库')
  await scope.click()
  await page.getByRole('option', { name: '共享知识库' }).click()
  await page.keyboard.press('Escape')
  await expect(scope).toContainText('2 个库')

  const agent = page.getByRole('button', { name: 'Agent', exact: true })
  await agent.click()
  await page.getByRole('button', { name: /交叉对比/ }).click()
  const request = page.waitForRequest('**/api/chat/stream')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  expect((await request).postDataJSON()).toMatchObject({ kbId: 1, kbIds: [1, 2], agentEnabled: true })
  await expect(page.locator('.message-actions')).toBeVisible()

  await page.getByRole('button', { name: '新建对话' }).click()
  await expect(scope).toHaveText('知识库')
  await expect(agent).toHaveAttribute('aria-pressed', 'false')
  await expect(page.locator('.chat-textarea')).toHaveValue('')
})

test('高级功能关闭时隐藏 Agent 和 Skill，普通问答使用标准流程', async ({ page }) => {
  const features = page.waitForResponse('**/api/features')
  await login(page)
  await features
  await expect(page.getByRole('button', { name: 'Agent', exact: true })).toHaveCount(0)
  await page.locator('.context-chip').click()
  const context = page.getByRole('dialog', { name: '对话上下文' })
  await expect(context.getByRole('button', { name: '技能', exact: true })).toHaveCount(0)
  await context.getByRole('button', { name: '关闭' }).click()

  await page.locator('.chat-textarea').fill('如何部署')
  const request = page.waitForRequest('**/api/chat/stream')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  expect((await request).postDataJSON()).toMatchObject({ agentEnabled: false })
  await expect(page.locator('.message-actions')).toBeVisible()
})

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
