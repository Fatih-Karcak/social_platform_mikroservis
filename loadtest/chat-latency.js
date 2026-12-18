// Gerçek zamanlı mesajlaşma: STOMP/WebSocket üzerinden gönderen → alıcı uçtan uca iletim gecikmesi.
// Her VU çifti bir sohbet paylaşır; her VU saniyede ~1 mesaj gönderir ve karşıdan gelenlerin gecikmesini ölçer.
//   k6 run -e BASE_URL=http://localhost:3000 -e PAIRS=25 -e DURATION=60s loadtest/chat-latency.js
import http from 'k6/http'
import { WebSocket } from 'k6/experimental/websockets'
import { Counter, Trend } from 'k6/metrics'
import { authHeaders, BASE, ORIGIN, registerUsers } from './lib.js'

const PAIRS = Number(__ENV.PAIRS || 25)
const DURATION_MS = Number((__ENV.DURATION || '60s').replace('s', '')) * 1000
const latency = new Trend('chat_delivery_latency', true)
const sent = new Counter('chat_messages_sent')
const received = new Counter('chat_messages_received')
const duplicates = new Counter('chat_messages_duplicate')
const outOfOrder = new Counter('chat_messages_out_of_order')
const errorsReceived = new Counter('chat_errors')

export const options = {
  setupTimeout: '10m',
  scenarios: {
    chat: { executor: 'per-vu-iterations', vus: PAIRS * 2, iterations: 1, maxDuration: `${DURATION_MS / 1000 + 60}s` },
  },
  thresholds: {
    chat_delivery_latency: ['p(95)<500', 'p(99)<1000'],
    chat_messages_duplicate: ['count==0'],
    chat_errors: ['count==0'],
    // chat_messages_out_of_order bilgi amaçlıdır: eşzamanlı gönderimlerde yayın sırası seq sırasından
    // sapabilir; istemci seq'e göre sıralar ve boşlukları REST ile tamamlar (bkz. docs/messaging.md).
  },
}

export function setup() {
  const users = registerUsers(PAIRS * 2, 'lc')
  const conversations = []
  for (let i = 0; i < PAIRS; i++) {
    const a = users[2 * i]
    const b = users[2 * i + 1]
    const res = http.post(`${BASE}/api/v1/conversations/direct`, JSON.stringify({ participantId: b.id }), authHeaders(a))
    conversations.push(res.json('id'))
  }
  return { users, conversations }
}

const frame = (command, headers, body = '') =>
  `${command}\n${Object.entries(headers).map(([k, v]) => `${k}:${v}`).join('\n')}\n\n${body}\0`

export default function (data) {
  const me = data.users[__VU - 1]
  const conversationId = data.conversations[Math.floor((__VU - 1) / 2)]
  const scheme = BASE.startsWith('https') ? 'wss' : 'ws'
  const ws = new WebSocket(`${scheme}://${BASE.replace(/^https?:\/\//, '')}/ws/chat`, null, { headers: { Origin: ORIGIN } })
  const seen = new Set()
  let lastSeq = 0
  let counter = 0
  let interval

  ws.onopen = () => {
    ws.send(frame('CONNECT', { 'accept-version': '1.2', host: 'localhost', 'heart-beat': '0,0', Authorization: `Bearer ${me.token}` }))
  }
  ws.onmessage = (e) => {
    const text = String(e.data)
    if (text.startsWith('CONNECTED')) {
      ws.send(frame('SUBSCRIBE', { id: 'm', destination: '/user/queue/messages' }))
      ws.send(frame('SUBSCRIBE', { id: 'e', destination: '/user/queue/errors' }))
      interval = setInterval(() => {
        const body = JSON.stringify({ conversationId, content: `${Date.now()}`, clientMessageId: `${__VU}-${counter++}` })
        ws.send(frame('SEND', { destination: '/app/chat.send', 'content-type': 'application/json' }, body))
        sent.add(1)
      }, 1000)
      setTimeout(() => {
        clearInterval(interval)
        setTimeout(() => ws.close(), 3000) // uçuştaki mesajların gelmesi için
      }, DURATION_MS)
      return
    }
    if (text.startsWith('ERROR')) {
      errorsReceived.add(1)
      return
    }
    if (!text.startsWith('MESSAGE')) return
    const body = text.slice(text.indexOf('\n\n') + 2).replace(/\0$/, '')
    const event = JSON.parse(body)
    if (event.error) {
      errorsReceived.add(1)
      return
    }
    if (event.type !== 'message') return
    const m = event.message
    if (seen.has(m.id)) {
      duplicates.add(1)
      return
    }
    seen.add(m.id)
    if (m.seq <= lastSeq) outOfOrder.add(1)
    lastSeq = Math.max(lastSeq, m.seq)
    if (m.senderId !== me.id) {
      received.add(1)
      latency.add(Date.now() - Number(m.content))
    }
  }
}
