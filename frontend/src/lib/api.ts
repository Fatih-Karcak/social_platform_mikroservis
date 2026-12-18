import type { AuthResponse } from './types'

/** RFC 9457 Problem Details'tan türetilen hata. */
export class ApiError extends Error {
  readonly status: number
  readonly fieldErrors: Record<string, string>

  constructor(status: number, message: string, fieldErrors: Record<string, string> = {}) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.fieldErrors = fieldErrors
  }
}

type Listener = (token: string | null) => void

/**
 * Access token YALNIZCA bellekte tutulur (localStorage/sessionStorage değil): XSS olsa bile kalıcı
 * olarak çalınamaz. Sayfa yenilendiğinde oturum, HttpOnly refresh cookie'si ile geri yüklenir.
 */
class TokenStore {
  private token: string | null = null
  private listeners = new Set<Listener>()

  get(): string | null {
    return this.token
  }

  set(token: string | null): void {
    this.token = token
    this.listeners.forEach((l) => l(token))
  }

  subscribe(listener: Listener): () => void {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }
}

export const tokenStore = new TokenStore()

/**
 * Token'ın {@code exp} alanına göre süresi {@code seconds} içinde doluyor mu? İmza burada doğrulanmaz
 * (bu yalnızca istemci tarafı bir zamanlama ipucudur; yetkilendirme kararını sunucu verir).
 */
export function tokenExpiresWithin(token: string | null, seconds: number, now: number = Date.now()): boolean {
  if (!token) return true
  try {
    const payload = token.split('.')[1]
    if (!payload) return true
    const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(payload.length / 4) * 4, '='))
    const exp = (JSON.parse(json) as { exp?: unknown }).exp
    return typeof exp !== 'number' || exp * 1000 - now < seconds * 1000
  } catch {
    return true
  }
}

let onSessionExpired: (() => void) | null = null
export function setSessionExpiredHandler(handler: (() => void) | null): void {
  onSessionExpired = handler
}

/** Oturum yenilenemediğinde (ör. "tüm cihazlardan çıkış") uygulamayı giriş ekranına döndürür. */
export function notifySessionExpired(): void {
  onSessionExpired?.()
}

const CSRF_HEADER = { 'X-Requested-With': 'XMLHttpRequest' } as const

let refreshInFlight: Promise<AuthResponse | null> | null = null

/**
 * Refresh token rotation'da aynı anda iki refresh isteği gitmesi, sunucuda "yeniden kullanım"
 * olarak algılanıp oturumu düşürür. Bu yüzden eşzamanlı çağrılar tek bir istekte birleştirilir.
 */
export function refreshSession(): Promise<AuthResponse | null> {
  if (!refreshInFlight) {
    const doRefresh = async (): Promise<AuthResponse | null> => {
      try {
        const res = await fetch('/api/v1/auth/refresh', {
          method: 'POST',
          credentials: 'same-origin',
          headers: CSRF_HEADER,
        })
        if (!res.ok) {
          tokenStore.set(null)
          return null
        }
        const data = (await res.json()) as AuthResponse
        tokenStore.set(data.accessToken)
        return data
      } catch {
        return null
      }
    }
    // Web Locks API: birden fazla sekme aynı anda refresh yapmasın (cookie tüm sekmelerde ortak)
    const locked =
      typeof navigator !== 'undefined' && 'locks' in navigator
        ? navigator.locks.request('halka-auth-refresh', doRefresh)
        : doRefresh()
    refreshInFlight = locked.finally(() => {
      refreshInFlight = null
    })
  }
  return refreshInFlight
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  signal?: AbortSignal
  /** Auth uçları (login/register) için false */
  auth?: boolean
}

async function parseError(res: Response): Promise<ApiError> {
  let message = defaultMessage(res.status)
  let fieldErrors: Record<string, string> = {}
  try {
    const body = (await res.json()) as { detail?: string; errors?: Record<string, string> }
    if (body.detail) message = body.detail
    if (body.errors) fieldErrors = body.errors
  } catch {
    /* gövde JSON değil */
  }
  return new ApiError(res.status, message, fieldErrors)
}

function defaultMessage(status: number): string {
  if (status === 401) return 'Oturumunuzun süresi doldu, lütfen tekrar giriş yapın.'
  if (status === 403) return 'Bu işlem için yetkiniz yok.'
  if (status === 404) return 'Bulunamadı.'
  if (status === 413) return 'Dosya çok büyük.'
  if (status === 429) return 'Çok fazla istek gönderdiniz, lütfen biraz bekleyin.'
  if (status >= 500) return 'Sunucuda bir sorun oluştu, lütfen tekrar deneyin.'
  return 'İstek başarısız oldu.'
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, signal, auth = true } = options

  const send = (token: string | null) => {
    const headers: Record<string, string> = { Accept: 'application/json', ...CSRF_HEADER }
    let payload: BodyInit | undefined
    if (body instanceof FormData) {
      payload = body
    } else if (body !== undefined) {
      headers['Content-Type'] = 'application/json'
      payload = JSON.stringify(body)
    }
    if (auth && token) headers.Authorization = `Bearer ${token}`
    return fetch(path, { method, headers, body: payload, signal, credentials: 'same-origin' })
  }

  let res = await send(tokenStore.get())
  if (res.status === 401 && auth) {
    const refreshed = await refreshSession()
    if (refreshed) {
      res = await send(refreshed.accessToken)
    } else {
      onSessionExpired?.()
    }
  }
  if (!res.ok) throw await parseError(res)
  if (res.status === 204 || res.headers.get('Content-Length') === '0') return undefined as T
  const text = await res.text()
  return (text ? JSON.parse(text) : undefined) as T
}

export const authApi = {
  login: (usernameOrEmail: string, password: string) =>
    api<AuthResponse>('/api/v1/auth/login', { method: 'POST', body: { usernameOrEmail, password }, auth: false }),
  register: (data: { username: string; email: string; password: string; displayName?: string }) =>
    api<AuthResponse>('/api/v1/auth/register', { method: 'POST', body: data, auth: false }),
  logout: () => api<void>('/api/v1/auth/logout', { method: 'POST', auth: false }),
  logoutAll: () => api<void>('/api/v1/auth/logout-all', { method: 'POST' }),
}

export function mediaUrl(mediaId: string, variant: 'file' | 'thumbnail' = 'file'): string {
  return `/api/v1/media/${encodeURIComponent(mediaId)}/${variant}`
}
