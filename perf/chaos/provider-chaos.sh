#!/usr/bin/env bash
# 供应商故障注入：只操作本地 stub，不会影响真实供应商。
# 用法：BASE_URL=http://127.0.0.1:8080 API_KEY=sk-rag-... STUB_URL=http://127.0.0.1:19090 ./provider-chaos.sh
set -euo pipefail

BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
STUB_URL="${STUB_URL:-http://127.0.0.1:19090}"
API_KEY="${API_KEY:?API_KEY is required}"
MODEL="${MODEL:-ragent}"

control() {
  curl -s -X POST "$STUB_URL/control" -H 'Content-Type: application/json' -d "$1" >/dev/null
}

chat() {
  curl -s -o /tmp/ragent-chaos-response.txt -w '%{http_code}' \
    -X POST "$BASE_URL/v1/chat/completions" \
    -H "Authorization: Bearer $API_KEY" \
    -H 'Content-Type: application/json' \
    -d "{\"model\":\"$MODEL\",\"messages\":[{\"role\":\"user\",\"content\":\"chaos probe\"}],\"stream\":false}"
}

for mode in ok 429 500 timeout reset; do
  control "{\"mode\":\"$mode\",\"failEvery\":0,\"latencyMs\":20}"
  status="$(chat || true)"
  echo "mode=$mode http_status=$status body=$(head -c 180 /tmp/ragent-chaos-response.txt)"
  sleep 0.2
done

control '{"mode":"ok","failEvery":0,"latencyMs":20}'
echo "chaos probe finished"