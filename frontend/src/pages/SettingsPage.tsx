import { useState } from 'react'
import { Button, CenteredSpinner, Field, PageHeader, inputClass } from '../components/ui'
import { useAuth } from '../lib/auth-context'
import { useMe, useUpdateProfile } from '../lib/queries'
import { useToast } from '../lib/toast-context'
import type { UserProfile } from '../lib/types'

function ProfileForm({ profile }: { profile: UserProfile }) {
  const { updateUser } = useAuth()
  const toast = useToast()
  const update = useUpdateProfile()
  const [displayName, setDisplayName] = useState(profile.displayName ?? '')
  const [bio, setBio] = useState(profile.bio ?? '')

  return (
    <form
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault()
        update.mutate(
          { displayName: displayName.trim(), bio: bio.trim() },
          {
            onSuccess: (p) => {
              updateUser({ id: p.id, username: p.username, displayName: p.displayName })
              toast.show('Profil güncellendi', 'success')
            },
            onError: (err) => toast.show(err.message, 'error'),
          },
        )
      }}
    >
      <Field label="Görünen ad" htmlFor="displayName">
        <input id="displayName" className={inputClass} value={displayName} maxLength={50} required onChange={(e) => setDisplayName(e.target.value)} />
      </Field>
      <Field label="Hakkında" htmlFor="bio" hint={`${bio.length}/160`}>
        <textarea id="bio" className={`${inputClass} resize-none`} rows={3} value={bio} maxLength={160} onChange={(e) => setBio(e.target.value)} />
      </Field>
      <Button type="submit" loading={update.isPending} disabled={!displayName.trim()} className="self-start">
        Kaydet
      </Button>
    </form>
  )
}

export function SettingsPage() {
  const me = useMe()
  const { logout, logoutAll } = useAuth()

  return (
    <>
      <PageHeader title="Ayarlar" />
      <div className="flex flex-col gap-10 px-4 py-6">
        <section>
          <h2 className="mb-4 font-bold">Profil</h2>
          {me.data ? <ProfileForm profile={me.data} /> : <CenteredSpinner />}
        </section>
        <section>
          <h2 className="mb-2 font-bold">Oturum güvenliği</h2>
          <p className="mb-4 text-sm text-zinc-500">
            Şüpheli bir etkinlik fark ettiysen tüm cihazlardaki oturumlarını tek seferde kapatabilirsin.
          </p>
          <div className="flex flex-wrap gap-3">
            <Button variant="secondary" onClick={() => void logout()}>Çıkış yap</Button>
            <Button variant="danger" onClick={() => window.confirm('Tüm cihazlardan çıkış yapılsın mı?') && void logoutAll()}>
              Tüm cihazlardan çıkış yap
            </Button>
          </div>
        </section>
      </div>
    </>
  )
}
