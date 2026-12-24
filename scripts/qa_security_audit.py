#!/usr/bin/env python3
"""
Automated QA, RBAC Isolation, Security Hardening & Performance Verification Suite
for 残剑多智能体安全检测平台 Security Platform (http://127.0.0.1:18080).
Strictly defensive validation of authentication, multi-tenant isolation, input validation,
and remote client-agent gateway protections.
"""
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import statistics
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

PROJECT_ROOT = Path(__file__).resolve().parents[1]
BASE = os.environ.get("CANJIAN_QA_URL", "http://127.0.0.1:18085").rstrip("/")
ADMIN_USER = os.environ.get("CANJIAN_ADMIN_USER", "admin")
ADMIN_PASS = os.environ.get("CANJIAN_ADMIN_PASS", "")
QA_USER_A = os.environ.get("CANJIAN_QA_USER_A", "qa_a_" + secrets.token_hex(6)).strip().lower()
QA_USER_B = os.environ.get("CANJIAN_QA_USER_B", "qa_b_" + secrets.token_hex(6)).strip().lower()
QA_USER_A_PASS = os.environ.get("CANJIAN_QA_USER_A_PASS", "Qa9!" + secrets.token_urlsafe(24))
QA_USER_B_PASS = os.environ.get("CANJIAN_QA_USER_B_PASS", "Qb9!" + secrets.token_urlsafe(24))
QA_USERNAME_PATTERN = re.compile(r"^[a-z0-9_.-]{3,40}$")
LOCK_PASS = "Ql9!" + secrets.token_urlsafe(24)
LOCK_NEW_PASS = "Qn9!" + secrets.token_urlsafe(24)

RESULTS = []


def record(category: str, name: str, passed: bool, detail: str = ""):
    RESULTS.append({"category": category, "name": name, "passed": passed, "detail": detail})
    tag = "PASS" if passed else "FAIL"
    print(f"[{tag}] [{category}] {name}" + (f" -> {detail}" if detail else ""))


def http_req(method: str, path: str, token: str = None, body=None, headers: dict = None, timeout: int = 20):
    url = f"{BASE}{path}"
    hdrs = {"Accept": "application/json"}
    if headers:
        hdrs.update(headers)
    if token:
        hdrs["Authorization"] = f"Bearer {token}"
    data = None
    if body is not None:
        if isinstance(body, (dict, list)):
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            hdrs.setdefault("Content-Type", "application/json; charset=utf-8")
        elif isinstance(body, str):
            data = body.encode("utf-8")
            hdrs.setdefault("Content-Type", "application/json; charset=utf-8")
        else:
            data = body
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            ms = round((time.perf_counter() - t0) * 1000, 2)
            try:
                parsed = json.loads(raw)
            except Exception:
                parsed = raw
            return resp.status, parsed, dict(resp.headers), ms
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace") if e.fp else ""
        ms = round((time.perf_counter() - t0) * 1000, 2)
        try:
            parsed = json.loads(raw)
        except Exception:
            parsed = raw
        return e.code, parsed, dict(e.headers) if e.headers else {}, ms


def login(username: str, password: str):
    code, body, _, _ = http_req("POST", "/api/auth/login", body={"username": username, "password": password})
    return code, body


def reproduction_packet(url: str, payload: str = "id=1002&baseline=1001") -> dict:
    parsed = urllib.parse.urlparse(url)
    path = parsed.path or "/"
    host = parsed.netloc or "target.example.local"
    return {
        "verificationPayload": f"参数位置: path/query；真实脱敏 Payload: {payload}；基线值: id=1001；保持原始编码与转义。",
        "reproductionPrerequisites": "临时核验账号A、预置账号B对象1002、隔离复测环境、授权时间窗有效且对象状态已记录。",
        "reproductionSteps": (
            "1. 核对 scope.json 目标、时间窗与允许动作并登录临时核验账号A。\n"
            "2. 请求账号A自己的对象1001，保存状态码、长度和关键字段作为基线。\n"
            f"3. 将对象替换为核验值并请求 {path}，保存完整脱敏请求与响应。\n"
            "4. 连续重复三次，对比状态码、响应长度、ownerId与对象字段。\n"
            "5. 删除临时核验对象、注销会话并再次执行基线请求确认状态恢复。"
        ),
        "requestSnapshot": f"GET {path}?id=1002 HTTP/1.1\nHost: {host}\nAuthorization: Bearer <REDACTED_TOKEN>\nAccept: application/json",
        "responseSnapshot": "HTTP/1.1 200 OK\nContent-Type: application/json\nContent-Length: 128\n\n{\"id\":1002,\"ownerId\":\"user-b\",\"sensitive\":\"<REDACTED>\"}",
        "expectedResult": "服务端应拒绝访问并返回 403 或 404，不得返回其他账号的对象字段或改变对象状态。",
        "observedResult": "连续三次返回 200，ownerId 均为 user-b，响应长度稳定为 128 字节且包含对象字段。",
        "cleanupSteps": "删除本次临时核验对象，注销临时会话并撤销令牌；重新执行基线请求确认对象状态恢复且令牌失效。",
        "reproductionCurl": f"curl -i -H \"Authorization: Bearer ${{AUTH_TOKEN_HANDLE}}\" \"{url}?id=1002\"",
        "verificationStatus": "RECORDED",
    }


def sign_node_headers(node_id: str, secret: str, method: str, path: str, raw_body: str, ts: int = None, nonce: str = None):
    ts_val = int(time.time()) if ts is None else ts
    nonce_val = nonce or f"qa-{ts_val}-{os.urandom(6).hex()}"
    body_hash = hashlib.sha256(raw_body.encode("utf-8")).hexdigest()
    canonical = f"{method.upper()}\n{path}\n{ts_val}\n{nonce_val}\n{body_hash}"
    sig = hmac.new(secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()
    return {
        "Content-Type": "application/json; charset=utf-8",
        "X-Node-Id": node_id,
        "X-Node-Timestamp": str(ts_val),
        "X-Node-Nonce": nonce_val,
        "X-Node-Signature": sig,
    }


def main():
    if os.environ.get("CANJIAN_QA_CONFIRM") != "I_UNDERSTAND_MUTATING_QA":
        raise SystemExit(
            "Refusing the mutating QA suite without "
            "CANJIAN_QA_CONFIRM=I_UNDERSTAND_MUTATING_QA"
        )
    if not ADMIN_PASS:
        raise SystemExit("CANJIAN_ADMIN_PASS is required; no default administrator password is assumed")
    if not QA_USERNAME_PATTERN.fullmatch(QA_USER_A) or not QA_USERNAME_PATTERN.fullmatch(QA_USER_B):
        raise SystemExit("QA account names must match ^[a-z0-9_.-]{3,40}$")
    if QA_USER_A == QA_USER_B or "admin" in {QA_USER_A, QA_USER_B}:
        raise SystemExit("QA account names must be distinct and must not be admin")
    print(f"=== 残剑多智能体安全检测平台 Platform QA & Security Verification ({BASE}) ===\n")

    # ---------------- 1. Unauthenticated Endpoint Checks ----------------
    code, st_body, st_hdrs, _ = http_req("GET", "/api/auth/status")
    record("AUTH_PUBLIC", "GET /api/auth/status returns loginRequired=true",
           code == 200 and isinstance(st_body, dict) and st_body.get("loginRequired") is True,
           f"HTTP {code}, version={st_body.get('version') if isinstance(st_body, dict) else st_body}")

    # Security headers check
    hdr_lower = {k.lower(): v for k, v in st_hdrs.items()}
    has_headers = (
        hdr_lower.get("x-content-type-options") == "nosniff"
        and hdr_lower.get("x-frame-options") == "DENY"
        and "no-store" in hdr_lower.get("cache-control", "")
    )
    record("HEADERS", "Security response headers present (nosniff, DENY, no-store)", has_headers,
           f"XCTO={hdr_lower.get('x-content-type-options')}, XFO={hdr_lower.get('x-frame-options')}")

    # Blocked internal consoles
    for blocked in ["/h2-console", "/h2-console/login.do", "/actuator/health"]:
        c, _, _, _ = http_req("GET", blocked)
        record("AUTH_UNAUTH", f"Disabled endpoint {blocked} blocked", c in (401, 403, 404), f"HTTP {c}")

    protected_gets = [
        "/api/dashboard/overview",
        "/api/dashboard/health",
        "/api/dashboard/geo-presets",
        "/api/dashboard/stream",
        "/api/runs",
        "/api/findings",
        "/api/findings/url-summary",
        "/api/findings/export",
        "/api/skill/summary",
        "/api/skill/agents",
        "/api/skill/toolchain-profiles",
        "/api/skill/gate-manifest",
        "/api/settings/summary",
        "/api/settings/models",
        "/api/settings/proxies",
        "/api/settings/mcp",
        "/api/system/metrics",
        "/api/auth/me",
        "/api/auth/users",
        "/api/verifier/history",
        "/api/verifier/scripts",
        "/api/agent-nodes/admin/nodes",
        "/api/agent-nodes/admin/tasks",
        "/api/agent-nodes/admin/audit-logs",
        "/api/runs/1/continuity/status",
    ]
    unauth_fails = []
    for p in protected_gets:
        c, _, _, _ = http_req("GET", p)
        if c != 401:
            unauth_fails.append(f"{p} -> HTTP {c}")
    record("AUTH_UNAUTH", f"All {len(protected_gets)} GET endpoints require login (401)",
           len(unauth_fails) == 0, "All 401" if not unauth_fails else "; ".join(unauth_fails))

    # Unauth POST/DELETE checks
    unauth_writes = [
        ("POST", "/api/runs", {"name": "unauth", "targetUrl": "https://example.local"}),
        ("POST", "/api/findings", {"runId": 1, "title": "unauth"}),
        ("POST", "/api/settings/mcp", {"name": "x", "code": "x", "transportType": "SSE", "endpointOrCommand": "http://127.0.0.1:9999"}),
        ("POST", "/api/auth/users", {"username": "unauth_u", "password": "Password123!"}),
        ("POST", "/api/agent-nodes/admin/nodes", {"name": "unauth_n", "osType": "LINUX"}),
    ]
    unauth_w_fails = []
    for m, p, b in unauth_writes:
        c, _, _, _ = http_req(m, p, body=b)
        if c != 401:
            unauth_w_fails.append(f"{m} {p} -> HTTP {c}")
    record("AUTH_UNAUTH", f"All {len(unauth_writes)} unauthenticated write endpoints return 401",
           len(unauth_w_fails) == 0, "All 401" if not unauth_w_fails else "; ".join(unauth_w_fails))

    # ---------------- 2. Admin Login & Dual Standard Users Setup ----------------
    code, admin_login = login(ADMIN_USER, ADMIN_PASS)
    if code != 200 or not isinstance(admin_login, dict) or not admin_login.get("token"):
        record("AUTH_LOGIN", "Admin login succeeded", False, f"HTTP {code}: {admin_login}")
        sys.exit(1)
    admin_tok = admin_login["token"]
    record("AUTH_LOGIN", "Admin login succeeded", True, f"user={admin_login['user']['username']} role={admin_login['user']['role']}")

    # Ensure two uniquely named temporary QA users exist cleanly.
    _, existing_users, _, _ = http_req("GET", "/api/auth/users", token=admin_tok)
    existing_map = {u["username"]: u["id"] for u in existing_users} if isinstance(existing_users, list) else {}

    def ensure_user(uname: str, dname: str, pwd: str):
        if uname in existing_map:
            http_req("PATCH", f"/api/auth/users/{existing_map[uname]}", token=admin_tok,
                     body={"enabled": True, "unlock": True, "newPassword": pwd, "role": "USER"})
            return existing_map[uname]
        c, u, _, _ = http_req("POST", "/api/auth/users", token=admin_tok,
                              body={"username": uname, "displayName": dname, "password": pwd, "role": "USER"})
        if c != 200:
            raise RuntimeError(f"Failed creating {uname}: HTTP {c} {u}")
        return u["id"]

    uid_a = ensure_user(QA_USER_A, "临时核验用户 A", QA_USER_A_PASS)
    uid_b = ensure_user(QA_USER_B, "临时核验用户 B", QA_USER_B_PASS)

    c_a, login_a = login(QA_USER_A, QA_USER_A_PASS)
    c_b, login_b = login(QA_USER_B, QA_USER_B_PASS)
    record("DUAL_USER", "Both temporary QA users logged in",
           c_a == 200 and c_b == 200, f"user_a={c_a}, user_b={c_b}")
    tok_a = login_a["token"]
    tok_b = login_b["token"]

    # ---------------- 3. Horizontal IDOR & Vertical RBAC Audit ----------------
    # User A creates a run, a finding, and ledger cells
    c, run_a, _, _ = http_req("POST", "/api/runs", token=tok_a, body={
        "name": "UserA-隔离验证任务",
        "targetUrl": "https://user-a.example.local",
        "targetIp": "10.20.1.10",
        "regionKey": "CN-SH",
        "selectedAgentIds": [1, 2, 3, 4],
        "executionMode": "MANUAL"
    })
    record("FUNCTIONAL", "Standard user_a can create own run", c == 200 and isinstance(run_a, dict) and "id" in run_a,
           f"HTTP {c}, runId={run_a.get('id') if isinstance(run_a, dict) else run_a}")
    run_a_id = run_a["id"]

    c_red_bad, red_bad, _, _ = http_req("POST", "/api/runs", token=tok_a, body={
        "name": "缺少确认的授权红队任务",
        "targetUrl": "https://red-a.example.local",
        "authorizationRef": "AUTH-RED-A",
        "authorizedScope": "https://red-a.example.local",
        "engagementMode": "AUTHORIZED_RED_TEAM",
        "executionMode": "OBJECTIVE_DRIVEN",
        "objectiveTitle": "完成授权红队验证目标与证据闭环",
        "objectiveCriteria": "完成范围核对、真实证据留存、独立 QA 和交付门禁验证后才允许目标达成。",
        "selectedAgentIds": [1, 2, 3]
    })
    record("RED_TEAM_MODE", "Authorized red-team mode rejects missing explicit authorization confirmation",
           c_red_bad == 400, f"HTTP {c_red_bad}, error={red_bad.get('error') if isinstance(red_bad, dict) else red_bad}")

    c_red, red_run, _, _ = http_req("POST", "/api/runs", token=tok_a, body={
        "name": "UserA-授权红队目标验证任务",
        "targetUrl": "https://red-a.example.local",
        "authorizationRef": "AUTH-RED-A-20261222",
        "authorizedScope": "https://red-a.example.local",
        "authorizationConfirmed": True,
        "engagementMode": "AUTHORIZED_RED_TEAM",
        "executionMode": "OBJECTIVE_DRIVEN",
        "objectiveTitle": "在书面授权范围内完成目标系统关键风险路径验证与可复验闭环",
        "objectiveCriteria": "1. 仅在授权目标和时间窗内执行；2. 每项问题保存完整脱敏复现包；3. Agent 产物、独立 QA 与交付门禁通过后才可达成。",
        "selectedAgentIds": [1, 2, 3]
    })
    red_run_id = red_run.get("id") if isinstance(red_run, dict) else None
    record("RED_TEAM_MODE", "Authorized red-team mode accepts explicit scope, confirmation and objective",
           c_red == 200 and red_run_id is not None and red_run.get("engagementMode") == "AUTHORIZED_RED_TEAM",
           f"HTTP {c_red}, runId={red_run_id}")
    if red_run_id:
        c_lock, lock_body, _, _ = http_req("PUT", f"/api/runs/{red_run_id}/control-plane/gate-policy", token=tok_a,
            body={"rules": {"reproductionPacketRequired": False}})
        record("GATE_POLICY", "Protected reproduction gate cannot be disabled", c_lock == 400,
               f"HTTP {c_lock}, error={lock_body.get('error') if isinstance(lock_body, dict) else lock_body}")
        c_gate, gate_body, _, _ = http_req("PUT", f"/api/runs/{red_run_id}/control-plane/gate-policy", token=tok_a,
            body={"strategy": "BALANCED", "rules": {"c2InteractiveEnabled": True, "shellInteractiveEnabled": True},
                  "allowedC2Commands": ["PING", "HOST_SUMMARY", "SLEEP", "EXIT"],
                  "c2CallbackLimit": 10, "c2ByteLimit": 1048576,
                  "shellMaxTimeoutSeconds": 120, "shellMaxOutputBytes": 65536})
        record("GATE_POLICY", "Run owner can adjust allowed policy while protected gates remain locked",
               c_gate == 200 and gate_body.get("rules", {}).get("c2InteractiveEnabled") is True
               and gate_body.get("rules", {}).get("shellInteractiveEnabled") is True,
               f"HTTP {c_gate}, strategy={gate_body.get('strategy') if isinstance(gate_body, dict) else gate_body}")
        c_guide, guide_body, _, _ = http_req("GET", f"/api/runs/{red_run_id}/control-plane/c2/operator-guide", token=tok_a)
        record("C2_INTERACTIVE", "C2 guide exposes fixed safe workflow without claiming execution/listener",
               c_guide == 200 and guide_body.get("enabled") is True
               and guide_body.get("safetyModel", {}).get("networkListenerStarted") is False
               and guide_body.get("safetyModel", {}).get("arbitraryShell") is False,
               f"HTTP {c_guide}, enabled={guide_body.get('enabled') if isinstance(guide_body, dict) else guide_body}")

        # Durable LLM continuity: persist progress, simulate provider disconnect, switch fallback,
        # issue a new invocation and prove stale model callbacks cannot overwrite the checkpoint.
        c_ad, dispatched_agent, _, _ = http_req("POST", f"/api/runs/{red_run_id}/agents/2/action", token=tok_a,
            body={"action": "DISPATCH", "notes": "QA model continuity checkpoint"})
        c_cp, continuity_cp, _, _ = http_req("GET", f"/api/runs/{red_run_id}/continuity/agents/2", token=tok_a)
        first_invocation = continuity_cp.get("invocationId") if isinstance(continuity_cp, dict) else None
        first_resume_token = continuity_cp.get("resumeToken") if isinstance(continuity_cp, dict) else None
        first_sequence = int(continuity_cp.get("lastAcceptedSequence") or 0) + 1 if isinstance(continuity_cp, dict) else None
        first_model = continuity_cp.get("activeModelConfigId") if isinstance(continuity_cp, dict) else None
        record("MODEL_CONTINUITY", "Agent dispatch atomically creates a durable model checkpoint",
               c_ad == 200 and c_cp == 200 and continuity_cp.get("state") == "IN_FLIGHT"
               and first_invocation and len(str(continuity_cp.get("checkpointSha256", ""))) == 64,
               f"dispatch={c_ad}, checkpoint={c_cp}, state={continuity_cp.get('state') if isinstance(continuity_cp, dict) else None}")

        continuity_marker = "CANJIAN_MODEL_PARTIAL_PROGRESS_OK"
        c_hb, heartbeat_cp, _, _ = http_req("POST", f"/api/runs/{red_run_id}/continuity/agents/2/heartbeat", token=tok_a,
            body={
                "invocationId": first_invocation,
                "resumeToken": first_resume_token,
                "sequence": first_sequence,
                "providerResponseId": "qa-provider-response-1",
                "partialOutput": continuity_marker,
                "lastSafeStep": "已完成授权范围核对与基线请求",
                "completedSteps": ["核对书面授权", "保存基线请求"],
                "pendingSteps": ["发送变异请求", "保存响应证据", "执行清理验证"]
            }) if first_invocation else (500, {}, {}, 0)
        record("MODEL_CONTINUITY", "Model heartbeat persists partial output and exact progress cursor",
               c_hb == 200 and heartbeat_cp.get("state") == "IN_FLIGHT"
               and continuity_marker in str(heartbeat_cp.get("partialOutput", "")),
               f"HTTP {c_hb}, lastSafeStep={heartbeat_cp.get('lastSafeStep') if isinstance(heartbeat_cp, dict) else None}")

        c_dc, disconnected_cp, _, _ = http_req("POST", f"/api/runs/{red_run_id}/continuity/agents/2/disconnect", token=tok_a,
            body={
                "invocationId": first_invocation,
                "resumeToken": first_resume_token,
                "sequence": int(heartbeat_cp.get("lastAcceptedSequence") or first_sequence) + 1,
                "providerResponseId": "qa-provider-response-1",
                "errorType": "HTTP_503",
                "errorMessage": "QA simulated upstream disconnect",
                "retryable": True,
                "partialOutput": continuity_marker,
                "lastSafeStep": "已完成授权范围核对与基线请求",
                "completedSteps": ["核对书面授权", "保存基线请求"],
                "pendingSteps": ["发送变异请求", "保存响应证据", "执行清理验证"]
            }) if first_invocation else (500, {}, {}, 0)
        fallback_model = disconnected_cp.get("activeModelConfigId") if isinstance(disconnected_cp, dict) else None
        record("MODEL_CONTINUITY", "Disconnect queues retry and advances the fallback-model cursor",
               c_dc == 200 and disconnected_cp.get("state") == "WAITING_RETRY"
               and disconnected_cp.get("nextRetryAt") and fallback_model is not None and fallback_model != first_model,
               f"HTTP {c_dc}, state={disconnected_cp.get('state') if isinstance(disconnected_cp, dict) else None}, model={first_model}->{fallback_model}")

        c_rec, recovered, _, _ = http_req("POST", f"/api/runs/{red_run_id}/continuity/agents/2/recover", token=tok_a,
            body={"force": False, "switchModel": False, "automaticRecovery": True, "maxRetries": 6,
                  "reason": "QA immediately resumes from the last durable model checkpoint"})
        recovered_cp = recovered.get("checkpoint", {}) if isinstance(recovered, dict) else {}
        resume_envelope = recovered.get("resumeEnvelope", {}) if isinstance(recovered, dict) else {}
        current_invocation = recovered_cp.get("invocationId")
        current_resume_token = resume_envelope.get("resumeToken")
        current_sequence = resume_envelope.get("nextSequence")
        record("MODEL_CONTINUITY", "Recovery issues a new invocation and preserves completed/pending work",
               c_rec == 200 and recovered_cp.get("state") == "RESUMING"
               and current_invocation and current_invocation != first_invocation
               and resume_envelope.get("partialOutput") == continuity_marker
               and resume_envelope.get("completedSteps") == ["核对书面授权", "保存基线请求"]
               and resume_envelope.get("pendingSteps") == ["发送变异请求", "保存响应证据", "执行清理验证"],
               f"HTTP {c_rec}, old={first_invocation}, new={current_invocation}")

        c_stale, stale_body, _, _ = http_req("POST", f"/api/runs/{red_run_id}/continuity/agents/2/heartbeat", token=tok_a,
            body={"invocationId": first_invocation, "resumeToken": first_resume_token,
                  "sequence": 3, "lastSafeStep": "stale model must not overwrite"}) if first_invocation else (500, {}, {}, 0)
        record("MODEL_CONTINUITY", "Late callback from the disconnected model is rejected",
               c_stale == 409, f"HTTP {c_stale}, error={stale_body.get('error') if isinstance(stale_body, dict) else stale_body}")

        c_ack, acknowledged_cp, _, _ = http_req("POST", f"/api/runs/{red_run_id}/continuity/agents/2/heartbeat", token=tok_a,
            body={"invocationId": current_invocation, "resumeToken": current_resume_token,
                  "sequence": current_sequence, "providerResponseId": "qa-provider-response-2",
                  "partialOutput": continuity_marker + "_RESUMED", "lastSafeStep": "备用模型已接管续跑"}) if current_invocation else (500, {}, {}, 0)
        record("MODEL_CONTINUITY", "Current model acknowledges the resume envelope and continues IN_FLIGHT",
               c_ack == 200 and acknowledged_cp.get("state") == "IN_FLIGHT"
               and "_RESUMED" in str(acknowledged_cp.get("partialOutput", "")),
               f"HTTP {c_ack}, state={acknowledged_cp.get('state') if isinstance(acknowledged_cp, dict) else None}")
        http_req("POST", f"/api/runs/{red_run_id}/agents/2/action", token=tok_a,
                 body={"action": "COMPLETE", "notes": "QA continuity lifecycle complete"})

        # Real run-bound authorized shell: admin binds a node, run owner dispatches, HMAC client executes,
        # and the server persists stdout/stderr/exit code evidence with SHA-256.
        shell_node_id = "qa-shell-node"
        http_req("DELETE", f"/api/agent-nodes/admin/nodes/{shell_node_id}", token=admin_tok)
        c_sn, shell_node, _, _ = http_req("POST", "/api/agent-nodes/admin/nodes", token=admin_tok,
            body={"nodeId": shell_node_id, "name": "QA Authorized Shell Node", "osType": "WINDOWS"})
        shell_secret = shell_node.get("nodeSecret") if isinstance(shell_node, dict) else None
        c_bind, bind_body, _, _ = http_req("POST", f"/api/runs/{red_run_id}/control-plane/c2/shell/nodes/{shell_node_id}/bind",
            token=admin_tok, body={"authorizationConfirmed": True}) if shell_secret else (500, {}, {}, 0)
        record("AUTHORIZED_SHELL", "Admin can bind an HMAC client node to the authorized red-team run",
               c_sn == 200 and c_bind == 200 and bind_body.get("authorizedRunId") == red_run_id,
               f"register={c_sn}, bind={c_bind}, boundRun={bind_body.get('authorizedRunId') if isinstance(bind_body, dict) else None}")

        shell_marker = "CANJIAN_AUTHORIZED_SHELL_LIVE_OK"
        c_dispatch, dispatched_shell, _, _ = http_req("POST", f"/api/runs/{red_run_id}/control-plane/c2/shell/dispatch",
            token=tok_a, body={
                "nodeId": shell_node_id,
                "command": f"Write-Output '{shell_marker}'",
                "shell": "POWERSHELL",
                "cwd": "",
                "stdin": "",
                "timeoutSeconds": 30,
                "outputLimitBytes": 8192,
                "justification": "Automated authorized reproduction and evidence-chain verification",
                "authorizationConfirmed": True
            }) if c_bind == 200 else (500, {}, {}, 0)
        shell_task_id = dispatched_shell.get("taskId") if isinstance(dispatched_shell, dict) else None
        record("AUTHORIZED_SHELL", "Run owner can dispatch an explicitly confirmed arbitrary shell command",
               c_dispatch == 200 and shell_task_id and dispatched_shell.get("status") == "PENDING",
               f"HTTP {c_dispatch}, taskId={shell_task_id}")

        shell_client_ok = False
        shell_client_detail = "not executed"
        if shell_secret and shell_task_id:
            client_py = os.path.join(os.path.dirname(__file__), "..", "client-agent", "canjian_security_agent_client.py")
            shell_client_env = os.environ.copy()
            shell_client_env["CANJIAN_NODE_SECRET"] = shell_secret
            cp = subprocess.run([
                sys.executable, client_py, "--server", BASE, "--node-id", shell_node_id, "--once"
            ], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=45,
               env=shell_client_env)
            shell_client_ok = cp.returncode == 0 and "tasks_executed=1" in cp.stdout
            shell_client_detail = (cp.stdout + " " + cp.stderr).strip().replace("\n", " | ")[-900:]
        record("AUTHORIZED_SHELL", "Bound HMAC client pulls and really executes the authorized command",
               shell_client_ok, shell_client_detail)

        c_st, shell_tasks, _, _ = http_req("GET", f"/api/runs/{red_run_id}/control-plane/c2/shell/tasks", token=tok_a)
        shell_row = next((x for x in shell_tasks if x.get("taskId") == shell_task_id), {}) if isinstance(shell_tasks, list) else {}
        try:
            shell_result = json.loads(shell_row.get("resultJson") or "{}")
        except Exception:
            shell_result = {}
        shell_data = shell_result.get("data", {}) if isinstance(shell_result, dict) else {}
        shell_evidence_ok = (
            c_st == 200 and shell_row.get("status") == "COMPLETED"
            and shell_data.get("exitCode") == 0 and shell_marker in str(shell_data.get("stdout", ""))
            and bool(shell_row.get("evidencePath")) and len(str(shell_row.get("evidenceSha256", ""))) == 64
        )
        record("AUTHORIZED_SHELL", "Customer can see command, stdout, stderr, exit code and hashed evidence",
               shell_evidence_ok,
               f"HTTP {c_st}, status={shell_row.get('status')}, exit={shell_data.get('exitCode')}, evidence={shell_row.get('evidencePath')}")
        http_req("POST", f"/api/runs/{red_run_id}/control-plane/c2/shell/nodes/{shell_node_id}/unbind", token=admin_tok)
        http_req("DELETE", f"/api/agent-nodes/admin/nodes/{shell_node_id}", token=admin_tok)

    c_bad, bad_finding, _, _ = http_req("POST", "/api/findings", token=tok_a, body={
        "runId": run_a_id, "title": "不完整复现材料应被拒绝", "severity": "LOW",
        "targetUrl": "https://user-a.example.local/api/incomplete", "verificationPayload": "x=1"
    })
    record("REPRO_GATE", "Incomplete finding reproduction packet is rejected", c_bad == 400,
           f"HTTP {c_bad}, error={bad_finding.get('error') if isinstance(bad_finding, dict) else bad_finding}")

    finding_body = {
        "runId": run_a_id,
        "title": "=SUM(1,2) UserA 鉴权边界验证问题",
        "severity": "HIGH",
        "category": "VULN",
        "vulnClassId": "S03",
        "targetUrl": "https://user-a.example.local/api/profile",
        "endpoint": "/api/profile",
        "httpMethod": "GET",
        "agentId": 4,
        **reproduction_packet("https://user-a.example.local/api/profile", "uid=other_user&baseline=self")
    }
    c, finding_a, _, _ = http_req("POST", "/api/findings", token=tok_a, body=finding_body)
    record("FUNCTIONAL", "Standard user_a can create own finding", c == 200 and isinstance(finding_a, dict) and "id" in finding_a,
           f"HTTP {c}, findingId={finding_a.get('id') if isinstance(finding_a, dict) else finding_a}")
    finding_a_id = finding_a["id"]

    c_qa, qa_finding, _, _ = http_req(
        "POST", f"/api/findings/{finding_a_id}/qa-review", token=admin_tok,
        body={"decision": "APPROVED",
              "comment": "Independent administrator verified the sanitized request, response, ownership boundary and cleanup steps."},
    )
    record(
        "INDEPENDENT_QA",
        "A distinct administrator can approve a standard user's complete reproduction packet",
        c_qa == 200 and isinstance(qa_finding, dict)
        and qa_finding.get("qaStatus") == "APPROVED"
        and qa_finding.get("verificationStatus") == "VERIFIED"
        and qa_finding.get("qaReviewerUsername") == ADMIN_USER,
        f"HTTP {c_qa}, qa={qa_finding.get('qaStatus') if isinstance(qa_finding, dict) else qa_finding}",
    )

    c_led, _, _, _ = http_req("POST", f"/api/runs/{run_a_id}/ledger/generate", token=tok_a, body={
        "endpoints": ["/api/profile"], "vulnClasses": ["S03"], "paramTypes": ["GET"]
    })
    record("FUNCTIONAL", "Standard user_a can generate own ledger cells", c_led == 200, f"HTTP {c_led}")

    # User B checks list isolation
    _, runs_b, _, _ = http_req("GET", "/api/runs", token=tok_b)
    b_sees_a_run = any(e["run"]["id"] == run_a_id for e in (runs_b if isinstance(runs_b, list) else []))
    record("IDOR_ISOLATION", "user_b GET /api/runs cannot see user_a's run", not b_sees_a_run,
           f"user_b visible runs={len(runs_b) if isinstance(runs_b, list) else 'err'}")

    _, findings_b, _, _ = http_req("GET", "/api/findings", token=tok_b)
    b_sees_a_finding = any(f["id"] == finding_a_id for f in (findings_b if isinstance(findings_b, list) else []))
    record("IDOR_ISOLATION", "user_b GET /api/findings cannot see user_a's finding", not b_sees_a_finding,
           f"user_b visible findings={len(findings_b) if isinstance(findings_b, list) else 'err'}")

    # User B direct IDOR probes against EVERY endpoint referencing user_a's resources
    idor_checks = [
        ("GET", f"/api/runs/{run_a_id}", None),
        ("POST", f"/api/runs/{run_a_id}/advance", None),
        ("POST", f"/api/runs/{run_a_id}/pause", {"reason": "idor"}),
        ("POST", f"/api/runs/{run_a_id}/stop", {"reason": "idor"}),
        ("DELETE", f"/api/runs/{run_a_id}", None),
        ("GET", f"/api/runs/{run_a_id}/agents", None),
        ("GET", f"/api/runs/{run_a_id}/agents/graph", None),
        ("POST", f"/api/runs/{run_a_id}/agents/2/action", {"action": "DISPATCH"}),
        ("PUT", f"/api/runs/{run_a_id}/agents/2/task-config", {"customTaskPrompt": "idor"}),
        ("POST", f"/api/runs/{run_a_id}/agents/batch-action", {"agentIds": [2], "action": "PAUSE"}),
        ("GET", f"/api/runs/{run_a_id}/ledger", None),
        ("GET", f"/api/runs/{run_a_id}/ledger/stats", None),
        ("GET", f"/api/runs/{run_a_id}/workspace-files", None),
        ("GET", f"/api/runs/{run_a_id}/commander-log", None),
        ("GET", f"/api/runs/{run_a_id}/control-plane/status", None),
        ("POST", f"/api/runs/{run_a_id}/control-plane/bootstrap", None),
        ("GET", f"/api/runs/{run_a_id}/continuity/status", None),
        ("GET", f"/api/dashboard/overview?runId={run_a_id}", None),
        ("GET", f"/api/findings?runId={run_a_id}", None),
        ("GET", f"/api/findings/url-summary?runId={run_a_id}", None),
        ("GET", f"/api/findings/export?runId={run_a_id}", None),
        ("POST", "/api/findings", {"runId": run_a_id, "title": "idor-inject", "severity": "LOW",
                                     "targetUrl": "https://x.local", "agentId": 4}),
        ("PATCH", f"/api/findings/{finding_a_id}", {"status": "REMEDIATED"}),
        ("POST", f"/api/findings/{finding_a_id}/qa-review",
         {"decision": "APPROVED", "comment": "Cross-user QA approval must be rejected."}),
        ("DELETE", f"/api/findings/{finding_a_id}", None),
        ("POST", "/api/verifier/run", {"runId": run_a_id, "stage": "selfcheck"}),
        ("GET", f"/api/verifier/history?runId={run_a_id}", None),
    ]
    idor_fails = []
    for m, p, b in idor_checks:
        c, _, _, _ = http_req(m, p, token=tok_b, body=b)
        if c != 403:
            idor_fails.append(f"{m} {p} -> HTTP {c}")
    record("IDOR_ISOLATION", f"All {len(idor_checks)} cross-user IDOR probes blocked (403)",
           len(idor_fails) == 0, "All 403" if not idor_fails else "; ".join(idor_fails))

    # Vertical privilege escalation checks (user_a & user_b against Admin-only routes)
    admin_only_checks = [
        ("GET", "/api/auth/users", None),
        ("POST", "/api/auth/users", {"username": "escalated", "password": "Password123!", "role": "ADMIN"}),
        ("POST", "/api/settings/models", {"name": "x", "provider": "OPENAI", "baseUrl": "https://api.openai.com/v1", "modelId": "gpt-4"}),
        ("POST", "/api/settings/proxies", {"name": "x", "protocol": "HTTP", "host": "127.0.0.1", "port": 8080}),
        ("POST", "/api/settings/mcp", {"name": "x", "code": "x", "transportType": "SSE", "endpointOrCommand": "http://127.0.0.1:8888"}),
        ("POST", "/api/runs/import-workspace", {"workspaceDir": str(PROJECT_ROOT)}),
        ("POST", "/api/skill/reload", None),
        ("GET", "/api/agent-nodes/admin/nodes", None),
        ("POST", "/api/agent-nodes/admin/nodes", {"name": "x", "osType": "LINUX"}),
        ("POST", f"/api/findings/{finding_a_id}/qa-review",
         {"decision": "APPROVED", "comment": "Ordinary users cannot perform independent QA."}),
        ("GET", "/api/agent-nodes/admin/audit-logs", None),
    ]
    priv_fails = []
    for m, p, b in admin_only_checks:
        ca, _, _, _ = http_req(m, p, token=tok_a, body=b)
        cb, _, _, _ = http_req(m, p, token=tok_b, body=b)
        if ca != 403 or cb != 403:
            priv_fails.append(f"{m} {p} -> user_a={ca}, user_b={cb}")
    record("RBAC_VERTICAL", f"All {len(admin_only_checks)} admin-only routes deny standard users (403)",
           len(priv_fails) == 0, "All 403" if not priv_fails else "; ".join(priv_fails))

    # SSE Multi-Tenant Isolation test
    sse_leaked = []

    def listen_sse_b():
        try:
            req = urllib.request.Request(f"{BASE}/api/dashboard/stream?access_token={urllib.parse.quote(tok_b)}")
            with urllib.request.urlopen(req, timeout=4) as resp:
                t_end = time.time() + 2.5
                while time.time() < t_end:
                    line = resp.readline().decode("utf-8", errors="replace")
                    if not line:
                        break
                    if "SSE-SECRET-USER-A" in line or f'"runId":{run_a_id}' in line or f'"runId": {run_a_id}' in line:
                        sse_leaked.append(line.strip())
        except Exception:
            pass

    t_sse = threading.Thread(target=listen_sse_b, daemon=True)
    t_sse.start()
    time.sleep(0.5)
    http_req("POST", "/api/findings", token=tok_a, body={
        "runId": run_a_id,
        "title": "SSE-SECRET-USER-A-EVENT",
        "severity": "MEDIUM",
        "targetUrl": "https://user-a.example.local/sse-check",
        "agentId": 4,
        **reproduction_packet("https://user-a.example.local/sse-check", "event_scope=user-a&baseline=no-event")
    })
    t_sse.join(timeout=4)
    record("IDOR_SSE", "SSE stream isolates user_a events from user_b subscriber", len(sse_leaked) == 0,
           "Zero cross-tenant SSE events leaked" if not sse_leaked else str(sse_leaked))

    # ---------------- 4. Functional v2026.12.6, MCP CRUD & CSV Formula Escaping ----------------
    c, sk, _, _ = http_req("GET", "/api/skill/summary", token=admin_tok)
    ok_skill = (
        c == 200 and sk.get("schemaVersion") == "2026.12.6"
        and sk.get("totalAgents") == 65
        and sk.get("totalHandoffEdges") == 225
        and sk.get("totalToolchainProfiles") == 38
        and sk.get("totalManifestGates") == 52
        and sk.get("totalSchemas") == 62
        and sk.get("totalVerifierScripts") == 61
    )
    record("SKILL_V2026_12_6", "pentest-skill v2026.12.6 metadata completely synchronized", ok_skill,
           f"v{sk.get('schemaVersion')} agents={sk.get('totalAgents')} handoffs={sk.get('totalHandoffEdges')} gates={sk.get('totalManifestGates')} schemas={sk.get('totalSchemas')} verifiers={sk.get('totalVerifierScripts')}")

    # MCP CRUD & non-executing STDIO check
    c_mc, mcp_created, _, _ = http_req("POST", "/api/settings/mcp", token=admin_tok, body={
        "name": "QA 临时 MCP 服务",
        "code": "qa-mcp-temp",
        "transportType": "STDIO",
        "endpointOrCommand": "python",
        "capabilitiesJson": '["qa_check"]',
        "boundAgentIdsJson": "[2, 3]",
        "enabled": True
    })
    mcp_id = mcp_created.get("id") if isinstance(mcp_created, dict) else None
    c_mt, mcp_test, _, _ = http_req("POST", f"/api/settings/mcp/{mcp_id}/test", token=admin_tok) if mcp_id else (500, {}, {}, 0)
    c_md, _, _, _ = http_req("DELETE", f"/api/settings/mcp/{mcp_id}", token=admin_tok) if mcp_id else (500, {}, {}, 0)
    record("FUNCTIONAL_MCP", "MCP server create + safe test + delete lifecycle",
           c_mc == 200 and c_mt == 200 and c_md == 200,
           f"create={c_mc}, test={c_mt} ({mcp_test.get('status') if isinstance(mcp_test, dict) else ''}), delete={c_md}")

    # CSV formula injection protection check
    c_csv, csv_body, _, _ = http_req("GET", f"/api/findings/export?runId={run_a_id}", token=tok_a)
    csv_safe = c_csv == 200 and isinstance(csv_body, str) and "'=SUM(1,2)" in csv_body
    record("SEC_CSV", "CSV export neutralizes formula injection prefix (=SUM -> '=SUM)", csv_safe, f"HTTP {c_csv}")

    # ---------------- 5. Security Hardening Probes (JWT, Path Traversal, SSRF, Lockout) ----------------
    # JWT alg:none forgery
    fake_hdr = base64.urlsafe_b64encode(b'{"alg":"none","typ":"JWT"}').decode().rstrip("=")
    fake_pay = base64.urlsafe_b64encode(json.dumps({"sub": "admin", "uid": 1, "role": "ADMIN", "exp": int(time.time()) + 3600}).encode()).decode().rstrip("=")
    c_none, _, _, _ = http_req("GET", "/api/auth/me", token=f"{fake_hdr}.{fake_pay}.")
    # Tampered signature
    parts = tok_a.split(".")
    bad_sig_tok = f"{parts[0]}.{parts[1]}.{'A' * len(parts[2])}"
    c_tamper, _, _, _ = http_req("GET", "/api/auth/me", token=bad_sig_tok)
    record("SEC_JWT", "Forged alg:none and tampered-signature JWTs rejected (401)",
           c_none == 401 and c_tamper == 401, f"alg:none={c_none}, bad_sig={c_tamper}")

    # Logout token revocation
    _, temp_login = login(QA_USER_B, QA_USER_B_PASS)
    rev_tok = temp_login["token"]
    c_lo, _, _, _ = http_req("POST", "/api/auth/logout", token=rev_tok)
    c_after_lo, _, _, _ = http_req("GET", "/api/auth/me", token=rev_tok)
    record("SEC_JWT_REVOKE", "Logged-out JWT is immediately revoked (401)",
           c_lo == 200 and c_after_lo == 401, f"logout={c_lo}, post-logout={c_after_lo}")

    # Path traversal & URL matrix smuggling
    c_pt1, _, _, _ = http_req("GET", "/api/skill/file-content?path=../../Windows/win.ini", token=admin_tok)
    c_pt2, _, _, _ = http_req("GET", f"/api/runs/{run_a_id}/workspace-file-content?path=../../../Windows/win.ini", token=tok_a)
    c_pt3, _, _, _ = http_req("GET", "/api/auth/status/..;/users")
    record("SEC_TRAVERSAL", "Path traversal & URL smuggling blocked",
           c_pt1 in (400, 403) and c_pt2 in (400, 403) and c_pt3 in (400, 401, 403, 404),
           f"skill={c_pt1}, workspace={c_pt2}, matrix={c_pt3}")

    # SSRF & command injection checks on MCP / Model / Proxy
    c_ssrf1, b_ssrf1, _, _ = http_req("POST", "/api/settings/mcp", token=admin_tok, body={
        "name": "ssrf", "code": "ssrf-meta", "transportType": "STREAMABLE_HTTP",
        "endpointOrCommand": "http://169.254.169.254/latest/meta-data/"
    })
    c_ssrf2, b_ssrf2, _, _ = http_req("POST", "/api/settings/mcp", token=admin_tok, body={
        "name": "cmdi", "code": "cmdi-test", "transportType": "STDIO",
        "endpointOrCommand": "python;whoami"
    })
    c_ssrf3, b_ssrf3, _, _ = http_req("POST", "/api/settings/proxies/test-draft", token=admin_tok, body={
        "protocol": "HTTP", "host": "169.254.169.254", "port": 80
    })
    c_ssrf4, b_ssrf4, _, _ = http_req("POST", "/api/settings/models/test-draft", token=admin_tok, body={
        "provider": "OPENAI", "baseUrl": "file:///etc/passwd", "modelId": "x", "apiKey": "sk-test"
    })
    ssrf_ok = (
        c_ssrf1 == 400 and c_ssrf2 == 400
        and (c_ssrf3 == 400 or (isinstance(b_ssrf3, dict) and b_ssrf3.get("success") is False))
        and (c_ssrf4 == 400 or (isinstance(b_ssrf4, dict) and b_ssrf4.get("success") is False))
    )
    record("SEC_SSRF_CMDI", "SSRF (169.254.169.254 / file://) & STDIO metacharacters blocked", ssrf_ok,
           f"mcp_meta={c_ssrf1}, mcp_cmdi={c_ssrf2}, proxy_meta={c_ssrf3}, model_file={c_ssrf4}")

    # Brute-force lockout check & self-service change-password check on disposable user
    lock_uid = ensure_user("qa_lockout_user", "锁定测试号", LOCK_PASS)
    c_cp_login, cp_login = login("qa_lockout_user", LOCK_PASS)
    cp_tok = cp_login.get("token") if isinstance(cp_login, dict) else None
    c_cp, cp_body, _, _ = http_req("POST", "/api/auth/change-password", token=cp_tok,
                                   body={"currentPassword": LOCK_PASS, "newPassword": LOCK_NEW_PASS})
    c_cp_relogin, _ = login("qa_lockout_user", LOCK_NEW_PASS)
    record("AUTH_CHANGE_PWD", "User change-password via currentPassword field works & updates credentials",
           c_cp_login == 200 and c_cp == 200 and c_cp_relogin == 200,
           f"change={c_cp}, relogin_new={c_cp_relogin}")

    lock_codes = []
    for _ in range(6):
        lc, _ = login("qa_lockout_user", "WrongPassword123!")
        lock_codes.append(lc)
    http_req("DELETE", f"/api/auth/users/{lock_uid}", token=admin_tok)
    record("SEC_LOCKOUT", "5 consecutive failed logins trigger account lockout (429)",
           429 in lock_codes and lock_codes[-1] == 429, f"status sequence={lock_codes}")

    # ---------------- 6. Client Agent Functional, Performance & Anti-Reverse-Control Audit ----------------
    # Cleanup any stale QA nodes first
    for old_id in ["qa-node-a", "qa-node-b"]:
        http_req("DELETE", f"/api/agent-nodes/admin/nodes/{old_id}", token=admin_tok)

    c_na, na_res, _, _ = http_req("POST", "/api/agent-nodes/admin/nodes", token=admin_tok,
                                  body={"nodeId": "qa-node-a", "name": "QA节点A", "osType": "LINUX"})
    c_nb, nb_res, _, _ = http_req("POST", "/api/agent-nodes/admin/nodes", token=admin_tok,
                                  body={"nodeId": "qa-node-b", "name": "QA节点B", "osType": "LINUX"})
    sec_a = na_res["nodeSecret"]
    sec_b = nb_res["nodeSecret"]
    record("CLIENT_SETUP", "Registered two scoped zero-trust client nodes", c_na == 200 and c_nb == 200)

    # Dispatch allowlisted TOOL_INVENTORY task to qa-node-a and HEALTH_CHECK to qa-node-b
    c_t1, t1, _, _ = http_req("POST", "/api/agent-nodes/admin/nodes/qa-node-a/tasks", token=admin_tok,
                              body={"actionType": "TOOL_INVENTORY"})
    c_t2, t2, _, _ = http_req("POST", "/api/agent-nodes/admin/nodes/qa-node-b/tasks", token=admin_tok,
                              body={"actionType": "HEALTH_CHECK"})
    # Ensure arbitrary non-allowlisted action is rejected
    c_tbad, _, _, _ = http_req("POST", "/api/agent-nodes/admin/nodes/qa-node-a/tasks", token=admin_tok,
                               body={"actionType": "EXEC_SHELL"})
    record("CLIENT_ALLOWLIST", "Server rejects non-allowlisted client action (EXEC_SHELL -> 400)",
           c_t1 == 200 and c_t2 == 200 and c_tbad == 400, f"t1={c_t1}, t2={c_t2}, bad={c_tbad}")

    # Execute actual canjian_security_agent_client.py --once for qa-node-a
    client_agent_dir = PROJECT_ROOT / "client-agent"
    client_script = str(client_agent_dir / "canjian_security_agent_client.py")
    client_env = os.environ.copy()
    client_env["CANJIAN_NODE_SECRET"] = sec_a
    client_args = [sys.executable, client_script, "--server", BASE, "--node-id", "qa-node-a"]
    client_state_file = os.environ.get("CANJIAN_TEST_CLIENT_STATE_FILE", "").strip()
    if client_state_file:
        client_args.extend(["--state-file", client_state_file])
    p_once = subprocess.run(
        client_args + ["--once"], capture_output=True, text=True, encoding="utf-8",
        errors="replace", timeout=30, env=client_env
    )
    once_ok = (
        p_once.returncode == 0
        and "[TASK]" in p_once.stdout
        and "ok=True" in p_once.stdout
        and "tasks_executed=1" in p_once.stdout
    )
    record("CLIENT_FUNC", "canjian_security_agent_client.py --once completed heartbeat + poll + TOOL_INVENTORY",
           once_ok,
           p_once.stdout.strip().replace("\n", " | ")[:220])

    # Performance benchmark via canjian_security_agent_client.py --benchmark 20
    p_bench = subprocess.run(
        client_args + ["--benchmark", "20"], capture_output=True, text=True, encoding="utf-8",
        errors="replace", timeout=30, env=client_env
    )
    bench_ok = p_bench.returncode == 0 and '"succeeded": 20' in p_bench.stdout
    record("CLIENT_PERF", "canjian_security_agent_client.py --benchmark 20 (signed HMAC throughput & latency)",
           bench_ok, p_bench.stdout.strip().replace("\n", " "))

    # Client-side allowlist unit check: ensure canjian_security_agent_client refuses non-allowlisted action even if injected
    p_client_guard = subprocess.run(
        [sys.executable, "-c",
         "import sys; sys.path.insert(0, sys.argv[1]); "
         "import canjian_security_agent_client as c; r = c.execute_allowlisted_task({'actionType': 'SHELL_EXEC', 'cmd': 'id'}); "
         "assert r['success'] is False and r['data']['rejected'] is True; print('CLIENT_ALLOWLIST_OK')",
         str(client_agent_dir)],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=15
    )
    record("ANTI_REV_CTRL", "Client agent enforces local action allowlist (refuses SHELL_EXEC)",
           p_client_guard.returncode == 0 and "CLIENT_ALLOWLIST_OK" in p_client_guard.stdout,
           p_client_guard.stdout.strip() or p_client_guard.stderr.strip())

    # Anti-reverse-control attack simulation from compromised qa-node-b
    # 6a. Using node secret to access admin/management API
    c_esc, _, _, _ = http_req("GET", "/api/runs", token=sec_b)
    record("ANTI_REV_CTRL", "Compromised client node secret cannot access management API (401)",
           c_esc == 401, f"HTTP {c_esc}")

    # 6b. qa-node-b tries to submit result for qa-node-a's task (cross-node hijacking)
    res_path = f"/api/agent-nodes/v1/tasks/{t1['taskId']}/result"
    body_str = json.dumps({"success": True, "summary": "hijack"})
    hdrs = sign_node_headers("qa-node-b", sec_b, "POST", res_path, body_str)
    c_cross, _, _, _ = http_req("POST", res_path, body=body_str, headers=hdrs)
    record("ANTI_REV_CTRL", "Node B cannot hijack/overwrite Node A's task result (403)",
           c_cross == 403, f"HTTP {c_cross}")

    # 6c. Oversized payload (>16KB heartbeat)
    big_body = json.dumps({"hostname": "x" * 20000})
    hdrs_big = sign_node_headers("qa-node-b", sec_b, "POST", "/api/agent-nodes/v1/heartbeat", big_body)
    c_big, _, _, _ = http_req("POST", "/api/agent-nodes/v1/heartbeat", body=big_body, headers=hdrs_big)
    record("ANTI_REV_CTRL", "Oversized client heartbeat payload rejected (413)", c_big == 413, f"HTTP {c_big}")

    # 6d. Path traversal payload inside signed heartbeat
    pt_body = json.dumps({"hostname": "../../etc/passwd", "osType": "LINUX"})
    hdrs_pt = sign_node_headers("qa-node-b", sec_b, "POST", "/api/agent-nodes/v1/heartbeat", pt_body)
    c_pt_hb, _, _, _ = http_req("POST", "/api/agent-nodes/v1/heartbeat", body=pt_body, headers=hdrs_pt)
    record("ANTI_REV_CTRL", "Path traversal inside client heartbeat blocked (400)", c_pt_hb == 400, f"HTTP {c_pt_hb}")

    # 6e. Nonce replay attack
    hb_body = json.dumps({"hostname": "replay-host", "osType": "LINUX"})
    fixed_nonce = f"replay-{int(time.time())}-abcdef12"
    hdrs_r1 = sign_node_headers("qa-node-b", sec_b, "POST", "/api/agent-nodes/v1/heartbeat", hb_body, nonce=fixed_nonce)
    c_r1, _, _, _ = http_req("POST", "/api/agent-nodes/v1/heartbeat", body=hb_body, headers=hdrs_r1)
    c_r2, _, _, _ = http_req("POST", "/api/agent-nodes/v1/heartbeat", body=hb_body, headers=hdrs_r1)
    record("ANTI_REV_CTRL", "Signed request Nonce replay blocked (1st=200, replay=401)",
           c_r1 == 200 and c_r2 == 401, f"1st={c_r1}, replay={c_r2}")

    # 6f. Stale timestamp (>60s)
    hdrs_old = sign_node_headers("qa-node-b", sec_b, "POST", "/api/agent-nodes/v1/heartbeat", hb_body, ts=int(time.time()) - 300)
    c_old, _, _, _ = http_req("POST", "/api/agent-nodes/v1/heartbeat", body=hb_body, headers=hdrs_old)
    record("ANTI_REV_CTRL", "Expired client timestamp (>60s skew) blocked (401)", c_old == 401, f"HTTP {c_old}")

    # 6g. Unauthenticated bad signatures must never mutate/quarantine a guessed node.
    bad_sig_codes = []
    for _ in range(5):
        hdrs_bad = sign_node_headers("qa-node-b", "0" * 64, "POST", "/api/agent-nodes/v1/heartbeat", hb_body)
        c_bad_sig, _, _, _ = http_req("POST", "/api/agent-nodes/v1/heartbeat", body=hb_body, headers=hdrs_bad)
        bad_sig_codes.append(c_bad_sig)
    hdrs_post_q = sign_node_headers("qa-node-b", sec_b, "POST", "/api/agent-nodes/v1/heartbeat", hb_body)
    c_post_q, b_post_q, _, _ = http_req("POST", "/api/agent-nodes/v1/heartbeat", body=hb_body, headers=hdrs_post_q)
    record("ANTI_REV_CTRL", "Forged pre-auth signatures cannot quarantine a guessed node",
           all(code == 401 for code in bad_sig_codes) and c_post_q == 200,
           f"bad_sig={bad_sig_codes}, valid_after={c_post_q}")

    # ---------------- 7. Concurrent API Performance Benchmark ----------------
    # Remove temporary write-heavy fixtures before measuring the steady-state
    # read path. Performance numbers should not include cleanup debt from this
    # test itself, and warm-up requests keep JVM class loading/JIT compilation
    # out of the reported latency distribution.
    http_req("DELETE", f"/api/runs/{run_a_id}", token=tok_a)
    if red_run_id:
        http_req("DELETE", f"/api/runs/{red_run_id}", token=tok_a)
    http_req("DELETE", "/api/agent-nodes/admin/nodes/qa-node-a", token=admin_tok)
    http_req("DELETE", "/api/agent-nodes/admin/nodes/qa-node-b", token=admin_tok)

    endpoints = [
        "/api/dashboard/overview",
        "/api/runs",
        "/api/findings",
        "/api/skill/agents",
        "/api/settings/mcp",
    ]

    for ep in endpoints:
        for _ in range(2):
            http_req("GET", ep, token=admin_tok)

    def worker(i: int):
        ep = endpoints[i % len(endpoints)]
        c_p, _, _, ms = http_req("GET", ep, token=admin_tok)
        return c_p, ms

    t0 = time.perf_counter()
    with ThreadPoolExecutor(max_workers=8) as ex:
        perf_res = list(ex.map(worker, range(40)))
    wall = time.perf_counter() - t0
    ok_cnt = sum(1 for c_p, _ in perf_res if c_p == 200)
    latencies = sorted(ms for _, ms in perf_res)
    p50 = latencies[len(latencies) // 2]
    p95 = latencies[int(len(latencies) * 0.95)]
    rps = round(40 / wall, 1)
    record("PERFORMANCE", "40 concurrent API requests (8 threads) 100% HTTP 200 & P95 < 500ms",
           ok_cnt == 40 and p95 < 500,
           f"ok={ok_cnt}/40, p50={p50}ms, p95={p95}ms, rps={rps}/s")

    total = len(RESULTS)
    passed = sum(1 for r in RESULTS if r["passed"])
    failed = total - passed
    print(f"\n=== SUMMARY: {passed}/{total} PASSED, {failed} FAILED ===")
    if failed > 0:
        for r in RESULTS:
            if not r["passed"]:
                print(f"  FAILED: [{r['category']}] {r['name']} -> {r['detail']}")
        sys.exit(1)


if __name__ == "__main__":
    main()
