import {
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
  type InfiniteData,
  type QueryClient,
} from '@tanstack/react-query'
import { api } from './api'
import type {
  AppNotification,
  ChatMessage,
  Comment,
  Conversation,
  CursorPage,
  MediaAsset,
  PagedModel,
  Post,
  UserProfile,
  UserSummary,
} from './types'

export const keys = {
  posts: ['posts'] as const,
  timeline: (t: 'ALL' | 'FOLLOWING') => ['posts', 'timeline', t] as const,
  userPosts: (authorId: string) => ['posts', 'user', authorId] as const,
  post: (id: string) => ['posts', 'detail', id] as const,
  comments: (postId: string) => ['comments', postId] as const,
  profile: (username: string) => ['profile', username.toLowerCase()] as const,
  me: ['me'] as const,
  search: (q: string) => ['user-search', q] as const,
  usersByIds: (ids: string[]) => ['users', [...ids].sort().join(',')] as const,
  conversations: ['conversations'] as const,
  messages: (conversationId: string) => ['messages', conversationId] as const,
  notifications: ['notifications'] as const,
  unread: ['notifications', 'unread'] as const,
}

const qs = (params: Record<string, string | number | null | undefined>) => {
  const sp = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) if (v !== null && v !== undefined && v !== '') sp.set(k, String(v))
  const s = sp.toString()
  return s ? `?${s}` : ''
}

// ---------- Gönderiler ----------

export function useTimeline(timeline: 'ALL' | 'FOLLOWING') {
  return useInfiniteQuery({
    queryKey: keys.timeline(timeline),
    queryFn: ({ pageParam, signal }) =>
      api<CursorPage<Post>>(`/api/v1/posts${qs({ timeline, cursor: pageParam, limit: 20 })}`, { signal }),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
  })
}

export function useUserPosts(authorId: string | undefined) {
  return useInfiniteQuery({
    queryKey: keys.userPosts(authorId ?? ''),
    enabled: !!authorId,
    queryFn: ({ pageParam, signal }) =>
      api<CursorPage<Post>>(`/api/v1/posts/users/${authorId}${qs({ cursor: pageParam, limit: 20 })}`, { signal }),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
  })
}

export function usePost(id: string) {
  return useQuery({ queryKey: keys.post(id), queryFn: ({ signal }) => api<Post>(`/api/v1/posts/${id}`, { signal }) })
}

type PostCache = InfiniteData<CursorPage<Post>> | Post | undefined

/** Bir gönderiyi önbellekteki TÜM listelerde (akış, profil, detay) aynı anda günceller. */
function updatePostEverywhere(qc: QueryClient, postId: string, update: (p: Post) => Post | null) {
  qc.setQueriesData<PostCache>({ queryKey: keys.posts }, (data) => {
    if (!data) return data
    if ('pages' in data) {
      return {
        ...data,
        pages: data.pages.map((page) => ({
          ...page,
          items: page.items.flatMap((p) => (p.id === postId ? (update(p) ?? []) : [p])),
        })),
      }
    }
    return data.id === postId ? (update(data) ?? data) : data
  })
}

export function useCreatePost() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { content: string; mediaId?: string | null }) =>
      api<Post>('/api/v1/posts', { method: 'POST', body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.posts }),
  })
}

export function useToggleLike() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ post }: { post: Post }) =>
      api<void>(`/api/v1/posts/${post.id}/like`, { method: post.likedByCurrentUser ? 'DELETE' : 'PUT' }),
    // İyimser güncelleme: kullanıcı anında geri bildirim görür, hata olursa geri alınır
    onMutate: async ({ post }) => {
      await qc.cancelQueries({ queryKey: keys.posts })
      const liked = !post.likedByCurrentUser
      updatePostEverywhere(qc, post.id, (p) => ({
        ...p,
        likedByCurrentUser: liked,
        likeCount: Math.max(0, p.likeCount + (liked ? 1 : -1)),
      }))
      return { post }
    },
    onError: (_e, _v, ctx) => {
      if (ctx) updatePostEverywhere(qc, ctx.post.id, () => ctx.post)
    },
  })
}

export function useDeletePost() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (postId: string) => api<void>(`/api/v1/posts/${postId}`, { method: 'DELETE' }),
    onSuccess: (_d, postId) => {
      updatePostEverywhere(qc, postId, () => null)
      qc.removeQueries({ queryKey: keys.post(postId) })
    },
  })
}

export function useComments(postId: string) {
  return useInfiniteQuery({
    queryKey: keys.comments(postId),
    queryFn: ({ pageParam, signal }) =>
      api<CursorPage<Comment>>(`/api/v1/posts/${postId}/comments${qs({ cursor: pageParam, limit: 20 })}`, { signal }),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
  })
}

export function useAddComment(postId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (content: string) =>
      api<Comment>(`/api/v1/posts/${postId}/comments`, { method: 'POST', body: { content } }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: keys.comments(postId) })
      updatePostEverywhere(qc, postId, (p) => ({ ...p, commentCount: p.commentCount + 1 }))
    },
  })
}

export function useDeleteComment(postId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (commentId: string) =>
      api<void>(`/api/v1/posts/${postId}/comments/${commentId}`, { method: 'DELETE' }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: keys.comments(postId) })
      updatePostEverywhere(qc, postId, (p) => ({ ...p, commentCount: Math.max(0, p.commentCount - 1) }))
    },
  })
}

export function useUploadMedia() {
  return useMutation({
    mutationFn: (file: File) => {
      const form = new FormData()
      form.append('file', file)
      return api<MediaAsset>('/api/v1/media', { method: 'POST', body: form })
    },
  })
}

// ---------- Kullanıcılar ----------

export function useProfile(username: string) {
  return useQuery({
    queryKey: keys.profile(username),
    queryFn: ({ signal }) => api<UserProfile>(`/api/v1/users/${encodeURIComponent(username)}`, { signal }),
  })
}

export function useMe() {
  return useQuery({ queryKey: keys.me, queryFn: ({ signal }) => api<UserProfile>('/api/v1/users/me', { signal }) })
}

export function useUpdateProfile() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { displayName: string; bio: string }) =>
      api<UserProfile>('/api/v1/users/me', { method: 'PATCH', body }),
    onSuccess: (profile) => {
      qc.setQueryData(keys.me, profile)
      qc.setQueryData(keys.profile(profile.username), profile)
    },
  })
}

export function useFollow(username: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (follow: boolean) =>
      api<void>(`/api/v1/users/${encodeURIComponent(username)}/follow`, { method: follow ? 'PUT' : 'DELETE' }),
    onMutate: async (follow) => {
      await qc.cancelQueries({ queryKey: keys.profile(username) })
      const prev = qc.getQueryData<UserProfile>(keys.profile(username))
      if (prev) {
        qc.setQueryData<UserProfile>(keys.profile(username), {
          ...prev,
          followedByMe: follow,
          followerCount: Math.max(0, prev.followerCount + (follow ? 1 : -1)),
        })
      }
      return { prev }
    },
    onError: (_e, _v, ctx) => ctx?.prev && qc.setQueryData(keys.profile(username), ctx.prev),
    onSettled: () => {
      qc.invalidateQueries({ queryKey: keys.profile(username) })
      qc.invalidateQueries({ queryKey: keys.timeline('FOLLOWING') })
    },
  })
}

export function useUserSearch(query: string) {
  const q = query.trim()
  return useQuery({
    queryKey: keys.search(q),
    enabled: q.length >= 1,
    staleTime: 30_000,
    queryFn: ({ signal }) => api<UserSummary[]>(`/api/v1/users/search${qs({ q })}`, { signal }),
  })
}

export function useUsersByIds(ids: string[]) {
  const unique = [...new Set(ids)]
  return useQuery({
    queryKey: keys.usersByIds(unique),
    enabled: unique.length > 0,
    staleTime: 5 * 60_000,
    queryFn: ({ signal }) => api<UserSummary[]>(`/api/v1/users${qs({ ids: unique.join(',') })}`, { signal }),
    select: (users) => new Map(users.map((u) => [u.id, u])),
  })
}

// ---------- Mesajlaşma ----------

export function useConversations() {
  return useQuery({
    queryKey: keys.conversations,
    queryFn: ({ signal }) => api<Conversation[]>('/api/v1/conversations', { signal }),
  })
}

export function useMessages(conversationId: string | undefined) {
  return useInfiniteQuery({
    queryKey: keys.messages(conversationId ?? ''),
    enabled: !!conversationId,
    queryFn: ({ pageParam, signal }) =>
      api<ChatMessage[]>(`/api/v1/conversations/${conversationId}/messages${qs({ before: pageParam, limit: 30 })}`, {
        signal,
      }),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => (last.length < 30 ? null : (last[last.length - 1]?.id ?? null)),
  })
}

/** Gelen/gönderilen mesajı önbelleğe ekler; clientMessageId ile iyimser kopyayı değiştirir (çift görünmez). */
export function upsertMessage(qc: QueryClient, message: ChatMessage) {
  qc.setQueryData<InfiniteData<ChatMessage[]>>(keys.messages(message.conversationId), (data) => {
    if (!data) return data
    const exists = data.pages.some((p) =>
      p.some((m) => m.id === message.id || (!!message.clientMessageId && m.clientMessageId === message.clientMessageId)),
    )
    if (exists) {
      return {
        ...data,
        pages: data.pages.map((p) =>
          p.map((m) =>
            m.id === message.id || (!!message.clientMessageId && m.clientMessageId === message.clientMessageId)
              ? message
              : m,
          ),
        ),
      }
    }
    const [first = [], ...rest] = data.pages
    return { ...data, pages: [[message, ...first], ...rest] }
  })
}

export function removeMessage(qc: QueryClient, conversationId: string, clientMessageId: string) {
  qc.setQueryData<InfiniteData<ChatMessage[]>>(keys.messages(conversationId), (data) =>
    data ? { ...data, pages: data.pages.map((p) => p.filter((m) => m.clientMessageId !== clientMessageId)) } : data,
  )
}

export function useOpenDirect() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (participantId: string) =>
      api<Conversation>('/api/v1/conversations/direct', { method: 'POST', body: { participantId } }),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.conversations }),
  })
}

export function useMarkConversationRead() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (conversationId: string) =>
      api<void>(`/api/v1/conversations/${conversationId}/read`, { method: 'POST' }),
    onSuccess: (_d, conversationId) =>
      qc.setQueryData<Conversation[]>(keys.conversations, (list) =>
        list?.map((c) => (c.id === conversationId ? { ...c, unreadCount: 0 } : c)),
      ),
  })
}

// ---------- Bildirimler ----------

export function useNotifications() {
  return useInfiniteQuery({
    queryKey: keys.notifications,
    queryFn: ({ pageParam, signal }) =>
      api<PagedModel<AppNotification>>(`/api/v1/notifications${qs({ page: pageParam, size: 20 })}`, { signal }),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page.number + 1 < last.page.totalPages ? last.page.number + 1 : null),
  })
}

export function useUnreadNotificationCount() {
  return useQuery({
    queryKey: keys.unread,
    queryFn: ({ signal }) => api<{ unreadCount: number }>('/api/v1/notifications/unread-count', { signal }),
    select: (d) => d.unreadCount,
    refetchInterval: 120_000, // WebSocket koparsa da makul tazelik
  })
}

export function useMarkAllNotificationsRead() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => api<{ updated: number }>('/api/v1/notifications/read-all', { method: 'POST' }),
    onSuccess: () => {
      qc.setQueryData(keys.unread, { unreadCount: 0 })
      qc.invalidateQueries({ queryKey: keys.notifications })
    },
  })
}
