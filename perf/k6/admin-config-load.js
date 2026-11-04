import http from 'k6/http'
import { check, sleep } from 'k6'

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8080'
const ADMIN_TOKEN = __ENV.ADMIN_TOKEN || ''
const KB_ID = __ENV.KB_ID || '1'

// 管理端配置读取压力：验证 Prompt/KB/模型配置接口在缓存生效时不会打爆 DB。
export const options = {
  scenarios: {
    admin_config: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 2),
      duration: __ENV.DURATION || '20s'
    }
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<1000']
  }
}

const headers = {
  Authorization: `Bearer ${ADMIN_TOKEN}`
}

export default function () {
  const prompts = http.get(`${BASE_URL}/api/admin/prompts`, {
    headers,
    tags: { endpoint: 'admin_prompts' }
  })
  const models = http.get(`${BASE_URL}/api/admin/models/health`, {
    headers,
    tags: { endpoint: 'admin_models_health' }
  })
  const retrieval = http.get(`${BASE_URL}/api/admin/kb/${KB_ID}/retrieval-config`, {
    headers,
    tags: { endpoint: 'admin_kb_retrieval' }
  })

  check(prompts, { 'prompts 200': (res) => res.status === 200 })
  check(models, { 'models 200': (res) => res.status === 200 })
  check(retrieval, { 'retrieval 200': (res) => res.status === 200 })
  sleep(Number(__ENV.THINK_TIME_SECONDS || 1))
}