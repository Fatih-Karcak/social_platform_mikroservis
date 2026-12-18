import { useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'
import { ApiError } from '../lib/api'
import { useAuth } from '../lib/auth-context'
import { fieldErrorsOf, registerSchema } from '../lib/validation'
import { Button, Field, inputClass } from '../components/ui'

function AuthShell({ title, children, footer }: { title: string; children: React.ReactNode; footer: React.ReactNode }) {
  return (
    <main className="flex min-h-dvh items-center justify-center px-4 py-10">
      <div className="w-full max-w-sm">
        <p className="mb-8 text-center text-4xl font-black tracking-tight text-indigo-600">halka</p>
        <div className="rounded-2xl border border-zinc-200 p-6 shadow-sm dark:border-zinc-800">
          <h1 className="mb-6 text-xl font-bold">{title}</h1>
          {children}
        </div>
        <p className="mt-6 text-center text-sm text-zinc-500">{footer}</p>
      </div>
    </main>
  )
}

export function LoginPage() {
  const { status, login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [usernameOrEmail, setUsernameOrEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [pending, setPending] = useState(false)

  if (status === 'authenticated') return <Navigate to="/" replace />
  const from = (location.state as { from?: string } | null)?.from ?? '/'

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault()
    setError(null)
    setPending(true)
    try {
      await login(usernameOrEmail.trim(), password)
      navigate(from.startsWith('/') && !from.startsWith('//') ? from : '/', { replace: true })
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Giriş başarısız')
    } finally {
      setPending(false)
    }
  }

  return (
    <AuthShell title="Giriş yap" footer={<>Hesabın yok mu? <Link to="/register" className="font-semibold text-indigo-600 hover:underline">Kayıt ol</Link></>}>
      <form onSubmit={onSubmit} className="flex flex-col gap-4" noValidate>
        <Field label="Kullanıcı adı veya e-posta" htmlFor="login-id">
          <input id="login-id" className={inputClass} autoComplete="username" required value={usernameOrEmail} onChange={(e) => setUsernameOrEmail(e.target.value)} />
        </Field>
        <Field label="Şifre" htmlFor="login-password">
          <input id="login-password" type="password" className={inputClass} autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} />
        </Field>
        {error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{error}</p>}
        <Button type="submit" loading={pending} disabled={!usernameOrEmail || !password}>
          Giriş yap
        </Button>
      </form>
    </AuthShell>
  )
}

export function RegisterPage() {
  const { status, register } = useAuth()
  const navigate = useNavigate()
  const [form, setForm] = useState({ username: '', email: '', displayName: '', password: '' })
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [pending, setPending] = useState(false)

  if (status === 'authenticated') return <Navigate to="/" replace />

  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement>) => setForm((f) => ({ ...f, [k]: e.target.value }))

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault()
    setFormError(null)
    const parsed = registerSchema.safeParse({ ...form, displayName: form.displayName || undefined })
    if (!parsed.success) {
      setErrors(fieldErrorsOf(parsed.error))
      return
    }
    setErrors({})
    setPending(true)
    try {
      await register(parsed.data)
      navigate('/', { replace: true })
    } catch (err) {
      if (err instanceof ApiError && Object.keys(err.fieldErrors).length) setErrors(err.fieldErrors)
      else setFormError(err instanceof Error ? err.message : 'Kayıt başarısız')
    } finally {
      setPending(false)
    }
  }

  const input = (k: keyof typeof form, label: string, props: React.InputHTMLAttributes<HTMLInputElement>, hint?: string) => (
    <Field label={label} htmlFor={`reg-${k}`} error={errors[k]} {...(hint ? { hint } : {})}>
      <input
        id={`reg-${k}`}
        className={inputClass}
        value={form[k]}
        onChange={set(k)}
        aria-invalid={!!errors[k]}
        aria-describedby={errors[k] ? `reg-${k}-error` : undefined}
        {...props}
      />
    </Field>
  )

  return (
    <AuthShell title="Hesap oluştur" footer={<>Zaten hesabın var mı? <Link to="/login" className="font-semibold text-indigo-600 hover:underline">Giriş yap</Link></>}>
      <form onSubmit={onSubmit} className="flex flex-col gap-4" noValidate>
        {input('username', 'Kullanıcı adı', { autoComplete: 'username', maxLength: 30 }, '3-30 karakter: harf, rakam, _')}
        {input('displayName', 'Görünen ad (isteğe bağlı)', { autoComplete: 'name', maxLength: 50 })}
        {input('email', 'E-posta', { type: 'email', autoComplete: 'email' })}
        {input('password', 'Şifre', { type: 'password', autoComplete: 'new-password', maxLength: 64 }, 'En az 8 karakter; büyük harf, küçük harf ve rakam')}
        {formError && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{formError}</p>}
        <Button type="submit" loading={pending}>
          Kayıt ol
        </Button>
      </form>
    </AuthShell>
  )
}
