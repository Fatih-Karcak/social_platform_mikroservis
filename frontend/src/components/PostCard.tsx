import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { mediaUrl } from '../lib/api'
import { useCurrentUser } from '../lib/auth-context'
import { compactNumber, fullDate, relativeTime } from '../lib/format'
import { useDeletePost, useToggleLike } from '../lib/queries'
import { useToast } from '../lib/toast-context'
import type { Post } from '../lib/types'
import { Avatar } from './Avatar'
import { RichText } from './RichText'
import { HeartIcon, CommentIcon, TrashIcon } from './icons'

export function PostImage({ mediaId, alt }: { mediaId: string; alt: string }) {
  // Thumbnail arka planda üretilir; hazır değilse orijinale düş
  const [src, setSrc] = useState(mediaUrl(mediaId, 'thumbnail'))
  const [fullSize, setFullSize] = useState(false)
  return (
    <button
      type="button"
      onClick={(e) => {
        e.stopPropagation()
        setFullSize((v) => !v)
        setSrc(mediaUrl(mediaId, 'file'))
      }}
      className="mt-3 block w-full overflow-hidden rounded-2xl border border-zinc-200 dark:border-zinc-800"
      aria-label={fullSize ? 'Görseli küçült' : 'Görseli büyüt'}
    >
      <img
        src={src}
        alt={alt}
        loading="lazy"
        decoding="async"
        onError={() => setSrc(mediaUrl(mediaId, 'file'))}
        className={`w-full bg-zinc-100 object-cover dark:bg-zinc-900 ${fullSize ? 'max-h-[80vh] object-contain' : 'max-h-96'}`}
      />
    </button>
  )
}

export function PostCard({ post, linkToDetail = true }: { post: Post; linkToDetail?: boolean }) {
  const me = useCurrentUser()
  const navigate = useNavigate()
  const toast = useToast()
  const like = useToggleLike()
  const del = useDeletePost()
  const isMine = post.authorId === me.id

  const open = () => linkToDetail && navigate(`/p/${post.id}`)

  return (
    <article
      onClick={open}
      className={`flex gap-3 border-b border-zinc-200 px-4 py-4 dark:border-zinc-800 ${linkToDetail ? 'cursor-pointer hover:bg-zinc-50 dark:hover:bg-zinc-900/50' : ''}`}
    >
      <Link to={`/u/${post.authorUsername}`} onClick={(e) => e.stopPropagation()} aria-label={`${post.authorUsername} profili`}>
        <Avatar name={post.authorUsername} />
      </Link>
      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-2 text-sm">
          <Link to={`/u/${post.authorUsername}`} onClick={(e) => e.stopPropagation()} className="font-semibold hover:underline">
            @{post.authorUsername}
          </Link>
          <span className="text-zinc-400">·</span>
          <time dateTime={post.createdAt} title={fullDate(post.createdAt)} className="text-zinc-500">
            {relativeTime(post.createdAt)}
          </time>
          {isMine && (
            <button
              type="button"
              className="ml-auto rounded-full p-1.5 text-zinc-400 hover:bg-red-50 hover:text-red-600 dark:hover:bg-red-950"
              aria-label="Gönderiyi sil"
              disabled={del.isPending}
              onClick={(e) => {
                e.stopPropagation()
                if (!window.confirm('Bu gönderi kalıcı olarak silinsin mi?')) return
                del.mutate(post.id, {
                  onSuccess: () => {
                    toast.show('Gönderi silindi', 'success')
                    if (!linkToDetail) navigate('/')
                  },
                  onError: (err) => toast.show(err.message, 'error'),
                })
              }}
            >
              <TrashIcon />
            </button>
          )}
        </div>
        <div className="mt-1 text-[15px] leading-relaxed">
          <RichText text={post.content} />
        </div>
        {post.mediaId && <PostImage mediaId={post.mediaId} alt={`@${post.authorUsername} tarafından paylaşılan görsel`} />}
        <div className="mt-3 flex items-center gap-6 text-sm text-zinc-500">
          <button
            type="button"
            aria-pressed={post.likedByCurrentUser}
            onClick={(e) => {
              e.stopPropagation()
              like.mutate({ post }, { onError: (err) => toast.show(err.message, 'error') })
            }}
            className={`group flex items-center gap-1.5 rounded-full transition ${post.likedByCurrentUser ? 'text-rose-600' : 'hover:text-rose-600'}`}
          >
            <span className="rounded-full p-1.5 group-hover:bg-rose-50 dark:group-hover:bg-rose-950">
              <HeartIcon filled={post.likedByCurrentUser} />
            </span>
            {/* Erişilebilir ad görünen içerikten oluşur (WCAG 2.5.3 "Label in Name"): "Beğen 12" */}
            <span className="sr-only">{post.likedByCurrentUser ? 'Beğeniyi geri al' : 'Beğen'} </span>
            {compactNumber(post.likeCount)}
          </button>
          <Link
            to={`/p/${post.id}`}
            onClick={(e) => e.stopPropagation()}
            className="group flex items-center gap-1.5 hover:text-indigo-600"
          >
            <span className="rounded-full p-1.5 group-hover:bg-indigo-50 dark:group-hover:bg-indigo-950">
              <CommentIcon />
            </span>
            <span className="sr-only">Yorumlar </span>
            {compactNumber(post.commentCount)}
          </Link>
        </div>
      </div>
    </article>
  )
}
