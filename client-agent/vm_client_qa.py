#!/usr/bin/env python3
"""
残剑多智能体安全检测平台 Client VM Functional, Performance & Anti-Reverse-Control Verification Suite.
Zero third-party dependencies (Python 3.8+ stdlib only) — runs directly inside Linux (Kali/Ubuntu/Debian) or Windows VMs.

Usage inside VM:
  CANJIAN_NODE_SECRET=<NODE_SECRET> python3 vm_client_qa.py --server http://<HOST_IP>:18080 --node-id <NODE_ID>
"""
import argparse
import hashlib
import hmac
import json
import os
import platform
import subprocess
import sys
import time
import urllib.error
import urllib.request


def sign_headers(node_id: str, secret: str, method: str, path: str, body: str, ts: int = None, nonce: str = None):
    ts_val = int(time.time()) if ts is None else ts
    nonce_val = nonce or f"vmqa-{ts_val}-{os.urandom(6).hex()}"
    body_hash = hashlib.sha256(body.encode("utf-8")).hexdigest()
    canonical = f"{method.upper()}\n{path}\n{ts_val}\n{nonce_val}\n{body_hash}"
    sig = hmac.new(secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()
    return {
        "Content-Type": "application/json; charset=utf-8",
        "X-Node-Id": node_id,
        "X-Node-Timestamp": str(ts_val),
        "X-Node-Nonce": nonce_val,
        "X-Node-Signature": sig,
    }


def raw_post(server: str, path: str, body: str, headers: dict, method: str = "POST"):
    req = urllib.request.Request(server.rstrip("/") + path, data=body.encode("utf-8") if method == "POST" else None,
                                 headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status, r.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")


def main():
    ap = argparse.ArgumentParser(description="残剑多智能体安全检测平台 In-VM Client Functional, Performance & Anti-Reverse-Control QA")
    ap.add_argument("--server", required=True, help="Management server URL, e.g. http://192.168.1.10:18080")
    ap.add_argument("--node-id", required=True, help="Registered client nodeId")
    ap.add_argument(
        "--secret",
        "--node-secret",
        dest="secret",
        default=os.environ.get("CANJIAN_NODE_SECRET") or os.environ.get("DUOAGENT_NODE_SECRET", ""),
    )
    ap.add_argument("--bench-count", type=int, default=25, help="Number of signed heartbeat requests for benchmark")
    ap.add_argument("--include-quarantine-test", action="store_true",
                    help="Also trigger 5-strike auto-quarantine (will quarantine this node until admin reactivates it)")
    args = ap.parse_args()

    if not args.secret:
        print("Error: --secret or CANJIAN_NODE_SECRET is required", file=sys.stderr)
        sys.exit(2)

    client_py = os.path.join(os.path.dirname(os.path.abspath(__file__)), "canjian_security_agent_client.py")
    client_args = [sys.executable, client_py, "--server", args.server, "--node-id", args.node_id]
    if args.server.lower().startswith("http://"):
        client_args.append("--allow-insecure-http")
    client_env = os.environ.copy()
    client_env["CANJIAN_NODE_SECRET"] = args.secret
    results = []

    def check(name: str, ok: bool, detail: str = ""):
        results.append((name, ok, detail))
        print(f"[{'PASS' if ok else 'FAIL'}] {name}" + (f" -> {detail}" if detail else ""))

    print(f"=== 残剑多智能体安全检测平台 VM Client QA on {platform.platform()} -> {args.server} ===\n")

    # 1. Functional test: heartbeat + poll + execute any pending allowlisted tasks
    p1 = subprocess.run(client_args + ["--once"], capture_output=True, text=True, timeout=30, env=client_env)
    check("VM_FUNC_ONCE", p1.returncode == 0 and "ok=True" in p1.stdout, p1.stdout.strip().replace("\n", " | "))

    # 2. Performance test: signed HMAC-SHA256 benchmark across VM network
    p2 = subprocess.run(client_args + ["--benchmark", str(args.bench_count)],
                        capture_output=True, text=True, timeout=60, env=client_env)
    check("VM_PERF_BENCH", p2.returncode == 0 and f'"succeeded": {args.bench_count}' in p2.stdout,
          p2.stdout.strip().replace("\n", " "))

    # 3. Client-side anti-reverse-control: local allowlist refuses arbitrary shell commands
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import canjian_security_agent_client as dc
    refused = dc.execute_allowlisted_task({"actionType": "EXEC_SHELL", "cmd": "whoami"})
    check("VM_CLIENT_ALLOWLIST", refused.get("success") is False and refused.get("data", {}).get("rejected") is True,
          refused.get("summary", ""))

    # 4. Server-side anti-reverse-control (non-quarantining checks: 0 strikes or <= 2 strikes)
    c_mgmt, _ = raw_post(args.server, "/api/runs", "", {"Authorization": f"Bearer {args.secret}"}, method="GET")
    check("VM_ANTI_REV_MGMT_API", c_mgmt == 401, f"Node secret vs /api/runs -> HTTP {c_mgmt}")

    big_body = json.dumps({"hostname": "A" * 20000})
    c_big, _ = raw_post(args.server, "/api/agent-nodes/v1/heartbeat", big_body,
                        sign_headers(args.node_id, args.secret, "POST", "/api/agent-nodes/v1/heartbeat", big_body))
    check("VM_ANTI_REV_OVERSIZE", c_big == 413, f"20KB heartbeat -> HTTP {c_big}")

    if args.include_quarantine_test:
        # Full adversarial simulation (triggers >=5 strikes & auto-quarantine)
        fake_path = "/api/agent-nodes/v1/tasks/NTASK-FABRICATED-999/result"
        fb = json.dumps({"success": True, "summary": "spoof"})
        c_hijack, _ = raw_post(args.server, fake_path, fb, sign_headers(args.node_id, args.secret, "POST", fake_path, fb))
        check("VM_ANTI_REV_HIJACK", c_hijack == 403, f"Fabricated task submit -> HTTP {c_hijack}")

        pt_b = json.dumps({"hostname": "../../etc/passwd", "osType": "LINUX"})
        c_pt, _ = raw_post(args.server, "/api/agent-nodes/v1/heartbeat", pt_b,
                           sign_headers(args.node_id, args.secret, "POST", "/api/agent-nodes/v1/heartbeat", pt_b))
        check("VM_ANTI_REV_TRAVERSAL", c_pt == 400, f"Path traversal heartbeat -> HTTP {c_pt}")

        hb = json.dumps({"hostname": "vm-replay", "osType": "LINUX"})
        fixed_nonce = f"vmreplay-{int(time.time())}-{os.urandom(4).hex()}"
        h_rep = sign_headers(args.node_id, args.secret, "POST", "/api/agent-nodes/v1/heartbeat", hb, nonce=fixed_nonce)
        c_r1, _ = raw_post(args.server, "/api/agent-nodes/v1/heartbeat", hb, h_rep)
        c_r2, _ = raw_post(args.server, "/api/agent-nodes/v1/heartbeat", hb, h_rep)
        check("VM_ANTI_REV_REPLAY", c_r1 == 200 and c_r2 == 401, f"1st={c_r1}, replay={c_r2}")

        h_old = sign_headers(args.node_id, args.secret, "POST", "/api/agent-nodes/v1/heartbeat", hb, ts=int(time.time()) - 300)
        c_old, _ = raw_post(args.server, "/api/agent-nodes/v1/heartbeat", hb, h_old)
        check("VM_ANTI_REV_STALE_TS", c_old == 401, f"Stale timestamp -> HTTP {c_old}")

        bad_codes = []
        for _ in range(5):
            h_bad = sign_headers(args.node_id, "0" * 64, "POST", "/api/agent-nodes/v1/heartbeat", hb)
            c_bad, _ = raw_post(args.server, "/api/agent-nodes/v1/heartbeat", hb, h_bad)
            bad_codes.append(c_bad)
        h_after = sign_headers(args.node_id, args.secret, "POST", "/api/agent-nodes/v1/heartbeat", hb)
        c_after, _ = raw_post(args.server, "/api/agent-nodes/v1/heartbeat", hb, h_after)
        check("VM_ANTI_REV_PREAUTH_NO_QUARANTINE", all(c == 401 for c in bad_codes) and c_after == 200,
              f"bad_sig={bad_codes}, valid_after={c_after}")

    passed = sum(1 for _, ok, _ in results if ok)
    print(f"\n=== VM QA SUMMARY: {passed}/{len(results)} PASSED ===")
    sys.exit(0 if passed == len(results) else 1)


if __name__ == "__main__":
    main()
