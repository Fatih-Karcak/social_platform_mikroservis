import {
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
  type InfiniteData,
  type QueryClient,
} from '@tanstack/react-query'
import { api } from './api'
import {
  allConversations,
  applyReceipt,
  chatKeys,
  markVerified,
  updateConversation,
  type ConversationPages,
} from './chat-cache'
import type {
  AppNotification,
  ChatMessage,
  Comment,
  Conversation,
  ConversationPage,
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

const MESSAGE_PAGE = 30

export function useConversations() {
  return useInfiniteQuery({
    queryKey: chatKeys.conversations,
    queryFn: ({ pageParam, signal }) =>
      api<ConversationPage>(`/api/v1/conversations${qs({ cursor: pageParam, limit: 30 })}`, { signal }),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
  })
}

/** Tek sohbet: listenin ilk sayfasında olmasa bile (ör. doğrudan bağlantıyla açılan eski sohbet) çalışır. */
export function useConversation(conversationId: string) {
  const qc = useQueryClient()
  return useQuery({
    queryKey: chatKeys.conversation(conversationId),
    queryFn: ({ signal }) => api<Conversation>(`/api/v1/conversations/${conversationId}`, { signal }),
    initialData: () =>
      allConversations(qc.getQueryData<ConversationPages>(chatKeys.conversations)).find((c) => c.id === conversationId),
    initialDataUpdatedAt: () => qc.getQueryState(chatKeys.conversations)?.dataUpdatedAt,
  })
}

export function useMessages(conversationId: string) {
  return useInfiniteQuery({
    queryKey: chatKeys.messages(conversationId),
    queryFn: async ({ pageParam, signal }) => {
      const page = await api<ChatMessage[]>(
        `/api/v1/conversations/${conversationId}/messages${qs({ before: pageParam, limit: MESSAGE_PAGE })}`,
        { signal },
      )
      // En yeni sayfa sunucunun o anki durumudur: bu sıraya kadar önbellek tamdır
      if (pageParam === null) markVerified(conversationId, page[0]?.seq ?? 0)
      return page
    },
    initialPageParam: null as number | null,
    // Sunucu yeniden eskiye döner: sonraki sayfa, bu sayfadaki en eski sıranın öncesidir
    getNextPageParam: (last) => (last.length < MESSAGE_PAGE ? null : (last[last.length - 1]?.seq ?? null)),
    // Canlı olaylar önbelleği güncel tutar; odak değişiminde tüm sayfaları yeniden çekmek gereksiz
    staleTime: Infinity,
  })
}

/** Yeniden bağlanınca kaçırılan mesajları {@code after} ile sırayla çeker (sayfa sayfa, boşluk kalmaz). */
export async function fetchMessagesAfter(conversationId: string, afterSeq: number): Promise<ChatMessage[]> {
  const result: ChatMessage[] = []
  let cursor = afterSeq
  for (let i = 0; i < 20; i++) {
    const page = await api<ChatMessage[]>(
      `/api/v1/conversations/${conversationId}/messages${qs({ after: cursor, limit: 100 })}`,
    )
    result.push(...page)
    const last = page[page.length - 1]
    if (last?.seq !== undefined) cursor = last.seq
    if (page.length < 100 || last?.seq === undefined) break
  }
  // Dönen aralıktaki eksik sıralar gerçek boşluktur: tekrar istenmez
  markVerified(conversationId, cursor)
  return result
}

export function useOpenDirect() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (participantId: string) =>
      api<Conversation>('/api/v1/conversations/direct', { method: 'POST', body: { participantId } }),
    onSuccess: (c) => {
      qc.setQueryData(chatKeys.conversation(c.id), c)
      void qc.invalidateQueries({ queryKey: chatKeys.conversations })
    },
  })
}

/** "Bu sıraya kadar okudum". Sunucu değeri yalnızca ileri taşır; diğer cihazlarıma ve karşı tarafa receipt gider. */
export function useMarkConversationRead(conversationId: string, meId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (seq: number) =>
      api<void>(`/api/v1/conversations/${conversationId}/read`, { method: 'POST', body: { seq } }),
    onSuccess: (_d, seq) =>
      updateConversation(qc, conversationId, (c) => applyReceipt(c, {
        userId: meId,
        readSeq: seq,
        deliveredSeq: seq,
      }, meId)),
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
