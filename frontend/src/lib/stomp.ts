import { Client, type IMessage } from '@stomp/stompjs'
import { notifySessionExpired, refreshSession, tokenExpiresWithin, tokenStore } from './api'

export interface Subscription {
  destination: string
  onMessage: (body: unknown) => void
}

export interface StompCallbacks {
  /** Bağlantı durumu (arayüzde "yeniden bağlanıyor" göstergesi için). */
  onStatus?: (connected: boolean) => void
  /**
   * Her başarılı bağlantıda çağrılır; {@code reconnected} true ise önceki bağlantı kopmuştu ve
   * aradaki olaylar kaçırılmış olabilir: çağıran REST ile senkronlamalıdır.
   */
  onConnected?: (reconnected: boolean) => void
}

/** Sunucunun süresi dolmuş/iptal edilmiş oturumu kapatırken gönderdiği ERROR mesajı. */
export const SESSION_EXPIRED = 'SESSION_EXPIRED'

/**
 * Kimliği doğrulanmış STOMP istemcisi oluşturur.
 * - JWT, URL yerine CONNECT frame'inin Authorization header'ında gönderilir.
 * - Her (yeniden) bağlanmadan önce token'ın en az 30 sn geçerli olduğu kontrol edilir, değilse tazelenir.
 * - Sunucu oturumu reddederse (süre doldu, "tüm cihazlardan çıkış") sonraki denemede token zorla tazelenir;
 *   tazelenemiyorsa oturum sonlandırılır (sonsuz yeniden bağlanma döngüsü olmaz).
 * - Bağlantı koparsa üstel geri çekilmeyle tekrar dener.
 */
export function createStompClient(
  path: '/ws/chat' | '/ws/notifications',
  subscriptions: Subscription[],
  callbacks: StompCallbacks = {},
): Client {
  const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws'
  let forceRefresh = false
  let connectedBefore = false

  const client: Client = new Client({
    brokerURL: `${scheme}://${window.location.host}${path}`,
    reconnectDelay: 2_000,
    maxReconnectDelay: 30_000,
    reconnectTimeMode: 1, // EXPONENTIAL
    heartbeatIncoming: 10_000,
    heartbeatOutgoing: 10_000,
    beforeConnect: async () => {
      let token = tokenStore.get()
      if (forceRefresh || tokenExpiresWithin(token, 30)) {
        forceRefresh = false
        token = (await refreshSession())?.accessToken ?? null
        if (!token) {
          await client.deactivate()
          notifySessionExpired()
          return
        }
      }
      client.connectHeaders = { Authorization: `Bearer ${token}` }
    },
    onConnect: () => {
      callbacks.onStatus?.(true)
      for (const s of subscriptions) {
        client.subscribe(s.destination, (msg: IMessage) => {
          let body: unknown
          try {
            body = JSON.parse(msg.body)
          } catch {
            return // bozuk mesaj yok sayılır
          }
          s.onMessage(body)
        })
      }
      callbacks.onConnected?.(connectedBefore)
      connectedBefore = true
    },
    onWebSocketClose: () => callbacks.onStatus?.(false),
    onStompError: (frame) => {
      // CONNECT reddi veya oturum süresi doldu: bir sonraki denemede yeni token alınır
      const message = frame.headers.message ?? ''
      if (message.includes(SESSION_EXPIRED) || message.toLowerCase().includes('kimlik')) forceRefresh = true
      callbacks.onStatus?.(false)
    },
  })
  return client
}
