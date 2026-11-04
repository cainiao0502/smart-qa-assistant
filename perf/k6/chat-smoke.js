import http from 'k6/http'
import { check, fail } from 'k6'

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8080'
const API_KEY = __ENV.API_KEY || ''
const MODEL = __ENV.MODEL || 'ragent'

export const options = {
  vus: 1,
  iterations: 1,
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<5000']
  }
}

export default function () {
  if (!API_KEY) {
    fail('API_KEY is required (create one via /api/api-keys)')
  }
  const response = http.post(
    `${BASE_URL}/v1/chat/completions`,
    JSON.stringify({
      model: MODEL,
      messages: [{ role: 'user', content: 'stub smoke: reply with one short sentence' }],
      stream: false
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${API_KEY}`
      },
      tags: { endpoint: 'v1_chat_completions' }
    }
  )
  const body = response.json()
  check(response, {
    'status is 200': (res) => res.status === 200,
    'has assistant content': () => Boolean(body?.choices?.[0]?.message?.content),
    'has usage': () => Boolean(body?.usage)
  })
}