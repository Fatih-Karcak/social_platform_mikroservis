import { z } from 'zod'

/** Sunucudaki Bean Validation kurallarıyla birebir aynı: kullanıcı geri bildirimi anında, sunucu yine de doğrular. */
export const registerSchema = z.object({
  username: z
    .string()
    .trim()
    .min(3, 'En az 3 karakter')
    .max(30, 'En fazla 30 karakter')
    .regex(/^[a-zA-Z0-9_]+$/, 'Yalnızca harf, rakam ve _'),
  email: z.string().trim().max(254).email('Geçerli bir e-posta girin'),
  displayName: z.string().trim().max(50, 'En fazla 50 karakter').optional(),
  password: z
    .string()
    .min(8, 'En az 8 karakter')
    .max(64, 'En fazla 64 karakter')
    .regex(/[A-Z]/, 'En az bir büyük harf')
    .regex(/[a-z]/, 'En az bir küçük harf')
    .regex(/\d/, 'En az bir rakam'),
})

export type RegisterInput = z.infer<typeof registerSchema>

export function fieldErrorsOf(error: z.ZodError): Record<string, string> {
  const out: Record<string, string> = {}
  for (const issue of error.issues) {
    const key = String(issue.path[0] ?? '')
    if (!out[key]) out[key] = issue.message
  }
  return out
}

export const POST_MAX = 2000
export const COMMENT_MAX = 1000
export const MESSAGE_MAX = 2000
export const MAX_UPLOAD_BYTES = 10 * 1024 * 1024
export const ACCEPTED_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/gif']
