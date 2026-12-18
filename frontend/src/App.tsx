import { lazy, Suspense, type ReactNode } from 'react'
import { createBrowserRouter, Navigate, Outlet, RouterProvider, useLocation } from 'react-router'
import { RouteErrorPage } from './components/ErrorBoundary'
import { Layout } from './components/Layout'
import { CenteredSpinner, EmptyState } from './components/ui'
import { useAuth } from './lib/auth-context'
import { LoginPage, RegisterPage } from './pages/AuthPages'
import { FeedPage } from './pages/FeedPage'

// Kod bölme: ilk yükte yalnızca akış ve giriş ekranları indirilir
const PostPage = lazy(() => import('./pages/PostPage').then((m) => ({ default: m.PostPage })))
const ProfilePage = lazy(() => import('./pages/ProfilePage').then((m) => ({ default: m.ProfilePage })))
const SearchPage = lazy(() => import('./pages/SearchPage').then((m) => ({ default: m.SearchPage })))
const MessagesPage = lazy(() => import('./pages/MessagesPage').then((m) => ({ default: m.MessagesPage })))
const NotificationsPage = lazy(() => import('./pages/NotificationsPage').then((m) => ({ default: m.NotificationsPage })))
const SettingsPage = lazy(() => import('./pages/SettingsPage').then((m) => ({ default: m.SettingsPage })))

function RequireAuth() {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <CenteredSpinner />
  if (status === 'anonymous') return <Navigate to="/login" replace state={{ from: location.pathname }} />
  return <Outlet />
}

const page = (node: ReactNode) => <Suspense fallback={<CenteredSpinner />}>{node}</Suspense>

const router = createBrowserRouter([
  { path: '/login', element: <LoginPage />, errorElement: <RouteErrorPage /> },
  { path: '/register', element: <RegisterPage />, errorElement: <RouteErrorPage /> },
  {
    element: <RequireAuth />,
    errorElement: <RouteErrorPage />,
    children: [
      {
        element: <Layout />,
        children: [
          {
            // Sayfa hatası yalnızca içerik alanını değiştirir; menü ve gerçek zamanlı bağlantı ayakta kalır
            errorElement: <RouteErrorPage />,
            children: [
              { index: true, element: <FeedPage /> },
              { path: 'p/:postId', element: page(<PostPage />) },
              { path: 'u/:username', element: page(<ProfilePage />) },
              { path: 'search', element: page(<SearchPage />) },
              { path: 'messages', element: page(<MessagesPage />) },
              { path: 'messages/:conversationId', element: page(<MessagesPage />) },
              { path: 'notifications', element: page(<NotificationsPage />) },
              { path: 'settings', element: page(<SettingsPage />) },
              { path: '*', element: <EmptyState title="Sayfa bulunamadı" /> },
            ],
          },
        ],
      },
    ],
  },
])

export function App() {
  return <RouterProvider router={router} />
}
