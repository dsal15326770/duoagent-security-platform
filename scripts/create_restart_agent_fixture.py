#!/usr/bin/env python3
"""Create one signed client-agent result used to prove restart persistence."""

import argparse
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path


def request(base, method, path, token=None, body=None):
    headers = {"Accept": "application/json"}
    data = None
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base.rstrip("/") + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as response:
            raw = response.read()
            return response.status, json.loads(raw or b"{}")
    except urllib.error.HTTPError as error:
        raw = error.read()
        try:
            parsed = json.loads(raw or b"{}")
        except Exception:
            parsed = {"raw": raw.decode("utf-8", errors="replace")}
        return error.code, parsed


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:18080")
    parser.add_argument("--node-id", default="restart-persistence-node")
    parser.add_argument("--secret-output", required=True)
    parser.add_argument("--state-file", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    password = os.environ.get("CANJIAN_ADMIN_PASS", "")
    if not password:
        raise SystemExit("CANJIAN_ADMIN_PASS is required")
    code, login = request(args.base, "POST", "/api/auth/login", body={
        "username": "admin", "password": password
    })
    if code != 200 or not login.get("token"):
        raise SystemExit(f"admin login failed: HTTP {code}")
    token = login["token"]

    request(args.base, "DELETE", f"/api/agent-nodes/admin/nodes/{args.node_id}", token=token)
    code, node = request(args.base, "POST", "/api/agent-nodes/admin/nodes", token=token, body={
        "nodeId": args.node_id,
        "name": "Restart Persistence Verification Node",
        "osType": "WINDOWS",
    })
    if code != 200 or not node.get("nodeSecret"):
        raise RuntimeError(f"node registration failed: HTTP {code} {node}")
    secret = node["nodeSecret"]
    Path(args.secret_output).write_text(secret, encoding="utf-8")

    code, task = request(args.base, "POST", f"/api/agent-nodes/admin/nodes/{args.node_id}/tasks",
                         token=token, body={"actionType": "HEALTH_CHECK"})
    if code != 200 or not task.get("taskId"):
        raise RuntimeError(f"task dispatch failed: HTTP {code} {task}")

    env = os.environ.copy()
    env["CANJIAN_NODE_SECRET"] = secret
    client = Path(__file__).resolve().parent.parent / "client-agent" / "canjian_security_agent_client.py"
    completed = subprocess.run([
        sys.executable, str(client), "--server", args.base, "--node-id", args.node_id,
        "--state-file", args.state_file, "--once"
    ], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=45, env=env)
    if completed.returncode != 0 or "tasks_executed=1" not in completed.stdout:
        raise RuntimeError("client execution failed: " + (completed.stdout + completed.stderr)[-1000:])

    code, tasks = request(args.base, "GET", "/api/agent-nodes/admin/tasks", token=token)
    row = next((item for item in tasks if item.get("taskId") == task["taskId"]), None) if code == 200 else None
    if not row or row.get("status") != "COMPLETED" or not row.get("resultJson"):
        raise RuntimeError(f"completed result not persisted: HTTP {code} row={row}")

    summary = {
        "capturedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "nodeId": args.node_id,
        "taskId": task["taskId"],
        "actionType": row.get("actionType"),
        "status": row.get("status"),
        "resultBytes": len((row.get("resultJson") or "").encode("utf-8")),
        "evidencePath": row.get("evidencePath"),
        "evidenceSha256": row.get("evidenceSha256"),
        "clientStdout": completed.stdout.strip(),
        "secretOutput": args.secret_output,
        "secretsIncludedInSummary": False,
    }
    Path(args.output).write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
