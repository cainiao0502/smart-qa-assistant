import http from 'k6/http'
import { check, sleep } from 'k6'

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8080'
const API_KEY = __ENV.API_KEY || ''
const MODEL = __ENV.MODEL || 'ragent'

export const options = {
  scenarios: {
    chat: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: [
        { duration: __ENV.RAMP_UP || '20s', target: Number(__ENV.PEAK_VUS || 10) },
        { duration: __ENV.HOLD || '60s', target: Number(__ENV.PEAK_VUS || 10) },
        { duration: __ENV.RAMP_DOWN || '10s', target: 0 }
      ],
      gracefulRampDown: '10s'
    }
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<8000', 'p(99)<15000']
  }
}

export default function () {
  const response = http.post(
    `${BASE_URL}/v1/chat/completions`,
    JSON.stringify({
      model: MODEL,
      messages: [{ role: 'user', content: `load question ${__VU}-${__ITER}` }],
      stream: false,
      ragent: { session_id: `k6-${__VU}` }
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${API_KEY}`
      },
      tags: { endpoint: 'v1_chat_completions' }
    }
  )
  check(response, {
    'status is 200': (res) => res.status === 200,
    'has choices': (res) => Boolean(res.json()?.choices?.length)
  })
  sleep(Number(__ENV.THINK_TIME_SECONDS || 1))
}