import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useQueryClient, type InfiniteData, type QueryClient } from '@tanstack/react-query'
import type { Client } from '@stomp/stompjs'
import { useLocation } from 'react-router'
import { api } from '../lib/api'
import { useCurrentUser } from '../lib/auth-context'
import {
  applyMessageToConversation,
  applyReceipt,
  chatKeys,
  contiguousSeq,
  markMessageFailed,
  moveConversationToTop,
  resetSyncState,
  updateConversation,
  upsertMessage,
  type MessagePages,
} from '../lib/chat-cache'
import { fetchMessagesAfter, keys } from '../lib/queries'
import { RealtimeContext } from '../lib/realtime-context'
import { createStompClient } from '../lib/stomp'
import { useToast } from '../lib/toast-context'
import type { AppNotification, ChatError, ChatEvent, ChatMessage, PagedModel } from '../lib/types'

/** WebSocket ile gönderilen mesajın yankısı bu sürede gelmezse aynı clientMessageId ile REST'e düşülür. */
const ECHO_TIMEOUT_MS = 6_000

interface PendingSend {
  resolve: () => void
  reject: (error: Error) => void
}

/** Boşluk görülen sohbet için bu kadar beklenir: sıra dışı gelen mesaj genellikle hemen arkasından ulaşır. */
const GAP_FILL_DELAY_MS = 1_500

/** Önbelleğin boşluksuz olduğu yerden sonrasını REST ile çeker (idempotent birleştirme). */
async function fillFrom(qc: QueryClient, conversationId: string) {
  const from = contiguousSeq(conversationId, qc.getQueryData<MessagePages>(chatKeys.messages(conversationId)))
  if (from === undefined) return
  try {
    const missed = await fetchMessagesAfter(conversationId, from)
    missed.forEach((m) => upsertMessage(qc, m))
  } catch {
    void qc.invalidateQueries({ queryKey: chatKeys.messages(conversationId) })
  }
}

/** Kopukluk sonrası: açık sohbetlerin kaçırılan mesajları sırayla çekilir, liste tazelenir. */
async function catchUp(qc: QueryClient) {
  void qc.invalidateQueries({ queryKey: chatKeys.conversations })
  const cached = qc.getQueriesData<MessagePages>({ queryKey: ['messages'] })
  await Promise.all(
    cached.map(([key]) => (typeof key[1] === 'string' ? fillFrom(qc, key[1]) : Promise.resolve())),
  )
}

/** Giriş yapmış kullanıcı için sohbet ve bildirim WebSocket bağlantılarını yönetir. */
export function RealtimeProvider({ children }: { children: ReactNode }) {
  const qc = useQueryClient()
  const toast = useToast()
  const me = useCurrentUser()
  const location = useLocation()
  const [chatConnected, setChatConnected] = useState(false)
  const chatClient = useRef<Client | null>(null)
  const pendingSends = useRef(new Map<string, PendingSend>())
  const pathRef = useRef(location.pathname)
  useEffect(() => {
    pathRef.current = location.pathname
  }, [location.pathname])

  useEffect(() => {
    const pending = pendingSends.current
    const gapTimers = new Map<string, number>()
    /** Canlı akışta boşluk varsa (kayıp veya sıra dışı) kısa süre sonra REST ile tamamlanır. */
    const checkGap = (message: ChatMessage) => {
      const id = message.conversationId
      const contiguous = contiguousSeq(id, qc.getQueryData<MessagePages>(chatKeys.messages(id)))
      if (contiguous === undefined || message.seq === undefined || message.seq <= contiguous || gapTimers.has(id)) return
      gapTimers.set(id, window.setTimeout(() => {
        gapTimers.delete(id)
        void fillFrom(qc, id)
      }, GAP_FILL_DELAY_MS))
    }
    const isViewing = (conversationId: string) =>
      pathRef.current === `/messages/${conversationId}` && document.visibilityState === 'visible'

    const acknowledge = (message: ChatMessage) => {
      const client = chatClient.current
      if (!client?.connected || message.senderId === me.id || message.seq === undefined) return
      // Ekrandaysa doğrudan "okundu", değilse "iletildi" (çift tik)
      client.publish({
        destination: isViewing(message.conversationId) ? '/app/chat.read' : '/app/chat.delivered',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ conversationId: message.conversationId, seq: message.seq }),
      })
    }

    const onChatEvent = (body: unknown) => {
      const event = body as ChatEvent
      switch (event.type) {
        case 'message': {
          const { message } = event
          upsertMessage(qc, message)
          checkGap(message)
          if (message.senderId === me.id && message.clientMessageId) {
            pending.get(message.clientMessageId)?.resolve()
          }
          const known = updateConversation(qc, message.conversationId, (c) =>
            applyMessageToConversation(c, message, me.id, isViewing(message.conversationId)),
          )
          if (known) moveConversationToTop(qc, message.conversationId)
          else void qc.invalidateQueries({ queryKey: chatKeys.conversations })
          acknowledge(message)
          break
        }
        case 'receipt':
          updateConversation(qc, event.conversationId, (c) => applyReceipt(c, event, me.id))
          break
        case 'conversation':
          void qc.invalidateQueries({ queryKey: chatKeys.conversations })
          break
      }
    }

    const chat = createStompClient(
      '/ws/chat',
      [
        { destination: '/user/queue/messages', onMessage: onChatEvent },
        {
          destination: '/user/queue/errors',
          onMessage: (body) => {
            const error = body as ChatError
            const waiting = error.clientMessageId ? pending.get(error.clientMessageId) : undefined
            if (waiting) waiting.reject(new Error(error.error))
            else toast.show(error.error || 'İşlem başarısız', 'error')
          },
        },
      ],
      {
        onStatus: setChatConnected,
        onConnected: (reconnected) => {
          if (reconnected) void catchUp(qc)
        },
      },
    )

    const notifications = createStompClient(
      '/ws/notifications',
      [
        {
          destination: '/user/queue/notifications',
          onMessage: (body) => {
            const n = body as AppNotification
            qc.setQueryData<{ unreadCount: number }>(keys.unread, (d) => ({ unreadCount: (d?.unreadCount ?? 0) + 1 }))
            qc.setQueryData<InfiniteData<PagedModel<AppNotification>>>(keys.notifications, (data) => {
              if (!data) return data
              const [first, ...rest] = data.pages
              if (!first || first.content.some((x) => x.id === n.id)) return data
              return { ...data, pages: [{ ...first, content: [n, ...first.content] }, ...rest] }
            })
            toast.show(n.message)
          },
        },
      ],
      {
        onConnected: (reconnected) => {
          if (reconnected) void qc.invalidateQueries({ queryKey: keys.notifications })
        },
      },
    )

    chatClient.current = chat
    chat.activate()
    notifications.activate()
    return () => {
      chatClient.current = null
      pending.forEach((p) => p.reject(new Error('Bağlantı kapandı')))
      pending.clear()
      gapTimers.forEach((t) => window.clearTimeout(t))
      resetSyncState()
      void chat.deactivate()
      void notifications.deactivate()
    }
  }, [qc, toast, me.id])

  /**
   * Önce WebSocket; bağlı değilse veya yankı gelmezse REST. İkisi aynı clientMessageId'yi taşır:
   * sunucu (gönderen, clientMessageId) çiftini tekil tutar, yani yeniden deneme asla çift mesaj üretmez.
   */
  const sendChatMessage = useCallback(
    async (conversationId: string, content: string, clientMessageId: string) => {
      const client = chatClient.current
      if (client?.connected) {
        const echoed = await new Promise<boolean>((resolve, reject) => {
          const timer = window.setTimeout(() => {
            pendingSends.current.delete(clientMessageId)
            resolve(false)
          }, ECHO_TIMEOUT_MS)
          pendingSends.current.set(clientMessageId, {
            resolve: () => {
              window.clearTimeout(timer)
              pendingSends.current.delete(clientMessageId)
              resolve(true)
            },
            reject: (error) => {
              window.clearTimeout(timer)
              pendingSends.current.delete(clientMessageId)
              reject(error)
            },
          })
          client.publish({
            destination: '/app/chat.send',
            headers: { 'content-type': 'application/json' },
            body: JSON.stringify({ conversationId, content, clientMessageId }),
          })
        }).catch((error: unknown) => {
          markMessageFailed(qc, conversationId, clientMessageId, error instanceof Error ? error.message : 'Gönderilemedi')
          throw error
        })
        if (echoed) return
      }
      try {
        const saved = await api<ChatMessage>(`/api/v1/conversations/${conversationId}/messages`, {
          method: 'POST',
          body: { content, clientMessageId },
        })
        upsertMessage(qc, saved)
      } catch (error) {
        markMessageFailed(qc, conversationId, clientMessageId, error instanceof Error ? error.message : 'Gönderilemedi')
        throw error
      }
    },
    [qc],
  )

  const value = useMemo(() => ({ chatConnected, sendChatMessage }), [chatConnected, sendChatMessage])
  return <RealtimeContext.Provider value={value}>{children}</RealtimeContext.Provider>
}
