import { useEffect, useRef } from 'react'
import { Button, Spinner } from './ui'

/** Görünür olduğunda sonraki sayfayı yükler; erişilebilirlik için klavyeyle de tetiklenebilir buton sunar. */
export function InfiniteScrollTrigger({
  hasNextPage,
  isFetchingNextPage,
  fetchNextPage,
}: {
  hasNextPage: boolean
  isFetchingNextPage: boolean
  fetchNextPage: () => void
}) {
  const ref = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const el = ref.current
    if (!el || !hasNextPage) return
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting) && !isFetchingNextPage) fetchNextPage()
      },
      { rootMargin: '400px' },
    )
    observer.observe(el)
    return () => observer.disconnect()
  }, [hasNextPage, isFetchingNextPage, fetchNextPage])

  if (!hasNextPage) return null
  return (
    <div ref={ref} className="flex justify-center py-6">
      {isFetchingNextPage ? (
        <Spinner label="Daha fazla yükleniyor" />
      ) : (
        <Button variant="ghost" onClick={fetchNextPage}>
          Daha fazla göster
        </Button>
      )}
    </div>
  )
}
