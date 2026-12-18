import { createContext, useContext } from 'react'

export interface RealtimeContextValue {
  chatConnected: boolean
  /** WebSocket bağlıysa STOMP ile, değilse REST ile gönderir. */
  sendChatMessage: (conversationId: string, content: string, clientMessageId: string) => Promise<void>
}

export const RealtimeContext = createContext<RealtimeContextValue | null>(null)

export function useRealtime(): RealtimeContextValue {
  const ctx = useContext(RealtimeContext)
  if (!ctx) throw new Error('useRealtime, RealtimeProvider içinde kullanılmalı')
  return ctx
}
