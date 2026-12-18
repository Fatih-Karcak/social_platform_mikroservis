import { useEffect } from 'react'
import { Link } from 'react-router'
import { InfiniteScrollTrigger } from '../components/InfiniteScrollTrigger'
import { BellIcon, CommentIcon, HeartIcon, MailIcon, UserIcon } from '../components/icons'
import { Button, CenteredSpinner, EmptyState, ErrorState, PageHeader } from '../components/ui'
import { relativeTime } from '../lib/format'
import { useMarkAllNotificationsRead, useNotifications, useUnreadNotificationCount } from '../lib/queries'
import type { AppNotification } from '../lib/types'

function target(n: AppNotification): string | null {
  switch (n.type) {
    case 'POST_LIKED':
    case 'POST_COMMENTED':
      return n.referenceId ? `/p/${n.referenceId}` : null
    case 'NEW_MESSAGE':
      return n.referenceId ? `/messages/${n.referenceId}` : '/messages'
    case 'NEW_FOLLOWER':
      return n.actorUsername ? `/u/${n.actorUsername}` : null
    default:
      return null
  }
}

function icon(n: AppNotification) {
  switch (n.type) {
    case 'POST_LIKED': return <HeartIcon filled className="text-rose-500" />
    case 'POST_COMMENTED': return <CommentIcon className="text-indigo-500" />
    case 'NEW_MESSAGE': return <MailIcon className="text-sky-500" />
    case 'NEW_FOLLOWER': return <UserIcon className="text-emerald-500" />
    default: return <BellIcon className="text-amber-500" />
  }
}

export function NotificationsPage() {
  const query = useNotifications()
  const { data: unread = 0 } = useUnreadNotificationCount()
  const markAll = useMarkAllNotificationsRead()
  const items = query.data?.pages.flatMap((p) => p.content) ?? []

  // Sayfa açıldığında bildirimler görülmüş sayılır
  const { mutate } = markAll
  useEffect(() => {
    if (unread > 0) mutate()
  }, [unread, mutate])

  return (
    <>
      <PageHeader title="Bildirimler">
        {unread > 0 && <Button variant="ghost" onClick={() => markAll.mutate()}>Tümünü okundu yap</Button>}
      </PageHeader>
      {query.isPending ? (
        <CenteredSpinner />
      ) : query.isError ? (
        <ErrorState error={query.error} onRetry={() => void query.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState title="Henüz bildirim yok" description="Beğeniler, yorumlar ve yeni takipçiler burada görünür." />
      ) : (
        <ul>
          {items.map((n) => {
            const to = target(n)
            const body = (
              <div className={`flex gap-3 border-b border-zinc-200 px-4 py-4 dark:border-zinc-800 ${n.read ? '' : 'bg-indigo-50/60 dark:bg-indigo-950/30'}`}>
                <span className="mt-0.5">{icon(n)}</span>
                <div className="min-w-0 flex-1">
                  <p className="break-words text-sm">{n.message}</p>
                  <time dateTime={n.createdAt} className="text-xs text-zinc-500">{relativeTime(n.createdAt)}</time>
                </div>
              </div>
            )
            return <li key={n.id}>{to ? <Link to={to} className="block hover:bg-zinc-50 dark:hover:bg-zinc-900">{body}</Link> : body}</li>
          })}
        </ul>
      )}
      <InfiniteScrollTrigger hasNextPage={query.hasNextPage} isFetchingNextPage={query.isFetchingNextPage} fetchNextPage={() => void query.fetchNextPage()} />
    </>
  )
}
