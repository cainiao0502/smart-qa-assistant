export async function login(page, username = 'e2e') {
  await page.goto('/')
  await page.locator('.field-input').first().fill(username)
  await page.locator('.field-input').nth(1).fill('password1234')
  await page.locator('.submit-btn').click()
  await page.locator('.chat-page').waitFor({ state: 'visible', timeout: 15000 })
}