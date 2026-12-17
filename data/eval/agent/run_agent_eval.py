# -*- coding: utf-8 -*-
"""
Agent 轨迹评估跑分器（L2 轨迹 + L4 成本），CI 与本地共用。

与旧 .workbuddy 版本的差异：
  * 不再 SSH 到生产库取 usage：从 GET /api/chat/runs/{runId} 的 detail.usage 读取；
  * 不再硬编码本地地址与账号：全部走环境变量 / 命令行参数；
  * 增加 exact / subset / superset 轨迹模式与 answerKeywords / maxSteps 断言；
  * 输出平均步数、平均 token、P95 延迟，并可按 AGENT_EVAL_MIN_ACCURACY 失败退出。

用法：
  python run_agent_eval.py --base-url http://127.0.0.1:8080 \
      --username agent-eval --password agent-eval-pass \
      --eval-set agent-eval-set-ci.json --output agent-eval-report.json
环境变量等价：AGENT_EVAL_BASE_URL / AGENT_EVAL_USERNAME / AGENT_EVAL_PASSWORD /
             AGENT_EVAL_SET_PATH / AGENT_EVAL_OUTPUT / AGENT_EVAL_MIN_ACCURACY
"""

import argparse
import json
import math
import os
import sys
import time
import urllib.error
import urllib.request

DEFAULT_BASE = os.environ.get("AGENT_EVAL_BASE_URL", "http://127.0.0.1:8080")
DEFAULT_USER = os.environ.get("AGENT_EVAL_USERNAME", "agent-eval")
DEFAULT_PASSWORD = os.environ.get("AGENT_EVAL_PASSWORD", "")
DEFAULT_SET = os.environ.get("AGENT_EVAL_SET_PATH", "agent-eval-set-ci.json")
DEFAULT_OUTPUT = os.environ.get("AGENT_EVAL_OUTPUT", "agent-eval-report.json")


def call(base, method, path, token=None, body=None, timeout=600):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as ex:
        detail = ex.read().decode("utf-8", errors="replace")
        raise RuntimeError("HTTP %s %s -> %s: %s" % (method, path, ex.code, detail[:500])) from ex


def login(base, username, password):
    payload = call(base, "POST", "/api/auth/login", body={"username": username, "password": password})
    data = payload.get("data") or {}
    token = data.get("token")
    if not token:
        raise RuntimeError("login failed: %s" % payload)
    return token


def tool_names(steps):
    return [s.get("toolName") for s in steps
            if s.get("stepType") == "tool_call" and s.get("toolName")]


def tool_statuses(steps):
    return [(s.get("toolName"), s.get("status")) for s in steps
            if s.get("stepType") == "tool_call" and s.get("toolName")]


def is_subsequence(expected, actual):
    it = iter(actual)
    return all(any(x == y for y in it) for x in expected)


def judge(expect, steps, answer):
    names = tool_names(steps)
    mode = expect.get("mode", "must_include")
    wanted = expect.get("tools") or []

    if mode == "must_include" or mode == "superset":
        missing = [t for t in wanted if t not in names]
        if missing:
            return False, "缺少工具 %s（实际轨迹=%s）" % (missing, names)

    elif mode == "must_exclude":
        leaked = [t for t in wanted if t in names]
        if leaked:
            return False, "不应出现却出现了 %s（轨迹=%s）" % (leaked, names)

    elif mode == "expect_skipped":
        calls = tool_statuses(steps)
        for t in wanted:
            statuses = [status for name, status in calls if name == t]
            if not statuses:
                return False, "未调用 %s（轨迹=%s）" % (t, names)
            if "SKIPPED" not in statuses:
                return False, "%s 被执行了（status=%s），预期应被守卫拦截" % (t, statuses)

    elif mode == "exact":
        if names != wanted:
            return False, "轨迹顺序不匹配：期望 %s，实际 %s" % (wanted, names)

    elif mode == "subset":
        if not is_subsequence(wanted, names):
            return False, "轨迹不是期望的有序子序列：期望 %s，实际 %s" % (wanted, names)

    else:
        return False, "未知判定模式 %s" % mode

    keywords = expect.get("answerKeywords") or []
    missing_keywords = [k for k in keywords if k not in answer]
    if missing_keywords:
        return False, "回答缺少关键词 %s" % missing_keywords

    max_steps = expect.get("maxSteps")
    if max_steps is not None and len(steps) > max_steps:
        return False, "步数 %d 超过上限 %d" % (len(steps), max_steps)

    return True, "通过（轨迹=%s）" % names


def p95(values):
    if not values:
        return 0
    ordered = sorted(values)
    index = max(0, math.ceil(0.95 * len(ordered)) - 1)
    return ordered[index]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default=DEFAULT_BASE)
    parser.add_argument("--username", default=DEFAULT_USER)
    parser.add_argument("--password", default=DEFAULT_PASSWORD)
    parser.add_argument("--eval-set", default=DEFAULT_SET)
    parser.add_argument("--kb-id", type=int,
                        default=int(os.environ["AGENT_EVAL_KB_ID"]) if os.environ.get("AGENT_EVAL_KB_ID") else None,
                        help="覆盖评估集里所有非空 kbId 的目标知识库 ID")
    parser.add_argument("--output", default=DEFAULT_OUTPUT)
    parser.add_argument("--min-accuracy", type=float,
                        default=float(os.environ.get("AGENT_EVAL_MIN_ACCURACY", "0")))
    args = parser.parse_args()

    if not args.password:
        print("ERROR: password is empty (set --password or AGENT_EVAL_PASSWORD)", file=sys.stderr)
        return 2

    eval_set = json.load(open(args.eval_set, encoding="utf-8"))
    token = login(args.base_url, args.username, args.password)
    results = []

    for case in eval_set["cases"]:
        cid, name = case["id"], case["name"]
        case_kb_id = args.kb_id if (args.kb_id is not None and case.get("kbId") is not None) else case.get("kbId")
        session = "agent-eval-%s-%d" % (cid.lower(), int(time.time() * 1000))
        start = time.time()
        print("[%s] %s ..." % (cid, name), flush=True)
        try:
            payload = call(args.base_url, "POST", "/api/chat", token=token, body={
                "question": case["question"],
                "sessionId": session,
                "kbId": case_kb_id,
                "agentEnabled": True,
            })
            data = payload.get("data") or {}
            run_id = data.get("runId")
            answer = data.get("answer") or data.get("finalAnswer") or ""
            steps = []
            usage = data.get("usage")
            if run_id:
                detail = call(args.base_url, "GET", "/api/chat/runs/%s" % run_id, token=token).get("data") or {}
                steps = detail.get("steps") or []
                usage = detail.get("usage") or usage
            wall_ms = int((time.time() - start) * 1000)
            passed, reason = judge(case["expect"], steps, answer)

            if case["expect"].get("recoverAfterFailure"):
                failed = [s for s in steps if s.get("status") == "FAILED"]
                if not failed or not answer.strip():
                    passed = False
                    reason += "；恢复断言未通过（failed=%d, answerChars=%d）" % (len(failed), len(answer))

            results.append({
                "id": cid, "name": name, "passed": passed, "reason": reason,
                "toolCalls": ["%s(%s)" % (n, s) for n, s in tool_statuses(steps)],
                "steps": len(steps), "answerChars": len(answer),
                "wallMs": wall_ms, "sessionId": session,
                "usage": usage,
            })
            print("   %s —— %s（%d 步, %.1fs）" % ("PASS" if passed else "FAIL", reason,
                                                 len(steps), wall_ms / 1000))
        except Exception as ex:
            results.append({"id": cid, "name": name, "passed": False,
                            "reason": "请求异常：%s" % ex, "toolCalls": [],
                            "steps": 0, "answerChars": 0, "wallMs": 0,
                            "sessionId": session, "usage": None})
            print("   FAIL —— %s" % ex, file=sys.stderr)

    passed_count = sum(1 for r in results if r["passed"])
    total = len(results)
    accuracy = round(passed_count / total, 3) if total else 0.0
    wall_values = [r["wallMs"] for r in results if r["wallMs"] > 0]
    input_tokens = [((r.get("usage") or {}).get("inputTokens") or 0) for r in results]
    output_tokens = [((r.get("usage") or {}).get("outputTokens") or 0) for r in results]
    report = {
        "evalSet": "%s v%s" % (os.path.basename(args.eval_set), eval_set.get("version", "?")),
        "ranAt": time.strftime("%Y-%m-%d %H:%M:%S"),
        "total": total,
        "passed": passed_count,
        "toolChoiceAccuracy": accuracy,
        "avgSteps": round(sum(r["steps"] for r in results) / total, 2) if total else 0,
        "avgInputTokens": round(sum(input_tokens) / total, 1) if total else 0,
        "avgOutputTokens": round(sum(output_tokens) / total, 1) if total else 0,
        "avgWallMs": round(sum(wall_values) / len(wall_values), 1) if wall_values else 0,
        "p95WallMs": p95(wall_values),
        "results": results,
    }
    json.dump(report, open(args.output, "w", encoding="utf-8"), ensure_ascii=False, indent=2)

    print("\n===== Agent 轨迹评估 =====")
    print("通过：%d/%d（%.1f%%） | 平均步数=%.2f | 平均输入 token=%.0f | P95=%.0fms"
          % (passed_count, total, accuracy * 100, report["avgSteps"],
             report["avgInputTokens"], report["p95WallMs"]))
    for r in results:
        u = r.get("usage") or {}
        print("%-4s %-4s %-14s steps=%-2d wall=%-6dms in=%-6s out=%-5s %s"
              % (r["id"], "PASS" if r["passed"] else "FAIL", r["name"], r["steps"],
                 r["wallMs"], u.get("inputTokens", "?"), u.get("outputTokens", "?"),
                 r["reason"][:70]))

    if args.min_accuracy > 0 and accuracy < args.min_accuracy:
        print("FAILED: toolChoiceAccuracy %.3f < %.3f" % (accuracy, args.min_accuracy), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())