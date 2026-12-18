import { Component, type ErrorInfo, type ReactNode } from 'react'
import { isRouteErrorResponse, useRouteError } from 'react-router'
import { isStaleBundleError } from '../lib/errors'

function Fallback({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const stale = isStaleBundleError(error)
  return (
    <div role="alert" className="mx-auto flex min-h-[60dvh] max-w-md flex-col items-center justify-center gap-3 p-6 text-center">
      <h1 className="text-xl font-bold">{stale ? 'Uygulama güncellendi' : 'Bir şeyler ters gitti'}</h1>
      <p className="text-sm text-zinc-500">
        {stale
          ? 'Yeni sürümü yüklemek için sayfayı yenileyin.'
          : 'Bu bölüm görüntülenemedi. Tekrar deneyebilir ya da sayfayı yenileyebilirsiniz.'}
      </p>
      <div className="flex gap-2">
        {onRetry && !stale && (
          <button type="button" onClick={onRetry} className="rounded-full border border-zinc-300 px-4 py-2 text-sm font-semibold dark:border-zinc-700">
            Tekrar dene
          </button>
        )}
        <button type="button" onClick={() => window.location.reload()} className="rounded-full bg-indigo-600 px-4 py-2 text-sm font-semibold text-white">
          Sayfayı yenile
        </button>
      </div>
    </div>
  )
}

interface State {
  error: unknown
}

/**
 * Router dışındaki (sağlayıcılar dahil) beklenmeyen render hatalarını yakalar: beyaz ekran yerine
 * kurtarma seçenekleri gösterilir. Hata ayrıntısı kullanıcıya gösterilmez, yalnızca konsola yazılır.
 */
export class ErrorBoundary extends Component<{ children: ReactNode }, State> {
  state: State = { error: null }

  static getDerivedStateFromError(error: unknown): State {
    return { error }
  }

  componentDidCatch(error: unknown, info: ErrorInfo) {
    console.error('Yakalanmamış arayüz hatası', error, info.componentStack)
  }

  render() {
    if (this.state.error) return <Fallback error={this.state.error} onRetry={() => this.setState({ error: null })} />
    return this.props.children
  }
}

/** Rota düzeyi hata ekranı (render, lazy yükleme veya loader hataları). Menü ve oturum ayakta kalır. */
export function RouteErrorPage() {
  const error = useRouteError()
  if (isRouteErrorResponse(error) && error.status === 404) {
    return <Fallback error={new Error('Sayfa bulunamadı')} />
  }
  return <Fallback error={error} />
}
