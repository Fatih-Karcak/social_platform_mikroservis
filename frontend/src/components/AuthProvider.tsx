import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { authApi, refreshSession, setSessionExpiredHandler, tokenStore } from '../lib/api'
import { AuthContext, type AuthContextValue, type AuthStatus } from '../lib/auth-context'
import type { AuthResponse, UserSummary } from '../lib/types'

const CHANNEL = 'halka-auth'

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  const [status, setStatus] = useState<AuthStatus>('loading')
  const [user, setUser] = useState<UserSummary | null>(null)
  const refreshTimer = useRef<number | undefined>(undefined)
  const channel = useRef<BroadcastChannel | null>(null)

  const clearSession = useCallback(() => {
    window.clearTimeout(refreshTimer.current)
    tokenStore.set(null)
    setUser(null)
    setStatus('anonymous')
    queryClient.clear() // önceki kullanıcının önbelleğe alınmış verisi sızmasın
  }, [queryClient])

  // Kendini yeniden planlayan zamanlayıcı; useCallback içinde kendine referans vermemek için ref kullanılır
  const applyRef = useRef<(auth: AuthResponse) => void>(() => {})
  const applySession = useCallback((auth: AuthResponse) => applyRef.current(auth), [])
  useEffect(() => {
    applyRef.current = (auth: AuthResponse) => {
      tokenStore.set(auth.accessToken)
      setUser(auth.user)
      setStatus('authenticated')
      // Access token süresi dolmadan ~1 dk önce sessizce yenile
      window.clearTimeout(refreshTimer.current)
      const delay = Math.max(10, auth.expiresIn - 60) * 1000
      refreshTimer.current = window.setTimeout(async () => {
        const next = await refreshSession()
        if (next) applyRef.current(next)
        else clearSession()
      }, delay)
    }
  }, [clearSession])

  // Sayfa açılışında HttpOnly cookie ile oturumu geri yükle
  useEffect(() => {
    let cancelled = false
    refreshSession().then((auth) => {
      if (cancelled) return
      if (auth) applySession(auth)
      else setStatus('anonymous')
    })
    return () => {
      cancelled = true
    }
  }, [applySession])

  // Sekmeler arası senkronizasyon: bir sekmede çıkış → tüm sekmelerde çıkış
  useEffect(() => {
    if (typeof BroadcastChannel === 'undefined') return
    const bc = new BroadcastChannel(CHANNEL)
    channel.current = bc
    bc.onmessage = (e: MessageEvent<string>) => {
      if (e.data === 'logout') clearSession()
      if (e.data === 'login') {
        refreshSession().then((auth) => auth && applySession(auth))
      }
    }
    return () => bc.close()
  }, [applySession, clearSession])

  useEffect(() => {
    setSessionExpiredHandler(clearSession)
    return () => setSessionExpiredHandler(null)
  }, [clearSession])

  const value = useMemo<AuthContextValue>(() => ({
    status,
    user,
    login: async (usernameOrEmail, password) => {
      applySession(await authApi.login(usernameOrEmail, password))
      channel.current?.postMessage('login')
    },
    register: async (data) => {
      applySession(await authApi.register(data))
      channel.current?.postMessage('login')
    },
    logout: async () => {
      try {
        await authApi.logout()
      } finally {
        clearSession()
        channel.current?.postMessage('logout')
      }
    },
    logoutAll: async () => {
      try {
        await authApi.logoutAll()
      } finally {
        clearSession()
        channel.current?.postMessage('logout')
      }
    },
    updateUser: (u) => setUser(u),
  }), [status, user, applySession, clearSession])

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
