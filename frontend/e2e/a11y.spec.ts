import AxeBuilder from '@axe-core/playwright'
import { expect, test, type Page } from '@playwright/test'
import { openConversationWith, registerUser, sendMessage } from './helpers'

/** WCAG 2.1 A/AA otomatik denetimi: ciddi ve kritik ihlal olmamalı (renk kontrastı dahil). */
async function audit(page: Page, name: string) {
  const result = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze()
  const serious = result.violations.filter((v) => v.impact === 'serious' || v.impact === 'critical')
  expect(serious.map((v) => `${name}: ${v.id} (${v.nodes.length}) ${v.nodes[0]?.target.join(' ')}`)).toEqual([])
}

test('giriş ve kayıt sayfaları', async ({ page }) => {
  await page.goto('/login')
  await expect(page.getByRole('button', { name: 'Giriş yap' })).toBeVisible()
  await audit(page, 'login')
  await page.goto('/register')
  await expect(page.getByRole('button', { name: 'Kayıt ol' })).toBeVisible()
  await audit(page, 'register')
})

test('akış, profil, bildirimler ve mesajlar', async ({ browser }) => {
  const a = await registerUser(browser, 'a11y')
  const b = await registerUser(browser, 'a11yb')
  await a.page.getByPlaceholder('Neler oluyor?').fill('erişilebilirlik')
  await a.page.getByRole('button', { name: 'Paylaş' }).click()
  await expect(a.page.getByText('erişilebilirlik').first()).toBeVisible()
  await audit(a.page, 'feed')

  await a.page.goto(`/u/${b.username}`)
  await expect(a.page.getByRole('button', { name: 'Mesaj' })).toBeVisible()
  await audit(a.page, 'profile')

  await a.page.goto('/notifications')
  await expect(a.page.getByRole('heading', { name: 'Bildirimler' })).toBeVisible()
  await audit(a.page, 'notifications')

  const conversationId = await openConversationWith(a, b)
  await sendMessage(a.page, 'merhaba')
  await expect(a.page.getByTestId('chat-message')).toContainText('merhaba')
  await audit(a.page, 'messages')

  // "Gönderiliyor" durumu da denetlenir: sunucu onayı gecikince (ör. yeniden bağlanma) kullanıcı bu hâli görür.
  // Gönderim çerçevesi düşürülür ve REST yedeği askıda tutulur, böylece mesaj deterministik olarak beklemede kalır.
  await a.context.routeWebSocket(/\/ws\/chat/, (ws) => {
    const server = ws.connectToServer()
    ws.onMessage((frame) => {
      if (typeof frame === 'string' && frame.includes('/app/chat.send')) return
      server.send(frame)
    })
  })
  await a.page.route('**/api/v1/conversations/*/messages', (route) =>
    route.request().method() === 'POST' ? new Promise<void>(() => {}) : route.continue())
  await a.page.goto(`/messages/${conversationId}`)
  await expect(a.page.getByTestId('chat-message')).toHaveCount(1)
  await sendMessage(a.page, 'beklemede')
  await expect(a.page.getByTestId('chat-message').last()).toContainText('gönderiliyor')
  await audit(a.page, 'messages-pending')
})
