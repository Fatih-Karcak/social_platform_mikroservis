import { describe, expect, it } from 'vitest'
import { fieldErrorsOf, registerSchema } from '../validation'

const valid = { username: 'ayse_1', email: 'ayse@example.com', password: 'Guclu123' }

describe('registerSchema', () => {
  it('geçerli girdiyi kabul eder', () => {
    expect(registerSchema.safeParse(valid).success).toBe(true)
  })

  it.each([
    ['password', 'kisa1A', 'En az 8 karakter'],
    ['password', 'tamamenkucuk1', 'En az bir büyük harf'],
    ['username', 'ay', 'En az 3 karakter'],
    ['username', 'ayşe!', 'Yalnızca harf, rakam ve _'],
  ])('%s=%s reddedilir', (field, value, message) => {
    const result = registerSchema.safeParse({ ...valid, [field]: value })
    expect(result.success).toBe(false)
    if (!result.success) expect(fieldErrorsOf(result.error)[field]).toBe(message)
  })
})
