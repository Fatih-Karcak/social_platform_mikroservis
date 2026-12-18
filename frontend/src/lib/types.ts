export interface UserSummary {
  id: string
  username: string
  displayName: string | null
}

export interface UserProfile extends UserSummary {
  bio: string | null
  createdAt: string
  followerCount: number
  followingCount: number
  followedByMe: boolean
}

export interface AuthResponse {
  accessToken: string
  expiresIn: number
  user: UserSummary
}

export interface CursorPage<T> {
  items: T[]
  nextCursor: string | null
}

export interface Post {
  id: string
  authorId: string
  authorUsername: string
  content: string
  mediaId: string | null
  likeCount: number
  commentCount: number
  createdAt: string
  likedByCurrentUser: boolean
}

export interface Comment {
  id: string
  postId: string
  authorId: string
  authorUsername: string
  content: string
  createdAt: string
}

export interface MediaAsset {
  id: string
  originalFilename: string
  url: string
  thumbnailUrl: string | null
  contentType: string
  sizeBytes: number
  status: 'UPLOADED' | 'PROCESSING' | 'READY' | 'FAILED'
  createdAt: string
}

export interface Conversation {
  id: string
  type: 'DIRECT' | 'GROUP'
  groupName: string | null
  participantIds: string[]
  createdAt: string
  lastMessageAt: string
  lastMessagePreview: string | null
  lastSenderId: string | null
  /** Sohbetteki en yüksek mesaj sırası; okunmamış = lastMessageSeq - kendi readSeq'im */
  lastMessageSeq: number
  unreadCount: number
  /** üye → okuduğu son sıra */
  readSeq: Record<string, number>
  /** üye → cihazına iletilen son sıra */
  deliveredSeq: Record<string, number>
}

export interface ConversationPage {
  items: Conversation[]
  nextCursor: string | null
}

export interface ChatMessage {
  id: string
  conversationId: string
  /** Sohbet içi kesin sıra (sunucu atar). İyimser mesajda henüz yoktur. */
  seq?: number
  senderId: string
  senderUsername: string
  content: string
  sentAt: string
  clientMessageId: string | null
  /** Yalnızca istemci tarafı: sunucu onayı bekleyen iyimser mesaj */
  pending?: boolean
  /** Yalnızca istemci tarafı: gönderilemedi (tekrar denenebilir, aynı clientMessageId ile) */
  failed?: string
}

/** /user/queue/messages üzerindeki türlendirilmiş olaylar */
export type ChatEvent =
  | { type: 'message'; message: ChatMessage }
  | { type: 'receipt'; conversationId: string; userId: string; readSeq: number; deliveredSeq: number }
  | { type: 'conversation'; conversationId: string }

export interface ChatError {
  error: string
  clientMessageId: string | null
}

export type NotificationType = 'USER_WELCOME' | 'NEW_FOLLOWER' | 'POST_LIKED' | 'POST_COMMENTED' | 'NEW_MESSAGE'

export interface AppNotification {
  id: string
  type: NotificationType
  message: string
  actorUsername: string | null
  referenceId: string | null
  read: boolean
  createdAt: string
}

export interface PagedModel<T> {
  content: T[]
  page: { size: number; number: number; totalElements: number; totalPages: number }
}
