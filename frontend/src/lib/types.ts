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
  lastMessageAt: string | null
  lastMessagePreview: string | null
  unreadCount: number
}

export interface ChatMessage {
  id: string
  conversationId: string
  senderId: string
  senderUsername: string
  content: string
  sentAt: string
  clientMessageId: string | null
  /** Yalnızca istemci tarafı: sunucu onayı bekleyen iyimser mesaj */
  pending?: boolean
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
