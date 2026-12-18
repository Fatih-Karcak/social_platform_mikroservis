import { NavLink, Outlet } from 'react-router'
import { useAuth, useCurrentUser } from '../lib/auth-context'
import { allConversations } from '../lib/chat-cache'
import { useConversations, useUnreadNotificationCount } from '../lib/queries'
import { Avatar } from './Avatar'
import { BellIcon, HomeIcon, MailIcon, SearchIcon, SettingsIcon, UserIcon } from './icons'
import { RealtimeProvider } from './RealtimeProvider'

function Badge({ count }: { count: number }) {
  if (count <= 0) return null
  return (
    <span className="absolute -right-1.5 -top-1.5 min-w-5 rounded-full bg-indigo-600 px-1 text-center text-[11px] font-bold leading-5 text-white">
      {count > 99 ? '99+' : count}
    </span>
  )
}

function Nav() {
  const me = useCurrentUser()
  const { data: unreadNotifications = 0 } = useUnreadNotificationCount()
  const { data: conversations } = useConversations()
  const unreadMessages = allConversations(conversations).reduce((sum, c) => sum + c.unreadCount, 0)

  const items = [
    { to: '/', label: 'Ana sayfa', icon: <HomeIcon />, end: true },
    { to: '/search', label: 'Keşfet', icon: <SearchIcon /> },
    { to: '/notifications', label: 'Bildirimler', icon: <BellIcon />, badge: unreadNotifications },
    { to: '/messages', label: 'Mesajlar', icon: <MailIcon />, badge: unreadMessages },
    { to: `/u/${me.username}`, label: 'Profil', icon: <UserIcon /> },
    { to: '/settings', label: 'Ayarlar', icon: <SettingsIcon />, desktopOnly: true },
  ]

  const linkClass = ({ isActive }: { isActive: boolean }) =>
    `flex items-center gap-4 rounded-full px-4 py-3 text-[15px] transition hover:bg-zinc-100 dark:hover:bg-zinc-900 ${isActive ? 'font-bold' : ''}`

  return (
    <>
      {/* Masaüstü yan menü */}
      <nav aria-label="Ana menü" className="sticky top-0 hidden h-dvh w-64 shrink-0 flex-col gap-1 px-3 py-4 md:flex">
        <NavLink to="/" className="mb-4 px-4 text-2xl font-black tracking-tight text-indigo-600">
          halka
        </NavLink>
        {items.map((i) => (
          <NavLink key={i.to} to={i.to} end={i.end} className={linkClass}>
            <span className="relative">
              {i.icon}
              <Badge count={i.badge ?? 0} />
            </span>
            {i.label}
          </NavLink>
        ))}
        <UserMenu />
      </nav>
      {/* Mobil alt menü */}
      <nav aria-label="Ana menü" className="fixed inset-x-0 bottom-0 z-20 flex justify-around border-t border-zinc-200 bg-white/95 py-2 backdrop-blur md:hidden dark:border-zinc-800 dark:bg-zinc-950/95">
        {items
          .filter((i) => !i.desktopOnly)
          .map((i) => (
            <NavLink key={i.to} to={i.to} end={i.end} aria-label={i.label} className={({ isActive }) => `relative rounded-full p-3 ${isActive ? 'text-indigo-600' : ''}`}>
              {i.icon}
              <Badge count={i.badge ?? 0} />
            </NavLink>
          ))}
      </nav>
    </>
  )
}

function UserMenu() {
  const { user, logout } = useAuth()
  if (!user) return null
  return (
    <div className="mt-auto flex items-center gap-3 rounded-full p-2">
      <Avatar name={user.username} size={36} />
      <div className="min-w-0 flex-1 text-sm">
        <p className="truncate font-semibold">{user.displayName ?? user.username}</p>
        <p className="truncate text-zinc-500">@{user.username}</p>
      </div>
      <button type="button" onClick={() => void logout()} className="rounded-full px-3 py-1.5 text-xs font-semibold hover:bg-zinc-100 dark:hover:bg-zinc-900">
        Çıkış
      </button>
    </div>
  )
}

export function Layout() {
  return (
    <RealtimeProvider>
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:left-2 focus:top-2 focus:z-50 focus:rounded focus:bg-indigo-600 focus:px-3 focus:py-2 focus:text-white">
        İçeriğe atla
      </a>
      <div className="mx-auto flex max-w-6xl">
        <Nav />
        <main id="main" className="min-h-dvh w-full max-w-2xl border-zinc-200 pb-20 md:border-x md:pb-0 dark:border-zinc-800">
          <Outlet />
        </main>
      </div>
    </RealtimeProvider>
  )
}
