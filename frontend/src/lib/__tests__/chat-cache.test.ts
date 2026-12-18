import { describe, expect, it } from 'vitest'
import {
  applyMessageToConversation,
  applyReceipt,
  contiguousSeq,
  deliveryState,
  markFailedIn,
  markVerified,
  mergeMessage,
  newestSeq,
  removeMessageFrom,
  resetSyncState,
  type MessagePages,
} from '../chat-cache'
import type { ChatMessage, Conversation } from '../types'

const ME = 'me'
const OTHER = 'other'

const msg = (seq: number | undefined, over: Partial<ChatMessage> = {}): ChatMessage => ({
  id: seq === undefined ? `pending-${over.clientMessageId}` : `m${seq}`,
  conversationId: 'c1',
  seq,
  senderId: OTHER,
  senderUsername: 'other',
  content: `mesaj ${seq}`,
  sentAt: new Date(2026, 0, 1, 0, 0, seq ?? 59).toISOString(),
  clientMessageId: null,
  ...over,
})

const pages = (...ps: ChatMessage[][]): MessagePages => ({ pages: ps, pageParams: ps.map(() => null) })
const seqs = (d: MessagePages | undefined) => d?.pages.map((p) => p.map((m) => m.seq ?? 'p'))

const conversation = (over: Partial<Conversation> = {}): Conversation => ({
  id: 'c1',
  type: 'DIRECT',
  groupName: null,
  participantIds: [ME, OTHER],
  createdAt: '2026-01-01T00:00:00Z',
  lastMessageAt: '2026-01-01T00:00:00Z',
  lastMessagePreview: null,
  lastSenderId: null,
  lastMessageSeq: 0,
  unreadCount: 0,
  readSeq: {},
  deliveredSeq: {},
  ...over,
})

describe('mergeMessage', () => {
  it('sırasız gelen mesajı sıraya göre yerleştirir', () => {
    const result = mergeMessage(pages([msg(5), msg(3)], [msg(2), msg(1)]), msg(4))
    expect(seqs(result)).toEqual([[5, 4, 3], [2, 1]])
  })

  it('aynı mesaj tekrar gelirse (yeniden bağlanma, çoklu instance) çoğaltmaz', () => {
    const once = mergeMessage(pages([msg(2), msg(1)]), msg(2))
    expect(seqs(once)).toEqual([[2, 1]])
  })

  it('iyimser kopyayı clientMessageId ile sunucu kopyasıyla değiştirir', () => {
    const optimistic = msg(undefined, { senderId: ME, clientMessageId: 'c-1', pending: true })
    const confirmed = msg(3, { senderId: ME, clientMessageId: 'c-1' })
    const result = mergeMessage(mergeMessage(pages([msg(2)]), optimistic), confirmed)
    expect(result?.pages[0]).toEqual([confirmed, msg(2)])
  })

  it('onaylanmış mesaj geç gelen başarısızlık/iyimser kopyayla geri alınmaz', () => {
    const confirmed = msg(3, { senderId: ME, clientMessageId: 'c-1' })
    const late = msg(undefined, { senderId: ME, clientMessageId: 'c-1', pending: true })
    expect(mergeMessage(pages([confirmed]), late)?.pages[0]).toEqual([confirmed])
    expect(markFailedIn(pages([confirmed]), 'c-1', 'hata')?.pages[0]).toEqual([confirmed])
    expect(removeMessageFrom(pages([confirmed]), 'c-1')?.pages[0]).toEqual([confirmed])
  })

  it('başkasının aynı clientMessageId değeri benim mesajımı ezmez', () => {
    const mine = msg(undefined, { senderId: ME, clientMessageId: 'x', pending: true })
    const theirs = msg(7, { senderId: OTHER, clientMessageId: 'x' })
    expect(mergeMessage(pages([mine]), theirs)?.pages[0]).toHaveLength(2)
  })

  it('newestSeq yalnızca onaylanmış mesajlara bakar', () => {
    expect(newestSeq(pages([msg(undefined, { clientMessageId: 'a' }), msg(9)], [msg(4)]))).toBe(9)
    expect(newestSeq(undefined)).toBe(0)
  })
})

describe('applyMessageToConversation', () => {
  it('başkasından gelen yeni mesaj okunmamış sayısını bir artırır', () => {
    const c = applyMessageToConversation(conversation({ lastMessageSeq: 4, unreadCount: 1 }), msg(5), ME, false)
    expect(c).toMatchObject({ lastMessageSeq: 5, unreadCount: 2, lastMessagePreview: 'mesaj 5', lastSenderId: OTHER })
  })

  it('aynı veya eski olay tekrar gelirse sayaç artmaz', () => {
    const c = conversation({ lastMessageSeq: 5, unreadCount: 2 })
    expect(applyMessageToConversation(c, msg(5), ME, false)).toBe(c)
    expect(applyMessageToConversation(c, msg(3), ME, false)).toBe(c)
  })

  it('kendi mesajım okunmamış saymaz ve okuma sıramı ilerletir', () => {
    const c = applyMessageToConversation(conversation({ lastMessageSeq: 4, unreadCount: 1 }), msg(5, { senderId: ME }), ME, false)
    expect(c.unreadCount).toBe(1)
    expect(c.readSeq[ME]).toBe(5)
  })

  it('sohbet ekrandaysa okunmamış sıfırlanır', () => {
    expect(applyMessageToConversation(conversation({ lastMessageSeq: 4, unreadCount: 3 }), msg(5), ME, true).unreadCount).toBe(0)
  })
})

describe('applyReceipt', () => {
  it('değerler yalnızca ileri gider (sırasız eski receipt geri almaz)', () => {
    const c = conversation({ readSeq: { [OTHER]: 7 }, deliveredSeq: { [OTHER]: 9 } })
    const after = applyReceipt(c, { userId: OTHER, readSeq: 3, deliveredSeq: 4 }, ME)
    expect(after.readSeq[OTHER]).toBe(7)
    expect(after.deliveredSeq[OTHER]).toBe(9)
  })

  it('diğer cihazımda okuduğumda okunmamış sayısı düşer', () => {
    const c = conversation({ lastMessageSeq: 10, unreadCount: 4, readSeq: { [ME]: 6 } })
    expect(applyReceipt(c, { userId: ME, readSeq: 9, deliveredSeq: 9 }, ME).unreadCount).toBe(1)
  })
})

describe('deliveryState', () => {
  const mine = msg(5, { senderId: ME })
  it('gönderildi → iletildi → okundu', () => {
    expect(deliveryState(mine, conversation(), ME)).toBe('sent')
    expect(deliveryState(mine, conversation({ deliveredSeq: { [OTHER]: 5 } }), ME)).toBe('delivered')
    expect(deliveryState(mine, conversation({ deliveredSeq: { [OTHER]: 6 }, readSeq: { [OTHER]: 5 } }), ME)).toBe('read')
  })

  it('grupta okundu ancak tüm diğer üyeler okuyunca gösterilir', () => {
    const group = conversation({ type: 'GROUP', participantIds: [ME, 'a', 'b'], readSeq: { a: 5 }, deliveredSeq: { a: 5, b: 5 } })
    expect(deliveryState(mine, group, ME)).toBe('delivered')
    expect(deliveryState(mine, { ...group, readSeq: { a: 5, b: 8 } }, ME)).toBe('read')
  })

  it('bekleyen ve başarısız mesajlar', () => {
    expect(deliveryState(msg(undefined, { senderId: ME, pending: true }), conversation(), ME)).toBe('pending')
    expect(deliveryState(msg(undefined, { senderId: ME, failed: 'x' }), conversation(), ME)).toBe('failed')
  })
})

describe('contiguousSeq (boşluk tespiti)', () => {
  it('REST ile hiç yüklenmemiş sohbet için senkron yapılmaz', () => {
    expect(contiguousSeq('never', pages([msg(3)]))).toBeUndefined()
  })

  it('doğrulanmış sıradan ardışık canlı mesajlar boyunca ilerler, ilk boşlukta durur', () => {
    markVerified('g1', 10)
    expect(contiguousSeq('g1', pages([msg(10), msg(9)]))).toBe(10)
    // 11 ve 12 geldi, 13 kayıp/gecikmiş, 14 geldi
    expect(contiguousSeq('g1', pages([msg(14), msg(12), msg(11), msg(10)]))).toBe(12)
  })

  it('sunucunun doğruladığı aralıktaki kalıcı boşluklar senkronu tıkamaz', () => {
    // 5 hiç yazılmamış (tahsis edilip kullanılmayan seq): REST 6'ya kadar döndü → doğrulandı
    markVerified('g2', 6)
    expect(contiguousSeq('g2', pages([msg(7), msg(6), msg(4)]))).toBe(7)
  })

  it('doğrulanmış sıra yalnızca ileri gider', () => {
    markVerified('g3', 8)
    markVerified('g3', 3)
    expect(contiguousSeq('g3', pages([]))).toBe(8)
    resetSyncState()
    expect(contiguousSeq('g3', pages([]))).toBeUndefined()
  })
})
