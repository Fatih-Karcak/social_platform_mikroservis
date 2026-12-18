import { expect, type Browser, type BrowserContext, type Page } from '@playwright/test'

export interface TestUser {
  id: string
  username: string
  password: string
  context: BrowserContext
  page: Page
}

let counter = 0
export const uniqueName = (prefix: string) =>
  `${prefix}_${Date.now().toString(36)}${(counter++).toString(36)}${Math.random().toString(36).slice(2, 5)}`.slice(0, 30)

/**
 * Kullanıcıyı API ile kaydeder (hızlı ve deterministik); refresh cookie'si bu bağlamda kalır,
 * böylece sayfa açıldığında uygulama oturumu gerçek akışla geri yükler.
 */
export async function registerUser(browser: Browser, prefix: string): Promise<TestUser> {
  const context = await browser.newContext()
  const username = uniqueName(prefix)
  const password = 'E2e-Passw0rd'
  const res = await context.request.post('/api/v1/auth/register', {
    headers: { 'X-Requested-With': 'XMLHttpRequest' },
    data: { username, email: `${username}@example.test`, password },
  })
  expect(res.status(), await res.text()).toBe(201)
  const body = (await res.json()) as { user: { id: string } }
  const page = await context.newPage()
  await page.goto('/')
  await expect(page.getByRole('navigation', { name: 'Ana menü' })).toBeVisible()
  return { id: body.user.id, username, password, context, page }
}

/** Bildirim ve sohbet WebSocket'lerinin bağlandığından emin olmak için kısa bekleme yerine durum gözlenir. */
export async function openConversationWith(from: TestUser, to: TestUser): Promise<string> {
  await from.page.goto(`/u/${to.username}`)
  await from.page.getByRole('button', { name: 'Mesaj' }).click()
  await expect(from.page).toHaveURL(/\/messages\/[a-f0-9]{24}$/)
  return from.page.url().split('/').pop()!
}

export async function sendMessage(page: Page, text: string) {
  await page.getByLabel('Mesaj yaz').fill(text)
  await page.getByRole('button', { name: 'Gönder' }).click()
}
