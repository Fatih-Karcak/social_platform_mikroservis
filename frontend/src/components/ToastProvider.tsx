import { useCallback, useMemo, useRef, useState, type ReactNode } from 'react'
import { ToastContext, type ToastKind } from '../lib/toast-context'

interface Toast {
  id: number
  message: string
  kind: ToastKind
}

const styles: Record<ToastKind, string> = {
  info: 'bg-zinc-900 text-white dark:bg-zinc-100 dark:text-zinc-900',
  success: 'bg-emerald-700 text-white', // emerald-600 beyaz metinle 4.5:1 kontrastı sağlamıyor
  error: 'bg-red-600 text-white',
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([])
  const nextId = useRef(0)

  const show = useCallback((message: string, kind: ToastKind = 'info') => {
    const id = ++nextId.current
    setToasts((t) => [...t.slice(-3), { id, message, kind }])
    window.setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 4500)
  }, [])

  const value = useMemo(() => ({ show }), [show])

  return (
    <ToastContext.Provider value={value}>
      {children}
      {/* aria-live: ekran okuyucular bildirimleri duyurur */}
      <div aria-live="polite" className="pointer-events-none fixed inset-x-0 bottom-20 z-50 flex flex-col items-center gap-2 px-4 md:bottom-6">
        {toasts.map((t) => (
          <div key={t.id} role="status" className={`pointer-events-auto max-w-sm rounded-xl px-4 py-3 text-sm shadow-lg ${styles[t.kind]}`}>
            {t.message}
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}
