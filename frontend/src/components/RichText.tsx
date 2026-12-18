import { Fragment } from 'react'
import { Link } from 'react-router'

// Yalnızca http(s) bağlantıları ve @kullanıcı etiketleri; asla HTML yorumlanmaz (React metni escape eder)
const TOKEN = /(https?:\/\/[^\s<>"']+[^\s<>"'.,;:!?)\]])|(@[A-Za-z0-9_]{3,30})/g

export function RichText({ text }: { text: string }) {
  const parts: React.ReactNode[] = []
  let last = 0
  for (const match of text.matchAll(TOKEN)) {
    const index = match.index ?? 0
    if (index > last) parts.push(text.slice(last, index))
    const [token, url, mention] = match
    if (url) {
      parts.push(
        <a
          key={index}
          href={url}
          target="_blank"
          rel="noopener noreferrer nofollow ugc"
          className="text-indigo-600 hover:underline dark:text-indigo-400"
          onClick={(e) => e.stopPropagation()}
        >
          {url.length > 50 ? `${url.slice(0, 47)}…` : url}
        </a>,
      )
    } else if (mention) {
      parts.push(
        <Link
          key={index}
          to={`/u/${mention.slice(1)}`}
          className="font-medium text-indigo-600 hover:underline dark:text-indigo-400"
          onClick={(e) => e.stopPropagation()}
        >
          {mention}
        </Link>,
      )
    } else {
      parts.push(token)
    }
    last = index + token.length
  }
  if (last < text.length) parts.push(text.slice(last))
  return (
    <p className="whitespace-pre-wrap break-words">
      {parts.map((p, i) => (
        <Fragment key={i}>{p}</Fragment>
      ))}
    </p>
  )
}
