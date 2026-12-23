#!/usr/bin/env python3
"""Capture stable platform and client-agent state for restart comparisons."""

import argparse
import hashlib
import json
import os
import time
import urllib.error
import urllib.request
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]


def request(base, method, path, token=None, body=None):
    headers = {"Accept": "application/json"}
    raw = None
    if body is not None:
        raw = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base.rstrip("/") + path, data=raw, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as response:
            content = response.read()
            return response.status, json.loads(content or b"{}")
    except urllib.error.HTTPError as error:
        content = error.read()
        try:
            parsed = json.loads(content or b"{}")
        except Exception:
            parsed = {"raw": content.decode("utf-8", errors="replace")}
        return error.code, parsed


def canonical_hash(value):
    raw = json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
    return hashlib.sha256(raw).hexdigest()


def select(item, keys):
    return {key: item.get(key) for key in keys}


def workspace_summary(root):
    manifest = []
    if root.is_dir():
        for path in sorted(root.rglob("*")):
            if not path.is_file():
                continue
            digest = hashlib.sha256()
            with path.open("rb") as handle:
                for block in iter(lambda: handle.read(1024 * 1024), b""):
                    digest.update(block)
            manifest.append({
                "path": path.relative_to(root).as_posix(),
                "bytes": path.stat().st_size,
                "sha256": digest.hexdigest(),
            })
    return {
        "fileCount": len(manifest),
        "totalBytes": sum(row["bytes"] for row in manifest),
        "manifestSha256": canonical_hash(manifest),
        "manifest": manifest,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:18080")
    parser.add_argument("--username", default="admin")
    parser.add_argument("--output", required=True)
    parser.add_argument("--workspaces", default=str(PROJECT_ROOT / "data" / "workspaces"))
    parser.add_argument("--token-output")
    args = parser.parse_args()

    password = os.environ.get("DUOAGENT_ADMIN_PASS", "")
    if not password:
        raise SystemExit("DUOAGENT_ADMIN_PASS is required")
    status, login = request(args.base, "POST", "/api/auth/login", body={
        "username": args.username, "password": password
    })
    if status != 200 or not isinstance(login, dict) or not login.get("token"):
        raise SystemExit(f"login failed: HTTP {status}")
    token = login["token"]

    endpoints = {
        "runs": "/api/runs",
        "findings": "/api/findings",
        "nodes": "/api/agent-nodes/admin/nodes",
        "tasks": "/api/agent-nodes/admin/tasks",
        "users": "/api/auth/users",
        "verifiers": "/api/verifier/history",
        "models": "/api/settings/models",
        "proxies": "/api/settings/proxies",
        "mcp": "/api/settings/mcp",
    }
    raw = {}
    for name, path in endpoints.items():
        code, body = request(args.base, "GET", path, token=token)
        if code != 200 or not isinstance(body, list):
            raise SystemExit(f"snapshot endpoint failed: {path} -> HTTP {code}")
        raw[name] = body

    runs = []
    for wrapper in raw["runs"]:
        run = wrapper.get("run", wrapper)
        row = select(run, ["id", "runCode", "name", "status", "ownerUserId", "workspacePath"])
        row.update(select(wrapper, ["findingCount", "ledgerCount", "activatedAgents", "completedAgents"]))
        runs.append(row)
    findings = [select(row, ["id", "runId", "title", "severity", "status", "verificationStatus", "evidenceHash"])
                for row in raw["findings"]]
    nodes = [select(row, ["nodeId", "name", "osType", "status", "quarantined", "authorizedRunId"])
             for row in raw["nodes"]]
    tasks = []
    for row in raw["tasks"]:
        selected = select(row, ["taskId", "nodeId", "actionType", "status", "evidencePath", "evidenceSha256"])
        selected["resultSha256"] = hashlib.sha256(str(row.get("resultJson") or "").encode("utf-8")).hexdigest()
        tasks.append(selected)
    users = [select(row, ["id", "username", "role", "enabled"]) for row in raw["users"]]
    verifiers = [select(row, ["id", "runId", "stage", "status", "totalSteps", "passedSteps"])
                 for row in raw["verifiers"]]
    configs = {
        "models": [select(row, ["id", "name", "provider", "modelId", "enabled", "defaultConfig"]) for row in raw["models"]],
        "proxies": [select(row, ["id", "name", "protocol", "host", "port", "enabled", "defaultConfig"]) for row in raw["proxies"]],
        "mcp": [select(row, ["id", "name", "code", "transportType", "endpointOrCommand", "enabled"]) for row in raw["mcp"]],
    }

    stable = {
        "runs": sorted(runs, key=lambda row: row.get("id") or 0),
        "findings": sorted(findings, key=lambda row: row.get("id") or 0),
        "nodes": sorted(nodes, key=lambda row: row.get("nodeId") or ""),
        "tasks": sorted(tasks, key=lambda row: row.get("taskId") or ""),
        "users": sorted(users, key=lambda row: row.get("id") or 0),
        "verifiers": sorted(verifiers, key=lambda row: row.get("id") or 0),
        "configs": configs,
        "workspaces": workspace_summary(Path(args.workspaces)),
    }
    output = {
        "capturedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "base": args.base,
        "counts": {name: len(value) for name, value in stable.items() if isinstance(value, list)},
        "workspaceFileCount": stable["workspaces"]["fileCount"],
        "stableDigest": canonical_hash(stable),
        "stable": stable,
    }
    Path(args.output).write_text(json.dumps(output, ensure_ascii=False, indent=2), encoding="utf-8")
    if args.token_output:
        Path(args.token_output).write_text(token, encoding="utf-8")
    print(json.dumps({
        "capturedAt": output["capturedAt"],
        "counts": output["counts"],
        "workspaceFileCount": output["workspaceFileCount"],
        "stableDigest": output["stableDigest"],
        "output": args.output,
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
