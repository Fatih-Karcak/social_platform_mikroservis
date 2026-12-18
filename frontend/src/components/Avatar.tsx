const palette = ['bg-indigo-500', 'bg-emerald-500', 'bg-amber-500', 'bg-rose-500', 'bg-sky-500', 'bg-violet-500', 'bg-teal-500']

function hash(s: string): number {
  let h = 0
  for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0
  return Math.abs(h)
}

/** Profil fotoğrafı özelliği eklenene kadar: kullanıcı adından deterministik renkli baş harf avatarı. */
export function Avatar({ name, size = 40 }: { name: string; size?: number }) {
  const initial = (name.trim()[0] ?? '?').toLocaleUpperCase('tr')
  return (
    <span
      aria-hidden
      style={{ width: size, height: size, fontSize: size * 0.42 }}
      className={`inline-flex shrink-0 select-none items-center justify-center rounded-full font-semibold text-white ${palette[hash(name) % palette.length]}`}
    >
      {initial}
    </span>
  )
}
