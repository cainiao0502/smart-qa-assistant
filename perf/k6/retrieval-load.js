import http from 'k6/http'
import { check } from 'k6'

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8080'
const ADMIN_TOKEN = __ENV.ADMIN_TOKEN || ''
const KB_ID = __ENV.KB_ID || '1'

// 管理端检索调试接口绕过业务阈值，专门观察检索阶段/通道指标。
export const options = {
  scenarios: {
    retrieval: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 4),
      duration: __ENV.DURATION || '30s'
    }
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<3000']
  }
}

export default function () {
  const response = http.post(
    `${BASE_URL}/api/retrieval/debug/search`,
    JSON.stringify({
      kbId: Number(KB_ID),
      question: `retrieval load ${__ITER}`,
      topK: 8
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${ADMIN_TOKEN}`
      },
      tags: { endpoint: 'retrieval_debug' }
    }
  )
  check(response, {
    'status is 200': (res) => res.status === 200,
    'has chunks array': (res) => Array.isArray(res.json()?.data?.chunks)
  })
}