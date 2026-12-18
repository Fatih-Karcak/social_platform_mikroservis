import type { InfiniteData, QueryClient } from '@tanstack/react-query'
import type { ChatMessage, Conversation, ConversationPage } from './types'

/**
 * Sohbet önbelleğinin saf (yan etkisiz) dönüşümleri. Gerçek zamanlı olaylar sırasız, tekrarlı veya
 * yeniden bağlanınca toplu gelebilir: tüm işlemler idempotenttir ve sıra her zaman sunucunun {@code seq}'idir.
 */

export const chatKeys = {
  conversations: ['conversations', 'list'] as const,
  conversation: (id: string) => ['conversations', 'detail', id] as const,
  messages: (conversationId: string) => ['messages', conversationId] as const,
}

export type MessagePages = InfiniteData<ChatMessage[], number | null>
export type ConversationPages = InfiniteData<ConversationPage, string | null>

const sameMessage = (a: ChatMessage, b: ChatMessage) =>
  a.id === b.id || (!!a.clientMessageId && a.clientMessageId === b.clientMessageId && a.senderId === b.senderId)

/** Yeniden eskiye: sırası olmayan (henüz onaylanmamış) mesajlar en yenidir. */
export function compareNewestFirst(a: ChatMessage, b: ChatMessage): number {
  const sa = a.seq ?? Number.MAX_SAFE_INTEGER
  const sb = b.seq ?? Number.MAX_SAFE_INTEGER
  if (sa !== sb) return sb - sa
  return b.sentAt.localeCompare(a.sentAt)
}

/** Mesajı ekler veya (id / clientMessageId ile) günceller; sunucu kopyası iyimser kopyanın yerini alır. */
export function mergeMessage(data: MessagePages | undefined, message: ChatMessage): MessagePages | undefined {
  if (!data) return data
  const pageIndex = data.pages.findIndex((p) => p.some((m) => sameMessage(m, message)))
  if (pageIndex >= 0) {
    return {
      ...data,
      pages: data.pages.map((p, i) => {
        if (i !== pageIndex) return p
        const replaced = p.map((m) => (sameMessage(m, message) ? mergeFields(m, message) : m))
        return i === 0 ? [...replaced].sort(compareNewestFirst) : replaced
      }),
    }
  }
  const [first = [], ...rest] = data.pages
  return { ...data, pages: [[message, ...first].sort(compareNewestFirst), ...rest] }
}

/** Onaylanmış bir mesaj, geç gelen iyimser/başarısız kopyayla asla geri alınmaz. */
function mergeFields(existing: ChatMessage, incoming: ChatMessage): ChatMessage {
  if (existing.seq !== undefined && incoming.seq === undefined) return existing
  return incoming
}

export function removeMessageFrom(data: MessagePages | undefined, clientMessageId: string): MessagePages | undefined {
  if (!data) return data
  return { ...data, pages: data.pages.map((p) => p.filter((m) => m.clientMessageId !== clientMessageId || m.seq !== undefined)) }
}

export function markFailedIn(data: MessagePages | undefined, clientMessageId: string, reason: string): MessagePages | undefined {
  if (!data) return data
  return {
    ...data,
    pages: data.pages.map((p) =>
      p.map((m) => (m.clientMessageId === clientMessageId && m.seq === undefined ? { ...m, pending: false, failed: reason } : m)),
    ),
  }
}

/**
 * Senkron durumu: sohbet başına sunucudan (REST) doğrulanmış en yüksek sıra. Bu sıraya kadar önbellek
 * tamdır; aradaki boşluklar gerçek boşluktur (ör. yarışta tahsis edilip kullanılmayan seq).
 * Bunun üstündeki mesajlar canlı olaylarla gelir ve SIRASIZ ya da EKSİK olabilir: Redis pub/sub en fazla
 * bir kez iletir, eşzamanlı gönderimler sıra dışı yayınlanabilir.
 */
const verifiedSeq = new Map<string, number>()

export function markVerified(conversationId: string, seq: number): void {
  verifiedSeq.set(conversationId, Math.max(verifiedSeq.get(conversationId) ?? 0, seq))
}

export function resetSyncState(): void {
  verifiedSeq.clear()
}

/**
 * Önbelleğin boşluksuz olduğu en yüksek sıra: doğrulanmış sıradan başlayıp ardışık mesajlar boyunca ilerler.
 * Yeniden bağlanınca veya boşluk görülünce {@code after} bundan istenir. Sohbet henüz REST ile hiç
 * yüklenmediyse undefined (senkronlanacak bir şey yok).
 */
export function contiguousSeq(conversationId: string, data: MessagePages | undefined): number | undefined {
  const verified = verifiedSeq.get(conversationId)
  if (verified === undefined || !data) return undefined
  const present = new Set<number>()
  for (const page of data.pages) for (const m of page) if (m.seq !== undefined && m.seq > verified) present.add(m.seq)
  let seq = verified
  while (present.has(seq + 1)) seq++
  return seq
}

/** Önbellekteki en yüksek onaylanmış sıra. */
export function newestSeq(data: MessagePages | undefined): number {
  let max = 0
  for (const page of data?.pages ?? []) for (const m of page) if (m.seq !== undefined && m.seq > max) max = m.seq
  return max
}

/** Yeni mesajın sohbet özetine etkisi. Aynı veya eski olay tekrar gelirse sayaç artmaz. */
export function applyMessageToConversation(
  c: Conversation,
  message: ChatMessage,
  meId: string,
  viewing: boolean,
): Conversation {
  const seq = message.seq ?? 0
  if (seq <= c.lastMessageSeq) return c
  const mine = message.senderId === meId
  const myRead = mine || viewing ? seq : (c.readSeq[meId] ?? 0)
  return {
    ...c,
    lastMessageSeq: seq,
    lastMessageAt: message.sentAt,
    lastMessagePreview: message.content.slice(0, 100),
    lastSenderId: message.senderId,
    unreadCount: mine ? c.unreadCount : viewing ? 0 : c.unreadCount + 1,
    readSeq: mine ? { ...c.readSeq, [meId]: Math.max(myRead, c.readSeq[meId] ?? 0) } : c.readSeq,
  }
}

/** Okundu/iletildi bilgisi; değerler yalnızca ileri gider (sırasız gelen eski olay geri almaz). */
export function applyReceipt(
  c: Conversation,
  receipt: { userId: string; readSeq: number; deliveredSeq: number },
  meId: string,
): Conversation {
  const readSeq = { ...c.readSeq, [receipt.userId]: Math.max(c.readSeq[receipt.userId] ?? 0, receipt.readSeq) }
  const deliveredSeq = {
    ...c.deliveredSeq,
    [receipt.userId]: Math.max(c.deliveredSeq[receipt.userId] ?? 0, receipt.deliveredSeq),
  }
  const unreadCount = receipt.userId === meId ? Math.max(0, c.lastMessageSeq - (readSeq[meId] ?? 0)) : c.unreadCount
  return { ...c, readSeq, deliveredSeq, unreadCount }
}

export type DeliveryState = 'pending' | 'failed' | 'sent' | 'delivered' | 'read'

/** Kendi mesajım için durum: grupta "okundu" tüm diğer üyeler okuduğunda gösterilir. */
export function deliveryState(message: ChatMessage, conversation: Conversation | undefined, meId: string): DeliveryState {
  if (message.failed) return 'failed'
  if (message.pending || message.seq === undefined) return 'pending'
  if (!conversation) return 'sent'
  const others = conversation.participantIds.filter((id) => id !== meId)
  if (others.length === 0) return 'sent'
  const seq = message.seq
  if (others.every((id) => (conversation.readSeq[id] ?? 0) >= seq)) return 'read'
  if (others.every((id) => (conversation.deliveredSeq[id] ?? 0) >= seq)) return 'delivered'
  return 'sent'
}

// ---------------------------------------------------------------- önbellek yazıcıları

export function upsertMessage(qc: QueryClient, message: ChatMessage): void {
  qc.setQueryData<MessagePages>(chatKeys.messages(message.conversationId), (d) => mergeMessage(d, message))
}

export function removeMessage(qc: QueryClient, conversationId: string, clientMessageId: string): void {
  qc.setQueryData<MessagePages>(chatKeys.messages(conversationId), (d) => removeMessageFrom(d, clientMessageId))
}

export function markMessageFailed(qc: QueryClient, conversationId: string, clientMessageId: string, reason: string): void {
  qc.setQueryData<MessagePages>(chatKeys.messages(conversationId), (d) => markFailedIn(d, clientMessageId, reason))
}

/** Sohbeti hem listede hem ayrıntı önbelleğinde günceller. Listede yoksa false döner. */
export function updateConversation(qc: QueryClient, id: string, fn: (c: Conversation) => Conversation): boolean {
  qc.setQueryData<Conversation>(chatKeys.conversation(id), (c) => (c ? fn(c) : c))
  let found = false
  qc.setQueryData<ConversationPages>(chatKeys.conversations, (data) => {
    if (!data) return data
    return {
      ...data,
      pages: data.pages.map((p) => ({
        ...p,
        items: p.items.map((c) => {
          if (c.id !== id) return c
          found = true
          return fn(c)
        }),
      })),
    }
  })
  return found
}

/** En son mesaj alan sohbeti listenin başına taşır (listeler lastMessageAt'e göre sıralıdır). */
export function moveConversationToTop(qc: QueryClient, id: string): void {
  qc.setQueryData<ConversationPages>(chatKeys.conversations, (data) => {
    if (!data) return data
    const conversation = data.pages.flatMap((p) => p.items).find((c) => c.id === id)
    if (!conversation) return data
    const pages = data.pages.map((p) => ({ ...p, items: p.items.filter((c) => c.id !== id) }))
    const [first, ...rest] = pages
    return first ? { ...data, pages: [{ ...first, items: [conversation, ...first.items] }, ...rest] } : data
  })
}

export function allConversations(data: InfiniteData<ConversationPage, unknown> | undefined): Conversation[] {
  return data?.pages.flatMap((p) => p.items) ?? []
}
