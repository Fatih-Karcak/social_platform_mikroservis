import { createContext, useContext } from 'react'

export type ToastKind = 'info' | 'success' | 'error'

export interface ToastContextValue {
  show: (message: string, kind?: ToastKind) => void
}

export const ToastContext = createContext<ToastContextValue>({ show: () => {} })

export function useToast(): ToastContextValue {
  return useContext(ToastContext)
}
