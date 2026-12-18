import http from 'k6/http'
import { check, sleep } from 'k6'

export const BASE = __ENV.BASE_URL || 'http://localhost:3000'
export const ORIGIN = __ENV.ORIGIN || BASE
const CSRF = { 'X-Requested-With': 'XMLHttpRequest', 'Content-Type': 'application/json' }

/**
 * Kullanıcıları kaydeder. Gateway auth uçlarını IP başına sınırlar (burst 20, ~0,5 istek/sn):
 * 429 gelirse bekleyip tekrar dener; kurulum süresi bu yüzden kullanıcı sayısıyla doğrusal artar.
 */
export function registerUsers(count, prefix) {
  const run = Date.now().toString(36)
  const users = []
  for (let i = 0; i < count; i++) {
    const username = `${prefix}_${run}_${i}`.slice(0, 30)
    const body = JSON.stringify({ username, email: `${username}@load.test`, password: 'Load-Passw0rd' })
    for (let attempt = 0; attempt < 30; attempt++) {
      const res = http.post(`${BASE}/api/v1/auth/register`, body, { headers: CSRF, tags: { name: 'setup' } })
      if (res.status === 201) {
        const json = res.json()
        users.push({ id: json.user.id, username, token: json.accessToken })
        break
      }
      if (res.status !== 429) throw new Error(`register ${res.status}: ${res.body}`)
      sleep(2)
    }
  }
  if (users.length !== count) throw new Error(`yalnızca ${users.length}/${count} kullanıcı kaydedilebildi`)
  return users
}

export function authHeaders(user) {
  return { headers: { Authorization: `Bearer ${user.token}`, 'Content-Type': 'application/json', 'X-Requested-With': 'XMLHttpRequest' } }
}

export function ok(res, name) {
  return check(res, { [`${name} 2xx`]: (r) => r.status >= 200 && r.status < 300 })
}
