import { describe, expect, it } from 'vitest'
import { newClientId, relativeTime } from '../format'

describe('relativeTime', () => {
  const now = new Date('2026-06-01T12:00:00Z')
  it('çok yakın zaman için "şimdi" döner', () => {
    expect(relativeTime('2026-06-01T11:59:30Z', now)).toBe('şimdi')
  })
  it('dakika ve saatleri göreli yazar', () => {
    expect(relativeTime('2026-06-01T11:55:00Z', now)).toBe('5 dakika önce')
    expect(relativeTime('2026-06-01T09:00:00Z', now)).toBe('3 saat önce')
  })
})

describe('newClientId', () => {
  it('her seferinde benzersiz ve sunucu sınırı (64) içinde', () => {
    const a = newClientId()
    expect(a).not.toBe(newClientId())
    expect(a.length).toBeLessThanOrEqual(64)
  })
})
