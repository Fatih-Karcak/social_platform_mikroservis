import { useDeferredValue, useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { useQueryClient } from '@tanstack/react-query'
import { Avatar } from '../components/Avatar'
import { BackIcon, SendIcon } from '../components/icons'
import { Button, CenteredSpinner, EmptyState, ErrorState, PageHeader, inputClass } from '../components/ui'
import { useCurrentUser } from '../lib/auth-context'
import { clockTime, newClientId, relativeTime } from '../lib/format'
import { allConversations, deliveryState, upsertMessage, type DeliveryState } from '../lib/chat-cache'
import {
  useConversation,
  useConversations,
  useMarkConversationRead,
  useMessages,
  useOpenDirect,
  useUserSearch,
  useUsersByIds,
} from '../lib/queries'
import { useRealtime } from '../lib/realtime-context'
import { useToast } from '../lib/toast-context'
import type { ChatMessage, Conversation, UserSummary } from '../lib/types'
import { MESSAGE_MAX } from '../lib/validation'

function conversationTitle(c: Conversation, meId: string, users: Map<string, UserSummary> | undefined): string {
  if (c.type === 'GROUP') return c.groupName ?? 'Grup'
  const otherId = c.participantIds.find((id) => id !== meId)
  const other = otherId ? users?.get(otherId) : undefined
  return other ? (other.displayName ?? other.username) : 'Sohbet'
}

function NewConversation() {
  const [q, setQ] = useState('')
  const deferred = useDeferredValue(q)
  const results = useUserSearch(deferred)
  const open = useOpenDirect()
  const navigate = useNavigate()
  const me = useCurrentUser()
  const toast = useToast()

  return (
    <div className="border-b border-zinc-200 p-3 dark:border-zinc-800">
      <label htmlFor="new-chat" className="sr-only">Yeni sohbet için kullanıcı ara</label>
      <input id="new-chat" className={inputClass} placeholder="Yeni sohbet: kullanıcı ara" value={q} onChange={(e) => setQ(e.target.value)} maxLength={50} />
      {deferred.trim() && (
        <ul className="mt-2 max-h-60 overflow-auto">
          {results.data?.filter((u) => u.id !== me.id).map((u) => (
            <li key={u.id}>
              <button
                type="button"
                className="flex w-full items-center gap-3 rounded-lg px-2 py-2 text-left hover:bg-zinc-100 dark:hover:bg-zinc-900"
                onClick={() =>
                  open.mutate(u.id, {
                    onSuccess: (c) => {
                      setQ('')
                      navigate(`/messages/${c.id}`)
                    },
                    onError: (e) => toast.show(e.message, 'error'),
                  })
                }
              >
                <Avatar name={u.username} size={32} />
                <span className="text-sm"><strong>{u.displayName ?? u.username}</strong> <span className="text-zinc-500">@{u.username}</span></span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

function ConversationList({ activeId }: { activeId: string | undefined }) {
  const me = useCurrentUser()
  const conversations = useConversations()
  const list = allConversations(conversations.data)
  const users = useUsersByIds(list.flatMap((c) => c.participantIds))

  if (conversations.isPending) return <CenteredSpinner />
  if (conversations.isError) return <ErrorState error={conversations.error} onRetry={() => void conversations.refetch()} />
  if (list.length === 0) return <EmptyState title="Henüz sohbet yok" description="Yukarıdan birini arayarak sohbet başlat." />

  return (
    <>
      <ul>
        {list.map((c) => {
          const title = conversationTitle(c, me.id, users.data)
          return (
            <li key={c.id}>
              <Link
                to={`/messages/${c.id}`}
                aria-current={c.id === activeId ? 'page' : undefined}
                className={`flex items-center gap-3 px-4 py-3 hover:bg-zinc-50 dark:hover:bg-zinc-900 ${c.id === activeId ? 'bg-zinc-100 dark:bg-zinc-900' : ''}`}
              >
                <Avatar name={title} />
                <div className="min-w-0 flex-1">
                  <div className="flex items-baseline justify-between gap-2">
                    <p className={`truncate ${c.unreadCount ? 'font-bold' : 'font-semibold'}`}>{title}</p>
                    {c.lastMessageSeq > 0 && <time className="shrink-0 text-xs text-zinc-600 dark:text-zinc-400">{relativeTime(c.lastMessageAt)}</time>}
                  </div>
                  <p className={`truncate text-sm ${c.unreadCount ? 'text-zinc-900 dark:text-zinc-100' : 'text-zinc-600 dark:text-zinc-400'}`}>
                    {c.lastMessagePreview ? `${c.lastSenderId === me.id ? 'Sen: ' : ''}${c.lastMessagePreview}` : 'Sohbeti başlat'}
                  </p>
                </div>
                {c.unreadCount > 0 && (
                  <span className="rounded-full bg-indigo-600 px-2 text-xs font-bold leading-5 text-white" aria-label={`${c.unreadCount} okunmamış`}>
                    {c.unreadCount}
                  </span>
                )}
              </Link>
            </li>
          )
        })}
      </ul>
      {conversations.hasNextPage && (
        <div className="flex justify-center p-3">
          <Button variant="ghost" loading={conversations.isFetchingNextPage} onClick={() => void conversations.fetchNextPage()}>
            Daha fazla sohbet
          </Button>
        </div>
      )}
    </>
  )
}

const subscribeVisibility = (cb: () => void) => {
  document.addEventListener('visibilitychange', cb)
  return () => document.removeEventListener('visibilitychange', cb)
}
const pageVisible = () => document.visibilityState === 'visible'

const STATE_LABEL: Record<DeliveryState, string> = {
  pending: 'gönderiliyor…',
  failed: 'gönderilemedi',
  sent: 'gönderildi',
  delivered: 'iletildi',
  read: 'okundu',
}

/** WhatsApp benzeri tik: ✓ gönderildi, ✓✓ iletildi, mavi ✓✓ okundu. Ekran okuyucu için metin etiketi vardır. */
function DeliveryTicks({ state }: { state: DeliveryState }) {
  if (state === 'pending' || state === 'failed') return null
  const double = state !== 'sent'
  return (
    <span aria-hidden="true" className={`ml-1 tracking-[-0.25em] ${state === 'read' ? 'text-sky-300' : ''}`}>
      {double ? '✓✓' : '✓'}
    </span>
  )
}

function ChatView({ conversationId }: { conversationId: string }) {
  const me = useCurrentUser()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const toast = useToast()
  const { sendChatMessage, chatConnected } = useRealtime()
  const conversation = useConversation(conversationId)
  const users = useUsersByIds(conversation.data?.participantIds ?? [])
  const messages = useMessages(conversationId)
  const { mutate: markRead } = useMarkConversationRead(conversationId, me.id)
  const visible = useSyncExternalStore(subscribeVisibility, pageVisible, () => true)
  const [text, setText] = useState('')
  const scroller = useRef<HTMLDivElement>(null)

  // Sunucudan yeniden eskiye gelir; ekranda eskiden yeniye gösterilir
  const ordered = [...(messages.data?.pages.flat() ?? [])].reverse()
  const newest = ordered[ordered.length - 1]
  const newestKey = newest?.clientMessageId ?? newest?.id

  useLayoutEffect(() => {
    const el = scroller.current
    if (el) el.scrollTop = el.scrollHeight
  }, [newestKey])

  // Görünen en yeni (başkasından gelen) mesaja kadar okundu işaretle; yalnızca ileri gider, sekme gizliyken yapılmaz
  const newestIncomingSeq = ordered.reduce((max, m) => (m.senderId !== me.id && m.seq && m.seq > max ? m.seq : max), 0)
  const myReadSeq = conversation.data?.readSeq[me.id] ?? 0
  useEffect(() => {
    if (visible && newestIncomingSeq > myReadSeq) markRead(newestIncomingSeq)
  }, [visible, newestIncomingSeq, myReadSeq, markRead])

  const deliver = async (content: string, clientMessageId: string) => {
    try {
      await sendChatMessage(conversationId, content, clientMessageId)
    } catch (e) {
      toast.show(e instanceof Error ? e.message : 'Mesaj gönderilemedi', 'error')
    }
  }

  const send = () => {
    const content = text.trim()
    if (!content || content.length > MESSAGE_MAX) return
    const clientMessageId = newClientId()
    setText('')
    // İyimser: mesaj hemen görünür, sunucu yankısı aynı clientMessageId ile onu değiştirir
    upsertMessage(qc, {
      id: `pending-${clientMessageId}`,
      conversationId,
      senderId: me.id,
      senderUsername: me.username,
      content,
      sentAt: new Date().toISOString(),
      clientMessageId,
      pending: true,
    })
    void deliver(content, clientMessageId)
  }

  /** Aynı clientMessageId ile tekrar: sunucu zaten kaydettiyse aynı mesajı döner, çift oluşmaz. */
  const retry = (m: ChatMessage) => {
    if (!m.clientMessageId) return
    upsertMessage(qc, { ...m, pending: true, failed: undefined })
    void deliver(m.content, m.clientMessageId)
  }

  if (messages.isError) return <ErrorState error={messages.error} onRetry={() => void messages.refetch()} />
  if (conversation.isError) return <ErrorState error={conversation.error} />
  const title = conversation.data ? conversationTitle(conversation.data, me.id, users.data) : 'Sohbet'

  return (
    <div className="flex h-dvh flex-col pb-16 md:pb-0">
      <PageHeader title={title}>
        <div className="flex items-center gap-2">
          {!chatConnected && <span className="text-xs text-amber-600" role="status">Bağlantı yeniden kuruluyor…</span>}
          <button type="button" onClick={() => navigate('/messages')} className="rounded-full p-2 hover:bg-zinc-100 md:hidden dark:hover:bg-zinc-900" aria-label="Sohbetlere dön">
            <BackIcon />
          </button>
        </div>
      </PageHeader>
      <div ref={scroller} className="flex-1 overflow-y-auto px-4 py-3" aria-live="polite" aria-relevant="additions">
        {messages.hasNextPage && (
          <div className="mb-3 flex justify-center">
            <Button variant="ghost" loading={messages.isFetchingNextPage} onClick={() => void messages.fetchNextPage()}>
              Önceki mesajlar
            </Button>
          </div>
        )}
        {messages.isPending && <CenteredSpinner />}
        <ol className="flex flex-col gap-1.5">
          {ordered.map((m) => {
            const mine = m.senderId === me.id
            const state = mine ? deliveryState(m, conversation.data, me.id) : undefined
            return (
              <li key={m.clientMessageId ?? m.id} className={`flex ${mine ? 'justify-end' : 'justify-start'}`} data-testid="chat-message">
                <div className={`max-w-[75%] rounded-2xl px-3.5 py-2 text-[15px] ${mine ? 'rounded-br-md bg-indigo-600 text-white' : 'rounded-bl-md bg-zinc-100 dark:bg-zinc-800'} ${m.pending ? 'opacity-60' : ''} ${m.failed ? 'ring-2 ring-red-500' : ''}`}>
                  {!mine && conversation.data?.type === 'GROUP' && <p className="text-xs font-semibold opacity-70">@{m.senderUsername}</p>}
                  <p className="whitespace-pre-wrap break-words">{m.content}</p>
                  <p className={`mt-0.5 text-right text-[10px] ${mine ? 'text-indigo-100' : 'text-zinc-500'}`}>
                    {state === 'pending' ? STATE_LABEL.pending : clockTime(m.sentAt)}
                    {state && state !== 'pending' && state !== 'failed' && (
                      <>
                        <DeliveryTicks state={state} />
                        <span className="sr-only">, {STATE_LABEL[state]}</span>
                      </>
                    )}
                  </p>
                  {state === 'failed' && (
                    <p className="mt-1 text-right text-xs">
                      <span role="alert">{m.failed}</span>{' '}
                      <button type="button" className="font-semibold underline" onClick={() => retry(m)}>Tekrar dene</button>
                    </p>
                  )}
                </div>
              </li>
            )
          })}
        </ol>
      </div>
      <form
        className="flex items-end gap-2 border-t border-zinc-200 p-3 dark:border-zinc-800"
        onSubmit={(e) => {
          e.preventDefault()
          send()
        }}
      >
        <label htmlFor="message" className="sr-only">Mesaj yaz</label>
        <textarea
          id="message"
          rows={1}
          value={text}
          maxLength={MESSAGE_MAX}
          onChange={(e) => setText(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
              e.preventDefault()
              send()
            }
          }}
          placeholder="Mesaj yaz"
          className={`${inputClass} max-h-32 resize-none rounded-2xl`}
        />
        <Button type="submit" disabled={!text.trim()} aria-label="Gönder" className="h-10 w-10 !px-0">
          <SendIcon />
        </Button>
      </form>
    </div>
  )
}

export function MessagesPage() {
  const { conversationId } = useParams()
  return (
    <div className="flex">
      <section className={`w-full shrink-0 md:w-80 md:border-r md:border-zinc-200 md:dark:border-zinc-800 ${conversationId ? 'hidden md:block' : ''}`}>
        <PageHeader title="Mesajlar" />
        <NewConversation />
        <ConversationList activeId={conversationId} />
      </section>
      <section className={`min-w-0 flex-1 ${conversationId ? '' : 'hidden md:block'}`}>
        {conversationId ? (
          <ChatView key={conversationId} conversationId={conversationId} />
        ) : (
          <EmptyState title="Bir sohbet seç" description="Mesajlar gerçek zamanlı iletilir." />
        )}
      </section>
    </div>
  )
}

