#!/usr/bin/env python3
"""为 Agent 轨迹评估自动准备知识库并开启 Agent/Skill 功能开关。

用法（CI 或本地）：
  python prepare_agent_kb.py \
      --base-url http://127.0.0.1:8080 \
      --admin-username eval-admin --admin-password eval-admin-pass \
      --share-username agent-eval
"""

from __future__ import annotations

import argparse
import json
import mimetypes
import pathlib
import sys
import time
import urllib.error
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parents[2]
DOCS_DIR = ROOT / "kb-cloudnexus" / "documents"
SEED_DOCS = [
    "A02-四大版本功能对比矩阵.md",
    "B01-云枢智联官方价格册-2026版.pdf",
    "E02-关于NexusBox硬件质保条款的二次补充修正.pdf",
]


def call_json(base: str, method: str, path: str, token: str | None = None, body: dict | None = None) -> dict:
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as ex:
        detail = ex.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {method} {path} -> {ex.code}: {detail[:500]}") from ex


def upload_file(base: str, kb_id: int, file_path: pathlib.Path, token: str) -> dict:
    boundary = "----CloudNexusBoundary" + uuid.uuid4().hex
    ctype = mimetypes.guess_type(file_path.name)[0] or "application/octet-stream"
    file_bytes = file_path.read_bytes()
    parts = [
        f"--{boundary}\r\n".encode("utf-8"),
        f'Content-Disposition: form-data; name="file"; filename="{file_path.name}"\r\n'.encode("utf-8"),
        f"Content-Type: {ctype}\r\n\r\n".encode("utf-8"),
        file_bytes,
        f"\r\n--{boundary}--\r\n".encode("utf-8"),
    ]
    body = b"".join(parts)
    headers = {
        "Authorization": f"Bearer {token}",
        "Content-Type": f"multipart/form-data; boundary={boundary}",
    }
    req = urllib.request.Request(f"{base}/api/kb/{kb_id}/documents/upload", data=body, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as ex:
        detail = ex.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"Upload {file_path.name} failed -> {ex.code}: {detail[:500]}") from ex


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--admin-username", required=True)
    parser.add_argument("--admin-password", required=True)
    parser.add_argument("--share-username", default="agent-eval")
    parser.add_argument("--kb-name", default="CloudNexus Agent Eval KB")
    parser.add_argument("--timeout-seconds", type=int, default=180)
    args = parser.parse_args()

    login_resp = call_json(
        args.base_url,
        "POST",
        "/api/auth/login",
        body={"username": args.admin_username, "password": args.admin_password},
    )
    token = (login_resp.get("data") or {}).get("token")
    if not token:
        raise RuntimeError(f"admin login failed: {login_resp}")

    # 开启 Agent 与 Skill 功能开关（V12 默认关闭）
    call_json(
        args.base_url,
        "PUT",
        "/api/admin/features",
        token=token,
        body={"agentEnabled": True, "skillsEnabled": True, "mcpEnabled": False},
    )

    kb_resp = call_json(
        args.base_url,
        "POST",
        "/api/kb",
        token=token,
        body={"name": args.kb_name, "description": "CloudNexus Agent 轨迹评估知识库"},
    )
    kb_id = (kb_resp.get("data") or {}).get("id")
    if not kb_id:
        raise RuntimeError(f"create kb failed: {kb_resp}")

    call_json(
        args.base_url,
        "PUT",
        f"/api/kb/{kb_id}/visibility",
        token=token,
        body={"userRetrievable": True},
    )
    if args.share_username:
        call_json(
            args.base_url,
            "POST",
            f"/api/kb/{kb_id}/members",
            token=token,
            body={"username": args.share_username, "role": "VIEWER"},
        )

    for doc_name in SEED_DOCS:
        doc_path = DOCS_DIR / doc_name
        if not doc_path.is_file():
            raise FileNotFoundError(f"Missing seed document: {doc_path}")
        upload_file(args.base_url, kb_id, doc_path, token)

    deadline = time.time() + args.timeout_seconds
    while time.time() < deadline:
        docs_resp = call_json(args.base_url, "GET", f"/api/kb/{kb_id}/documents", token=token)
        docs = docs_resp.get("data") or []
        statuses = {d.get("name"): d.get("status") for d in docs}
        if len(docs) == len(SEED_DOCS) and all(st == "INDEXED" for st in statuses.values()):
            print(kb_id)
            return 0
        failed = {name: st for name, st in statuses.items() if st == "FAILED"}
        if failed:
            raise RuntimeError(f"Document indexing failed: {failed}")
        time.sleep(2)

    raise TimeoutError(f"Timed out waiting for documents in kbId={kb_id} to reach INDEXED")


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
