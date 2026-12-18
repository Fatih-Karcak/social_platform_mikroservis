import { useDeferredValue, useState } from 'react'
import { Link } from 'react-router'
import { Avatar } from '../components/Avatar'
import { EmptyState, PageHeader, Spinner, inputClass } from '../components/ui'
import { useUserSearch } from '../lib/queries'

export function SearchPage() {
  const [query, setQuery] = useState('')
  // Her tuş vuruşunda istek atmamak için React'ın ertelenmiş değeri (debounce benzeri)
  const deferred = useDeferredValue(query)
  const results = useUserSearch(deferred)

  return (
    <>
      <PageHeader title="Keşfet" />
      <div className="px-4 py-3">
        <label htmlFor="search" className="sr-only">Kullanıcı ara</label>
        <input id="search" type="search" autoFocus className={inputClass} placeholder="Kullanıcı ara" value={query} onChange={(e) => setQuery(e.target.value)} maxLength={50} />
      </div>
      {results.isFetching && <div className="flex justify-center py-4"><Spinner label="Aranıyor" /></div>}
      {deferred.trim() && results.data?.length === 0 && <EmptyState title="Sonuç bulunamadı" />}
      <ul>
        {results.data?.map((u) => (
          <li key={u.id}>
            <Link to={`/u/${u.username}`} className="flex items-center gap-3 px-4 py-3 hover:bg-zinc-50 dark:hover:bg-zinc-900">
              <Avatar name={u.username} />
              <div>
                <p className="font-semibold">{u.displayName ?? u.username}</p>
                <p className="text-sm text-zinc-500">@{u.username}</p>
              </div>
            </Link>
          </li>
        ))}
      </ul>
    </>
  )
}
