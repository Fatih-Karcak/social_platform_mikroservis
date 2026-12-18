import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs'
import { refreshSession, tokenStore } from './api'

export interface Subscription {
  destination: string
  onMessage: (body: unknown) => void
}

/**
 * Kimliği doğrulanmış STOMP istemcisi oluşturur.
 * - JWT, URL yerine CONNECT frame'inin Authorization header'ında gönderilir.
 * - Her (yeniden) bağlanmadan önce token tazelenir; bağlantı koparsa üstel geri çekilmeyle tekrar dener.
 */
export function createStompClient(
  path: '/ws/chat' | '/ws/notifications',
  subscriptions: Subscription[],
  onStatus?: (connected: boolean) => void,
): Client {
  const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws'
  const subs: StompSubscription[] = []

  const client: Client = new Client({
    brokerURL: `${scheme}://${window.location.host}${path}`,
    reconnectDelay: 2_000,
    maxReconnectDelay: 30_000,
    reconnectTimeMode: 1, // EXPONENTIAL
    heartbeatIncoming: 10_000,
    heartbeatOutgoing: 10_000,
    beforeConnect: async () => {
      let token = tokenStore.get()
      if (!token) token = (await refreshSession())?.accessToken ?? null
      if (!token) {
        await client.deactivate()
        return
      }
      client.connectHeaders = { Authorization: `Bearer ${token}` }
    },
    onConnect: () => {
      onStatus?.(true)
      subs.length = 0
      for (const s of subscriptions) {
        subs.push(
          client.subscribe(s.destination, (msg: IMessage) => {
            try {
              s.onMessage(JSON.parse(msg.body))
            } catch {
              /* bozuk mesaj yok sayılır */
            }
          }),
        )
      }
    },
    onWebSocketClose: () => onStatus?.(false),
    onStompError: async () => {
      // Genellikle süresi dolmuş token: bir sonraki denemede beforeConnect yenisini alır
      onStatus?.(false)
    },
  })
  return client
}
