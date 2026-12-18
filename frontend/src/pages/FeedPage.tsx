import { useState } from 'react'
import { Link } from 'react-router'
import { Composer } from '../components/Composer'
import { InfiniteScrollTrigger } from '../components/InfiniteScrollTrigger'
import { PostCard } from '../components/PostCard'
import { CenteredSpinner, EmptyState, ErrorState, PageHeader } from '../components/ui'
import { useTimeline } from '../lib/queries'

type Tab = 'ALL' | 'FOLLOWING'

export function FeedPage() {
  const [tab, setTab] = useState<Tab>('ALL')
  const query = useTimeline(tab)
  const posts = query.data?.pages.flatMap((p) => p.items) ?? []

  return (
    <>
      <PageHeader title="Ana sayfa" />
      <div role="tablist" aria-label="Akış" className="flex border-b border-zinc-200 dark:border-zinc-800">
        {(
          [
            ['ALL', 'Keşfet'],
            ['FOLLOWING', 'Takip edilenler'],
          ] as const
        ).map(([value, label]) => (
          <button
            key={value}
            role="tab"
            aria-selected={tab === value}
            onClick={() => setTab(value)}
            className={`flex-1 py-3 text-sm font-semibold transition hover:bg-zinc-50 dark:hover:bg-zinc-900 ${tab === value ? 'border-b-2 border-indigo-600' : 'text-zinc-500'}`}
          >
            {label}
          </button>
        ))}
      </div>
      <Composer />
      {query.isPending ? (
        <CenteredSpinner />
      ) : query.isError ? (
        <ErrorState error={query.error} onRetry={() => void query.refetch()} />
      ) : posts.length === 0 ? (
        tab === 'FOLLOWING' ? (
          <EmptyState
            title="Akışın henüz boş"
            description="İlgini çeken kişileri takip et, gönderileri burada görünsün."
            action={<Link to="/search" className="font-semibold text-indigo-600 hover:underline">Kişileri keşfet</Link>}
          />
        ) : (
          <EmptyState title="Henüz gönderi yok" description="İlk gönderiyi sen paylaş!" />
        )
      ) : (
        <>
          {posts.map((p) => (
            <PostCard key={p.id} post={p} />
          ))}
          <InfiniteScrollTrigger
            hasNextPage={query.hasNextPage}
            isFetchingNextPage={query.isFetchingNextPage}
            fetchNextPage={() => void query.fetchNextPage()}
          />
        </>
      )}
    </>
  )
}
