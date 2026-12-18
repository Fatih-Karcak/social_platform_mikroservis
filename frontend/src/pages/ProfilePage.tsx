import { useNavigate, useParams } from 'react-router'
import { Avatar } from '../components/Avatar'
import { InfiniteScrollTrigger } from '../components/InfiniteScrollTrigger'
import { PostCard } from '../components/PostCard'
import { Button, CenteredSpinner, EmptyState, ErrorState, PageHeader } from '../components/ui'
import { useCurrentUser } from '../lib/auth-context'
import { compactNumber, fullDate } from '../lib/format'
import { useFollow, useOpenDirect, useProfile, useUserPosts } from '../lib/queries'
import { useToast } from '../lib/toast-context'

export function ProfilePage() {
  const { username = '' } = useParams()
  const me = useCurrentUser()
  const navigate = useNavigate()
  const toast = useToast()
  const profile = useProfile(username)
  const posts = useUserPosts(profile.data?.id)
  const follow = useFollow(username)
  const openDirect = useOpenDirect()

  if (profile.isPending) return <CenteredSpinner />
  if (profile.isError) {
    return (
      <>
        <PageHeader title="Profil" />
        <ErrorState error={profile.error} />
      </>
    )
  }
  const p = profile.data
  const isMe = p.id === me.id
  const items = posts.data?.pages.flatMap((pg) => pg.items) ?? []

  return (
    <>
      <PageHeader title={p.displayName ?? p.username} />
      <section className="border-b border-zinc-200 px-4 py-6 dark:border-zinc-800">
        <div className="flex items-start justify-between gap-4">
          <Avatar name={p.username} size={80} />
          <div className="flex gap-2">
            {isMe ? (
              <Button variant="secondary" onClick={() => navigate('/settings')}>Profili düzenle</Button>
            ) : (
              <>
                <Button
                  variant="secondary"
                  loading={openDirect.isPending}
                  onClick={() =>
                    openDirect.mutate(p.id, {
                      onSuccess: (c) => navigate(`/messages/${c.id}`),
                      onError: (e) => toast.show(e.message, 'error'),
                    })
                  }
                >
                  Mesaj
                </Button>
                <Button
                  variant={p.followedByMe ? 'secondary' : 'primary'}
                  onClick={() => follow.mutate(!p.followedByMe, { onError: (e) => toast.show(e.message, 'error') })}
                  aria-pressed={p.followedByMe}
                >
                  {p.followedByMe ? 'Takiptesin' : 'Takip et'}
                </Button>
              </>
            )}
          </div>
        </div>
        <h2 className="mt-3 text-xl font-bold">{p.displayName ?? p.username}</h2>
        <p className="text-zinc-500">@{p.username}</p>
        {p.bio && <p className="mt-3 whitespace-pre-wrap">{p.bio}</p>}
        <p className="mt-3 text-sm text-zinc-500">{fullDate(p.createdAt)} tarihinde katıldı</p>
        <div className="mt-3 flex gap-5 text-sm">
          <span><strong>{compactNumber(p.followingCount)}</strong> <span className="text-zinc-500">Takip edilen</span></span>
          <span><strong>{compactNumber(p.followerCount)}</strong> <span className="text-zinc-500">Takipçi</span></span>
        </div>
      </section>
      {posts.isPending ? (
        <CenteredSpinner />
      ) : items.length === 0 ? (
        <EmptyState title="Henüz gönderi yok" />
      ) : (
        <>
          {items.map((post) => <PostCard key={post.id} post={post} />)}
          <InfiniteScrollTrigger hasNextPage={posts.hasNextPage} isFetchingNextPage={posts.isFetchingNextPage} fetchNextPage={() => void posts.fetchNextPage()} />
        </>
      )}
    </>
  )
}
