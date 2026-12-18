import { expect, test } from '@playwright/test'
import { registerUser, uniqueName } from './helpers'

test('kayıt formu, gönderi paylaşma ve XSS denemesinin metin olarak gösterilmesi', async ({ page }) => {
  let dialog = false
  page.on('dialog', async (d) => {
    dialog = true
    await d.dismiss()
  })
  const username = uniqueName('smoke')
  await page.goto('/register')
  await page.getByLabel('Kullanıcı adı').fill(username)
  await page.getByLabel('E-posta').fill(`${username}@example.test`)
  await page.getByLabel('Şifre').fill('Smoke-Passw0rd')
  await page.getByRole('button', { name: 'Kayıt ol' }).click()
  await expect(page.getByPlaceholder('Neler oluyor?')).toBeVisible()

  const payload = `<img src=x onerror=alert(1)> merhaba ${username}`
  await page.getByPlaceholder('Neler oluyor?').fill(payload)
  await page.getByRole('button', { name: 'Paylaş' }).click()
  await expect(page.getByText(payload).first()).toBeVisible()
  expect(dialog).toBe(false)
})

test('beğeni, yazara gerçek zamanlı bildirim olarak ulaşır', async ({ browser }) => {
  const author = await registerUser(browser, 'yazar')
  const fan = await registerUser(browser, 'hayran')
  const text = `bildirim testi ${author.username}`
  await author.page.getByPlaceholder('Neler oluyor?').fill(text)
  await author.page.getByRole('button', { name: 'Paylaş' }).click()
  await expect(author.page.getByText(text)).toBeVisible()

  await fan.page.goto(`/u/${author.username}`)
  await fan.page.getByRole('article').filter({ hasText: text }).getByRole('button', { name: 'Beğen' }).click()

  await expect(author.page.getByText(`${fan.username} gönderini beğendi`).first()).toBeVisible({ timeout: 30_000 })
})

test('tüm cihazlardan çıkış diğer oturumları da sonlandırır', async ({ browser }) => {
  const user = await registerUser(browser, 'cikis')
  // Aynı hesabın ikinci cihazı
  const other = await browser.newContext()
  const login = await other.request.post('/api/v1/auth/login', {
    headers: { 'X-Requested-With': 'XMLHttpRequest' },
    data: { usernameOrEmail: user.username, password: user.password },
  })
  expect(login.ok()).toBe(true)
  const otherPage = await other.newPage()
  await otherPage.goto('/')
  await expect(otherPage.getByRole('navigation', { name: 'Ana menü' })).toBeVisible()

  await user.page.goto('/settings')
  user.page.once('dialog', (d) => d.accept())
  await user.page.getByRole('button', { name: 'Tüm cihazlardan çıkış yap' }).click()
  await expect(user.page).toHaveURL(/\/login/)

  await otherPage.reload()
  await expect(otherPage).toHaveURL(/\/login/)
})
