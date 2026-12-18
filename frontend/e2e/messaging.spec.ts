import { expect, test, type WebSocketRoute } from '@playwright/test'
import { openConversationWith, registerUser, sendMessage } from './helpers'

test.describe('Mesajlaşma', () => {
  test('gerçek zamanlı iletim, okundu bilgisi ve okunmamış rozeti', async ({ browser }) => {
    const ali = await registerUser(browser, 'ali')
    const veli = await registerUser(browser, 'veli')

    const conversationId = await openConversationWith(ali, veli)
    await sendMessage(ali.page, 'Merhaba Veli!')

    // Gönderen: mesaj onaylanır ("gönderiliyor…" kaybolur)
    const sent = ali.page.getByTestId('chat-message').filter({ hasText: 'Merhaba Veli!' })
    await expect(sent).toBeVisible()
    await expect(sent).not.toContainText('gönderiliyor')

    // Alıcı: sayfa yenilemeden menüde okunmamış rozeti
    await veli.page.goto('/')
    await expect(veli.page.getByRole('link', { name: /Mesajlar/ }).first()).toContainText('1')

    // Alıcı sohbeti açar → gönderende "okundu"
    await veli.page.goto(`/messages/${conversationId}`)
    await expect(veli.page.getByTestId('chat-message').filter({ hasText: 'Merhaba Veli!' })).toBeVisible()
    await expect(sent).toContainText('okundu')

    // Sohbet açıkken gelen yanıt anında görünür ve gönderende sıralı listelenir
    await sendMessage(veli.page, 'Selam Ali')
    await expect(ali.page.getByTestId('chat-message').last()).toContainText('Selam Ali')
    await expect(veli.page.getByRole('link', { name: /Mesajlar/ }).first()).not.toContainText(/\d/)
  })

  test('bağlantı koptuğunda kaçırılan mesajlar yeniden bağlanınca sırasıyla gelir', async ({ browser }) => {
    const ayse = await registerUser(browser, 'ayse')
    const fatma = await registerUser(browser, 'fatma')
    const conversationId = await openConversationWith(ayse, fatma)
    await sendMessage(ayse.page, 'ilk')

    // Fatma'nın sohbet WebSocket'i bir vekil üzerinden geçer: kesinti gerçekten simüle edilebilsin
    let outage = false
    const sockets: WebSocketRoute[] = []
    await fatma.context.routeWebSocket(/\/ws\/chat/, (ws) => {
      if (outage) {
        void ws.close()
        return
      }
      ws.connectToServer()
      sockets.push(ws)
    })
    await fatma.page.goto(`/messages/${conversationId}`)
    await expect(fatma.page.getByTestId('chat-message')).toHaveCount(1)
    await expect(fatma.page.getByText('Bağlantı yeniden kuruluyor')).toBeHidden()

    outage = true
    await Promise.all(sockets.map((ws) => ws.close()))
    await expect(fatma.page.getByRole('status').filter({ hasText: 'Bağlantı yeniden kuruluyor' })).toBeVisible()
    for (const text of ['ikinci', 'üçüncü', 'dördüncü']) await sendMessage(ayse.page, text)
    await expect(ayse.page.getByTestId('chat-message').last()).not.toContainText('gönderiliyor')

    outage = false
    await expect(fatma.page.getByTestId('chat-message')).toHaveText([/ilk/, /ikinci/, /üçüncü/, /dördüncü/], { timeout: 45_000 })
    await expect(fatma.page.getByText('Bağlantı yeniden kuruluyor')).toBeHidden()
  })

  test('canlı akışta kaybolan bir mesaj boşluk tespitiyle REST üzerinden tamamlanır', async ({ browser }) => {
    const sender = await registerUser(browser, 'gonderen')
    const reader = await registerUser(browser, 'okuyan')
    const conversationId = await openConversationWith(sender, reader)
    await sendMessage(sender.page, 'bir')

    // Sunucudan gelen "iki" çerçevesi yolda düşürülür (instance'lar arası pub/sub kaybı benzetimi)
    await reader.context.routeWebSocket(/\/ws\/chat/, (ws) => {
      const server = ws.connectToServer()
      server.onMessage((frame) => {
        if (typeof frame === 'string' && frame.includes('"content":"iki"')) return
        ws.send(frame)
      })
    })
    await reader.page.goto(`/messages/${conversationId}`)
    await expect(reader.page.getByTestId('chat-message')).toHaveText([/bir/])

    await sendMessage(sender.page, 'iki')
    await expect(sender.page.getByTestId('chat-message').last()).not.toContainText('gönderiliyor')
    await sendMessage(sender.page, 'üç')
    await expect(reader.page.getByTestId('chat-message')).toHaveText([/bir/, /iki/, /üç/])
  })

  test('sohbete dahil olmayan kullanıcı başkasının sohbetini okuyamaz', async ({ browser }) => {
    const a = await registerUser(browser, 'a')
    const b = await registerUser(browser, 'b')
    const outsider = await registerUser(browser, 'x')
    const conversationId = await openConversationWith(a, b)
    await sendMessage(a.page, 'gizli')

    const res = await outsider.page.evaluate(async (id) => {
      const refresh = await fetch('/api/v1/auth/refresh', { method: 'POST', headers: { 'X-Requested-With': 'XMLHttpRequest' } })
      const { accessToken } = (await refresh.json()) as { accessToken: string }
      const r = await fetch(`/api/v1/conversations/${id}/messages`, { headers: { Authorization: `Bearer ${accessToken}` } })
      return { status: r.status, body: await r.text() }
    }, conversationId)
    expect(res.status).toBe(404)
    expect(res.body).not.toContain('gizli')
  })
})
