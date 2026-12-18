// Karışık HTTP yükü: akış okuma (çoğunluk), gönderi açma, beğeni ve gönderi oluşturma.
//   k6 run -e BASE_URL=http://localhost:3000 -e VUS=40 -e DURATION=60s loadtest/http-mixed.js
import http from 'k6/http'
import { sleep } from 'k6'
import { Rate } from 'k6/metrics'
import { authHeaders, BASE, ok, registerUsers } from './lib.js'

const VUS = Number(__ENV.VUS || 40)
const errors = new Rate('app_errors')

export const options = {
  setupTimeout: '10m',
  scenarios: {
    mixed: { executor: 'constant-vus', vus: VUS, duration: __ENV.DURATION || '60s' },
  },
  thresholds: {
    'http_req_duration{name:timeline}': ['p(95)<500'],
    'http_req_duration{name:post}': ['p(95)<300'],
    'http_req_duration{name:like}': ['p(95)<500'],
    'http_req_duration{name:create}': ['p(95)<800'],
    app_errors: ['rate<0.01'],
  },
}

export function setup() {
  const users = registerUsers(VUS, 'lh')
  // Başlangıç içeriği: her kullanıcı bir gönderi
  const postIds = users.map((u, i) => {
    const res = http.post(`${BASE}/api/v1/posts`, JSON.stringify({ content: `yük testi gönderisi ${i}` }), authHeaders(u))
    return res.json('id')
  })
  return { users, postIds }
}

export default function (data) {
  const user = data.users[(__VU - 1) % data.users.length]
  const params = (name) => ({ ...authHeaders(user), tags: { name } })
  const roll = Math.random()

  let res = http.get(`${BASE}/api/v1/posts?timeline=ALL&limit=20`, params('timeline'))
  errors.add(!ok(res, 'timeline'))

  const postId = data.postIds[Math.floor(Math.random() * data.postIds.length)]
  if (roll < 0.5) {
    res = http.get(`${BASE}/api/v1/posts/${postId}`, params('post'))
    errors.add(!ok(res, 'post'))
  } else if (roll < 0.8) {
    res = http.put(`${BASE}/api/v1/posts/${postId}/like`, null, params('like'))
    errors.add(!ok(res, 'like'))
  } else {
    res = http.post(`${BASE}/api/v1/posts`, JSON.stringify({ content: `vu ${__VU} iter ${__ITER}` }), params('create'))
    errors.add(!ok(res, 'create'))
  }
  sleep(0.5 + Math.random())
}
