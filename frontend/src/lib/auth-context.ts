import { createContext, useContext } from 'react'
import type { UserSummary } from './types'

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous'

export interface AuthContextValue {
  status: AuthStatus
  user: UserSummary | null
  login: (usernameOrEmail: string, password: string) => Promise<void>
  register: (data: { username: string; email: string; password: string; displayName?: string }) => Promise<void>
  logout: () => Promise<void>
  logoutAll: () => Promise<void>
  updateUser: (user: UserSummary) => void
}

export const AuthContext = createContext<AuthContextValue | null>(null)

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth, AuthProvider içinde kullanılmalı')
  return ctx
}

/** Yalnızca giriş yapılmış sayfalarda: kullanıcı kesin vardır. */
export function useCurrentUser(): UserSummary {
  const { user } = useAuth()
  if (!user) throw new Error('Oturum açılmamış')
  return user
}
