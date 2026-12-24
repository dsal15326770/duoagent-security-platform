#!/usr/bin/env python3
"""Verify pre-restart JWT, account credentials and signed client heartbeat after restart."""

import argparse
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")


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
    parser.add_argument("--credentials", required=True)
    parser.add_argument("--pre-restart-token", required=True)
    parser.add_argument("--node-secret", required=True)
    parser.add_argument("--node-id", default="restart-persistence-node")
    parser.add_argument("--state-file", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    credentials = json.loads(Path(args.credentials).read_text(encoding="utf-8-sig"))
    token = Path(args.pre_restart_token).read_text(encoding="utf-8").strip()
    status, me = request(args.base, "GET", "/api/auth/me", token=token)
    token_survived = status == 200 and me.get("username") == "admin" and me.get("role") == "ADMIN"

    account_results = {}
    for account in credentials["accounts"]:
        status, login = request(args.base, "POST", "/api/auth/login", body={
            "username": account["username"], "password": account["password"]
        })
        login_token = login.get("token") if isinstance(login, dict) else None
        me_status, current = request(args.base, "GET", "/api/auth/me", token=login_token) if login_token else (0, {})
        account_results[account["username"]] = (
            status == 200 and me_status == 200
            and current.get("username") == account["username"]
            and current.get("role") == account["role"]
        )

    secret = Path(args.node_secret).read_text(encoding="utf-8").strip()
    env = os.environ.copy()
    env["CANJIAN_NODE_SECRET"] = secret
    client = Path(__file__).resolve().parent.parent / "client-agent" / "canjian_security_agent_client.py"
    completed = subprocess.run([
        sys.executable, str(client), "--server", args.base, "--node-id", args.node_id,
        "--state-file", args.state_file, "--once"
    ], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=45, env=env)
    agent_reconnected = completed.returncode == 0 and "ok=True" in completed.stdout

    result = {
        "capturedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "base": args.base,
        "preRestartJwtAccepted": token_survived,
        "accountsVerified": account_results,
        "agentReconnected": agent_reconnected,
        "agentStdout": completed.stdout.strip(),
        "agentStderr": completed.stderr.strip(),
        "allPassed": token_survived and all(account_results.values()) and agent_reconnected,
        "secretsIncludedInOutput": False,
    }
    Path(args.output).write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))
    raise SystemExit(0 if result["allPassed"] else 1)


if __name__ == "__main__":
    main()
