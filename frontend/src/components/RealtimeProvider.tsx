import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useQueryClient, type InfiniteData } from '@tanstack/react-query'
import type { Client } from '@stomp/stompjs'
import { useLocation } from 'react-router'
import { api } from '../lib/api'
import { keys, upsertMessage } from '../lib/queries'
import { RealtimeContext } from '../lib/realtime-context'
import { createStompClient } from '../lib/stomp'
import { useToast } from '../lib/toast-context'
import type { AppNotification, ChatMessage, Conversation, PagedModel } from '../lib/types'

/** Giriş yapmış kullanıcı için sohbet ve bildirim WebSocket bağlantılarını yönetir. */
export function RealtimeProvider({ children }: { children: ReactNode }) {
  const qc = useQueryClient()
  const toast = useToast()
  const location = useLocation()
  const [chatConnected, setChatConnected] = useState(false)
  const chatClient = useRef<Client | null>(null)
  const pathRef = useRef(location.pathname)
  useEffect(() => {
    pathRef.current = location.pathname
  }, [location.pathname])

  useEffect(() => {
    const chat = createStompClient(
      '/ws/chat',
      [
        {
          destination: '/user/queue/messages',
          onMessage: (body) => {
            const message = body as ChatMessage
            upsertMessage(qc, message)
            qc.setQueryData<Conversation[]>(keys.conversations, (list) => {
              if (!list || !list.some((c) => c.id === message.conversationId)) {
                void qc.invalidateQueries({ queryKey: keys.conversations })
                return list
              }
              const viewing = pathRef.current === `/messages/${message.conversationId}`
              return list
                .map((c) =>
                  c.id === message.conversationId
                    ? { ...c, lastMessageAt: message.sentAt, lastMessagePreview: message.content.slice(0, 100), unreadCount: viewing ? 0 : c.unreadCount + 1 }
                    : c,
                )
                .sort((a, b) => (b.lastMessageAt ?? '').localeCompare(a.lastMessageAt ?? ''))
            })
          },
        },
        {
          destination: '/user/queue/errors',
          onMessage: (body) => toast.show((body as { error?: string }).error ?? 'Mesaj gönderilemedi', 'error'),
        },
      ],
      setChatConnected,
    )

    const notifications = createStompClient('/ws/notifications', [
      {
        destination: '/user/queue/notifications',
        onMessage: (body) => {
          const n = body as AppNotification
          qc.setQueryData<{ unreadCount: number }>(keys.unread, (d) => ({ unreadCount: (d?.unreadCount ?? 0) + 1 }))
          qc.setQueryData<InfiniteData<PagedModel<AppNotification>>>(keys.notifications, (data) => {
            if (!data) return data
            const [first, ...rest] = data.pages
            if (!first) return data
            return { ...data, pages: [{ ...first, content: [n, ...first.content] }, ...rest] }
          })
          // Mesaj bildirimleri sohbet ekranındayken toast olarak gösterilmez
          if (!(n.type === 'NEW_MESSAGE' && pathRef.current.startsWith('/messages'))) {
            toast.show(n.message)
          }
        },
      },
    ])

    chatClient.current = chat
    chat.activate()
    notifications.activate()
    return () => {
      chatClient.current = null
      void chat.deactivate()
      void notifications.deactivate()
    }
  }, [qc, toast])

  const sendChatMessage = useCallback(async (conversationId: string, content: string, clientMessageId: string) => {
    const client = chatClient.current
    if (client?.connected) {
      client.publish({
        destination: '/app/chat.send',
        body: JSON.stringify({ conversationId, content, clientMessageId }),
      })
      return
    }
    const saved = await api<ChatMessage>(`/api/v1/conversations/${conversationId}/messages`, {
      method: 'POST',
      body: { content, clientMessageId },
    })
    upsertMessage(qc, saved)
  }, [qc])

  const value = useMemo(() => ({ chatConnected, sendChatMessage }), [chatConnected, sendChatMessage])
  return <RealtimeContext.Provider value={value}>{children}</RealtimeContext.Provider>
}
