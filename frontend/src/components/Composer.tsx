import { useEffect, useId, useRef, useState } from 'react'
import { useCurrentUser } from '../lib/auth-context'
import { useCreatePost, useUploadMedia } from '../lib/queries'
import { useToast } from '../lib/toast-context'
import { ACCEPTED_IMAGE_TYPES, MAX_UPLOAD_BYTES, POST_MAX } from '../lib/validation'
import { Avatar } from './Avatar'
import { CloseIcon, ImageIcon } from './icons'
import { Button } from './ui'

export function Composer() {
  const me = useCurrentUser()
  const toast = useToast()
  const id = useId()
  const [content, setContent] = useState('')
  const [attachment, setAttachment] = useState<{ file: File; preview: string } | null>(null)
  const file = attachment?.file ?? null
  const preview = attachment?.preview ?? null
  const fileInput = useRef<HTMLInputElement>(null)
  const upload = useUploadMedia()
  const create = useCreatePost()

  // Önizleme için oluşturulan blob URL'si bellek sızıntısı olmasın diye serbest bırakılır
  const previewRef = useRef<string | null>(null)
  const setFile = (f: File | null) => {
    if (previewRef.current) URL.revokeObjectURL(previewRef.current)
    const next = f ? { file: f, preview: URL.createObjectURL(f) } : null
    previewRef.current = next?.preview ?? null
    setAttachment(next)
  }
  useEffect(
    () => () => {
      if (previewRef.current) URL.revokeObjectURL(previewRef.current)
    },
    [],
  )

  const remaining = POST_MAX - content.length
  const busy = upload.isPending || create.isPending
  const canSubmit = content.trim().length > 0 && remaining >= 0 && !busy

  const pickFile = (f: File | undefined) => {
    if (!f) return
    if (!ACCEPTED_IMAGE_TYPES.includes(f.type)) {
      toast.show('Yalnızca JPEG, PNG veya GIF yükleyebilirsiniz', 'error')
      return
    }
    if (f.size > MAX_UPLOAD_BYTES) {
      toast.show('Görsel en fazla 10 MB olabilir', 'error')
      return
    }
    setFile(f)
  }

  const submit = async () => {
    if (!canSubmit) return
    try {
      const media = file ? await upload.mutateAsync(file) : null
      await create.mutateAsync({ content: content.trim(), mediaId: media?.id ?? null })
      setContent('')
      setFile(null)
      if (fileInput.current) fileInput.current.value = ''
      toast.show('Gönderildi', 'success')
    } catch (e) {
      toast.show(e instanceof Error ? e.message : 'Gönderilemedi', 'error')
    }
  }

  return (
    <form
      className="flex gap-3 border-b border-zinc-200 px-4 py-4 dark:border-zinc-800"
      onSubmit={(e) => {
        e.preventDefault()
        void submit()
      }}
    >
      <Avatar name={me.username} />
      <div className="min-w-0 flex-1">
        <label htmlFor={`${id}-content`} className="sr-only">
          Gönderi içeriği
        </label>
        <textarea
          id={`${id}-content`}
          value={content}
          onChange={(e) => setContent(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) void submit()
          }}
          placeholder="Neler oluyor?"
          rows={3}
          maxLength={POST_MAX + 100}
          className="w-full resize-none bg-transparent text-lg outline-none placeholder:text-zinc-400"
        />
        {preview && (
          <div className="relative mt-2 inline-block">
            <img src={preview} alt="Yüklenecek görselin önizlemesi" className="max-h-64 rounded-2xl border border-zinc-200 dark:border-zinc-800" />
            <button
              type="button"
              onClick={() => {
                setFile(null)
                if (fileInput.current) fileInput.current.value = ''
              }}
              className="absolute right-2 top-2 rounded-full bg-black/70 p-1 text-white hover:bg-black"
              aria-label="Görseli kaldır"
            >
              <CloseIcon />
            </button>
          </div>
        )}
        <div className="mt-2 flex items-center justify-between gap-2 border-t border-zinc-100 pt-3 dark:border-zinc-900">
          <div>
            <input
              ref={fileInput}
              type="file"
              accept={ACCEPTED_IMAGE_TYPES.join(',')}
              className="sr-only"
              id={`${id}-file`}
              onChange={(e) => pickFile(e.target.files?.[0])}
            />
            <label
              htmlFor={`${id}-file`}
              className="inline-flex cursor-pointer rounded-full p-2 text-indigo-600 hover:bg-indigo-50 dark:hover:bg-indigo-950"
              title="Görsel ekle"
            >
              <ImageIcon />
              <span className="sr-only">Görsel ekle</span>
            </label>
          </div>
          <div className="flex items-center gap-3">
            <span
              className={`text-xs tabular-nums ${remaining < 0 ? 'text-red-600' : remaining < 100 ? 'text-amber-600' : 'text-zinc-400'}`}
              aria-live="polite"
            >
              {remaining < 200 ? remaining : ''}
            </span>
            <Button type="submit" disabled={!canSubmit} loading={busy}>
              Paylaş
            </Button>
          </div>
        </div>
      </div>
    </form>
  )
}
