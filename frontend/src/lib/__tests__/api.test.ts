import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError, refreshSession, tokenExpiresWithin, tokenStore } from '../api'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const session = { accessToken: 'new-token', expiresIn: 900, user: { id: 'u1', username: 'ayse', displayName: null } }

afterEach(() => {
  vi.unstubAllGlobals()
  tokenStore.set(null)
})

describe('refreshSession', () => {
  it('eşzamanlı çağrıları tek bir isteğe indirger (rotation yeniden kullanımını önler)', async () => {
    const fetchMock = vi.fn(() => Promise.resolve(json(200, session)))
    vi.stubGlobal('fetch', fetchMock)

    const [a, b, c] = await Promise.all([refreshSession(), refreshSession(), refreshSession()])

    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(a).toEqual(session)
    expect(b).toBe(a)
    expect(c).toBe(a)
    expect(tokenStore.get()).toBe('new-token')
  })

  it('CSRF başlığını gönderir ve token gövdede değil cookie ile taşınır', async () => {
    const fetchMock = vi.fn<(url: string, init?: RequestInit) => Promise<Response>>(() => Promise.resolve(json(200, session)))
    vi.stubGlobal('fetch', fetchMock)
    await refreshSession()
    const init = fetchMock.mock.calls[0]![1]!
    expect(init.headers).toMatchObject({ 'X-Requested-With': 'XMLHttpRequest' })
    expect(init.body).toBeUndefined()
    expect(init.credentials).toBe('same-origin')
  })
})

describe('api', () => {
  it('401 sonrası oturumu yenileyip isteği bir kez tekrarlar', async () => {
    tokenStore.set('expired')
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(json(200, session))
      .mockResolvedValueOnce(json(200, { ok: true }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(api('/api/v1/users/me')).resolves.toEqual({ ok: true })
    const retryInit = fetchMock.mock.calls[2]![1] as RequestInit
    expect((retryInit.headers as Record<string, string>).Authorization).toBe('Bearer new-token')
  })

  it('Problem Details gövdesini ApiError\'a çevirir', async () => {
    vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(json(400, { detail: 'Geçersiz', errors: { username: 'kısa' } }))))
    const err = await api('/x', { auth: false }).catch((e: unknown) => e)
    expect(err).toBeInstanceOf(ApiError)
    expect(err).toMatchObject({ status: 400, message: 'Geçersiz', fieldErrors: { username: 'kısa' } })
  })
})

describe('tokenExpiresWithin', () => {
  const tokenWithExp = (exp: number) => `h.${btoa(JSON.stringify({ exp })).replace(/=+$/, '')}.s`

  it('exp alanına göre karar verir', () => {
    const now = 1_000_000_000_000
    expect(tokenExpiresWithin(tokenWithExp(now / 1000 + 600), 30, now)).toBe(false)
    expect(tokenExpiresWithin(tokenWithExp(now / 1000 + 10), 30, now)).toBe(true)
  })

  it('bozuk veya eksik token her zaman yenilenmeli sayılır', () => {
    expect(tokenExpiresWithin(null, 30)).toBe(true)
    expect(tokenExpiresWithin('junk', 30)).toBe(true)
    expect(tokenExpiresWithin('a.!!!.c', 30)).toBe(true)
  })
})
