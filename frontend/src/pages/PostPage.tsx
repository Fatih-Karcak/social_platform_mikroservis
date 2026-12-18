import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { Avatar } from '../components/Avatar'
import { BackIcon, TrashIcon } from '../components/icons'
import { InfiniteScrollTrigger } from '../components/InfiniteScrollTrigger'
import { PostCard } from '../components/PostCard'
import { RichText } from '../components/RichText'
import { Button, CenteredSpinner, ErrorState, PageHeader } from '../components/ui'
import { useCurrentUser } from '../lib/auth-context'
import { relativeTime } from '../lib/format'
import { useAddComment, useComments, useDeleteComment, usePost } from '../lib/queries'
import { useToast } from '../lib/toast-context'
import { COMMENT_MAX } from '../lib/validation'

export function PostPage() {
  const { postId = '' } = useParams()
  const navigate = useNavigate()
  const me = useCurrentUser()
  const toast = useToast()
  const post = usePost(postId)
  const comments = useComments(postId)
  const addComment = useAddComment(postId)
  const deleteComment = useDeleteComment(postId)
  const [text, setText] = useState('')

  const submit = () => {
    const content = text.trim()
    if (!content || content.length > COMMENT_MAX) return
    addComment.mutate(content, {
      onSuccess: () => setText(''),
      onError: (e) => toast.show(e.message, 'error'),
    })
  }

  return (
    <>
      <PageHeader title="Gönderi">
        <button type="button" onClick={() => navigate(-1)} className="rounded-full p-2 hover:bg-zinc-100 dark:hover:bg-zinc-900" aria-label="Geri">
          <BackIcon />
        </button>
      </PageHeader>
      {post.isPending ? (
        <CenteredSpinner />
      ) : post.isError ? (
        <ErrorState error={post.error} onRetry={() => void post.refetch()} />
      ) : (
        <>
          <PostCard post={post.data} linkToDetail={false} />
          <form
            className="flex gap-3 border-b border-zinc-200 px-4 py-3 dark:border-zinc-800"
            onSubmit={(e) => {
              e.preventDefault()
              submit()
            }}
          >
            <Avatar name={me.username} size={36} />
            <label htmlFor="comment" className="sr-only">Yorum yaz</label>
            <input
              id="comment"
              value={text}
              onChange={(e) => setText(e.target.value)}
              maxLength={COMMENT_MAX}
              placeholder="Yanıtını yaz"
              className="min-w-0 flex-1 bg-transparent outline-none placeholder:text-zinc-400"
            />
            <Button type="submit" disabled={!text.trim()} loading={addComment.isPending}>
              Yanıtla
            </Button>
          </form>
          {comments.data?.pages.flatMap((p) => p.items).map((c) => {
            const canDelete = c.authorId === me.id || post.data.authorId === me.id
            return (
              <div key={c.id} className="flex gap-3 border-b border-zinc-200 px-4 py-3 dark:border-zinc-800">
                <Link to={`/u/${c.authorUsername}`}><Avatar name={c.authorUsername} size={36} /></Link>
                <div className="min-w-0 flex-1 text-sm">
                  <div className="flex items-center gap-2">
                    <Link to={`/u/${c.authorUsername}`} className="font-semibold hover:underline">@{c.authorUsername}</Link>
                    <time dateTime={c.createdAt} className="text-zinc-500">{relativeTime(c.createdAt)}</time>
                    {canDelete && (
                      <button
                        type="button"
                        aria-label="Yorumu sil"
                        className="ml-auto rounded-full p-1 text-zinc-400 hover:text-red-600"
                        onClick={() => {
                          if (window.confirm('Yorum silinsin mi?')) {
                            deleteComment.mutate(c.id, { onError: (e) => toast.show(e.message, 'error') })
                          }
                        }}
                      >
                        <TrashIcon />
                      </button>
                    )}
                  </div>
                  <div className="mt-0.5"><RichText text={c.content} /></div>
                </div>
              </div>
            )
          })}
          <InfiniteScrollTrigger
            hasNextPage={comments.hasNextPage}
            isFetchingNextPage={comments.isFetchingNextPage}
            fetchNextPage={() => void comments.fetchNextPage()}
          />
        </>
      )}
    </>
  )
}
