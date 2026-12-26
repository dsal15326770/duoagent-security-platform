#!/usr/bin/env python3
"""Enumerate every Spring controller route and verify anonymous and cross-user isolation."""

import argparse
import json
import os
from pathlib import Path
import re
import time
import urllib.error
import urllib.parse
import urllib.request

PROJECT_ROOT = Path(__file__).resolve().parents[1]


METHOD_RE = re.compile(r"@(Get|Post|Put|Patch|Delete)Mapping(?:\(([^)]*)\))?")
CLASS_RE = re.compile(r"@RequestMapping\(\s*\"([^\"]*)\"")
PLACEHOLDER_RE = re.compile(r"\{([^}:]+)(?::[^}]+)?\}")


def join_path(base, child):
    value = "/" + "/".join(x.strip("/") for x in (base, child) if x and x.strip("/"))
    return value if value != "" else "/"


def enumerate_routes(controller_dir):
    routes = []
    for source in sorted(Path(controller_dir).glob("*Controller.java")):
        text = source.read_text(encoding="utf-8")
        class_match = CLASS_RE.search(text)
        if not class_match:
            continue
        base = class_match.group(1)
        method_matches = list(METHOD_RE.finditer(text))
        for index, match in enumerate(method_matches):
            args = match.group(2) or ""
            path_match = re.search(r'"([^"]*)"', args)
            child = path_match.group(1) if path_match else ""
            template = join_path(base, child)
            segment_end = method_matches[index + 1].start() if index + 1 < len(method_matches) else len(text)
            segment = text[match.end():segment_end]
            routes.append({
                "method": match.group(1).upper(),
                "template": template,
                "controller": source.name,
                "adminOnly": "authService.requireAdmin()" in segment
                    or "AuthContext.requireAdmin()" in segment
                    or template.startswith("/api/auth/users"),
            })
    return routes


def concrete_path(template, values=None):
    values = values or {}
    defaults = {
        "runId": "1", "id": "1", "agentId": "2", "cellId": "1",
        "nodeId": "node-x", "taskId": "NTASK-X", "findingId": "1",
        "modelId": "1", "executionId": "1",
    }
    def replace(match):
        name = match.group(1)
        return urllib.parse.quote(str(values.get(name, defaults.get(name, "1"))), safe="")
    return PLACEHOLDER_RE.sub(replace, template)


class Api:
    def __init__(self, base):
        self.base = base.rstrip("/")

    def request(self, method, path, token=None, body=None, timeout=12):
        headers = {"Accept": "application/json"}
        data = None
        if body is not None:
            data = json.dumps(body, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"
        if token:
            headers["Authorization"] = "Bearer " + token
        request = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=timeout) as response:
                raw = response.read(1024 * 1024)
                return response.status, self._json(raw)
        except urllib.error.HTTPError as error:
            return error.code, self._json(error.read(1024 * 1024))

    @staticmethod
    def _json(raw):
        try:
            return json.loads(raw or b"{}")
        except Exception:
            return {}

    def login(self, username, password):
        code, body = self.request("POST", "/api/auth/login", body={"username": username, "password": password})
        if code != 200 or not isinstance(body, dict) or not body.get("token"):
            raise RuntimeError(f"login failed for {username}: HTTP {code}")
        return body["token"]


def flatten_run(item):
    return item.get("run", item) if isinstance(item, dict) else {}


def cross_user_body(template, method):
    if method in {"GET", "DELETE"}:
        return None
    fixtures = {
        "/api/runs/{runId}/control-plane/c2/inspect": {
            "sessionPath": "sessions/test.json", "sessionId": "session-test",
            "planPath": "plans/test.json", "planId": "plan-test",
            "attestationPath": "attest/test.json", "buildId": "build-test", "operatorId": "operator-test",
        },
        "/api/runs/{runId}/control-plane/c2/enqueue": {
            "command": "PING", "operatorToken": "invalid-cross-user-token",
        },
        "/api/runs/{runId}/control-plane/c2/ack": {
            "commandId": "command-test", "operatorId": "operator-test", "nonce": "nonce-test",
            "status": "ACKNOWLEDGED", "operatorToken": "invalid-cross-user-token",
        },
        "/api/runs/{runId}/control-plane/c2/queue-action": {"action": "STATUS"},
        "/api/runs/{runId}/control-plane/c2/shell/dispatch": {
            "nodeId": "node-test", "command": "echo authorized-matrix", "authorizationConfirmed": True,
        },
        "/api/findings/{id}/qa-review": {
            "decision": "APPROVED", "comment": "Cross-user independent QA must be rejected.",
        },
    }
    return fixtures.get(template, {})


def admin_route_body(template, method):
    if method in {"GET", "DELETE"}:
        return None
    fixtures = {
        "/api/auth/users": {"username": "blocked-user", "displayName": "blocked", "password": "BlockedPass2026!", "role": "USER"},
        "/api/runs/import-workspace": {"workspaceDir": "I:/blocked-cross-role"},
        "/api/settings/models": {"name": "blocked", "provider": "OPENAI", "baseUrl": "https://api.example.invalid/v1", "modelId": "blocked"},
        "/api/settings/models/{id}": {"name": "blocked", "provider": "OPENAI", "baseUrl": "https://api.example.invalid/v1", "modelId": "blocked"},
        "/api/settings/models/test-draft": {"provider": "OPENAI", "baseUrl": "https://api.example.invalid/v1", "modelId": "blocked"},
        "/api/settings/proxies": {"name": "blocked", "protocol": "HTTP", "host": "127.0.0.1", "port": 8080},
        "/api/settings/proxies/{id}": {"name": "blocked", "protocol": "HTTP", "host": "127.0.0.1", "port": 8080},
        "/api/settings/proxies/test-draft": {"protocol": "HTTP", "host": "127.0.0.1", "port": 8080},
        "/api/settings/mcp": {"name": "blocked", "code": "blocked-mcp", "transportType": "STREAMABLE_HTTP", "endpointOrCommand": "https://example.invalid/mcp"},
        "/api/settings/mcp/{id}": {"name": "blocked", "code": "blocked-mcp", "transportType": "STREAMABLE_HTTP", "endpointOrCommand": "https://example.invalid/mcp"},
        "/api/agent-nodes/admin/nodes": {"nodeId": "blocked-node", "name": "blocked", "osType": "LINUX"},
        "/api/agent-nodes/admin/nodes/{nodeId}/tasks": {"actionType": "HEALTH_CHECK"},
        "/api/verifier/run": {"stage": "selfcheck"},
        "/api/findings/{id}/qa-review": {
            "decision": "APPROVED", "comment": "Ordinary users cannot perform independent QA.",
        },
    }
    return fixtures.get(template, {})


def run_matrix(args):
    routes = enumerate_routes(args.controllers)
    if len(routes) != args.expected_route_count:
        raise RuntimeError(f"route inventory drift: expected {args.expected_route_count}, observed {len(routes)}")
    api = Api(args.base)

    anonymous = []
    for route in routes:
        path = concrete_path(route["template"])
        body = None if route["method"] in {"GET", "DELETE"} else {}
        if route["template"] == "/api/auth/login":
            body = {"username": "anonymous-matrix", "password": "invalid-password"}
        code, _ = api.request(route["method"], path, body=body)
        expected = [200] if route["method"] == "GET" and route["template"] == "/api/auth/status" else [401]
        anonymous.append({**route, "path": path, "http": code, "expected": expected, "passed": code in expected})

    user_a = api.login(args.user_a, args.password_a)
    user_b = api.login(args.user_b, args.password_b)
    code, run_rows = api.request("GET", "/api/runs", user_a)
    runs = [flatten_run(item) for item in run_rows] if code == 200 and isinstance(run_rows, list) else []
    if not runs or not runs[0].get("id"):
        raise RuntimeError("user A needs at least one non-empty run fixture")
    run_id = runs[0]["id"]
    code, finding_rows = api.request("GET", "/api/findings", user_a)
    findings = finding_rows if code == 200 and isinstance(finding_rows, list) else []
    finding_id = next((row.get("id") for row in findings if isinstance(row, dict) and row.get("id")), None)

    cross_candidates = []
    for route in routes:
        values = {}
        selected = False
        if "{runId}" in route["template"]:
            values["runId"] = run_id
            selected = True
        elif route["controller"] == "RunController.java" and "{id}" in route["template"]:
            values["id"] = run_id
            selected = True
        elif finding_id and route["controller"] == "FindingController.java" and route["template"].startswith("/api/findings/{id}"):
            values["id"] = finding_id
            selected = True
        if selected:
            path = concrete_path(route["template"], values)
            if route["template"] == "/api/runs/{id}/workspace-file-content":
                path += "?path=scope.json"
            cross_candidates.append((route, path))

    manual_query_routes = [
        ({"method": "GET", "template": "/api/findings?runId={runId}", "controller": "FindingController.java"}, f"/api/findings?runId={run_id}"),
        ({"method": "GET", "template": "/api/verifier/history?runId={runId}", "controller": "VerifierController.java"}, f"/api/verifier/history?runId={run_id}"),
        ({"method": "GET", "template": "/api/dashboard/overview?runId={runId}", "controller": "DashboardController.java"}, f"/api/dashboard/overview?runId={run_id}"),
    ]
    cross_candidates.extend(manual_query_routes)

    cross_user = []
    seen = set()
    for route, path in cross_candidates:
        key = (route["method"], path)
        if key in seen:
            continue
        seen.add(key)
        body = cross_user_body(route["template"], route["method"])
        code, _ = api.request(route["method"], path, user_b, body=body)
        cross_user.append({**route, "path": path, "http": code, "expected": [403], "passed": code == 403})

    vertical_admin = []
    for route in routes:
        if not route["adminOnly"]:
            continue
        values = {"runId": run_id, "id": 1, "nodeId": "blocked-node", "taskId": "NTASK-BLOCKED"}
        path = concrete_path(route["template"], values)
        # Spring resolves required query parameters before entering the controller.
        # Supply a harmless value so this checks the actual admin authorization
        # branch rather than merely observing a missing-parameter HTTP 400.
        if route["method"] == "DELETE" and route["template"] == "/api/skill/files/content":
            path += "?path=__authorization_matrix_nonexistent__.md"
        body = admin_route_body(route["template"], route["method"])
        code, _ = api.request(route["method"], path, user_a, body=body)
        vertical_admin.append({**route, "path": path, "http": code, "expected": [403], "passed": code == 403})

    result = {
        "capturedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "base": args.base,
        "routeCount": len(routes),
        "anonymous": {
            "tested": len(anonymous),
            "passed": sum(1 for row in anonymous if row["passed"]),
            "failed": sum(1 for row in anonymous if not row["passed"]),
            "failures": [row for row in anonymous if not row["passed"]],
            "routes": anonymous,
        },
        "crossUser": {
            "fixtureOwner": args.user_a,
            "attackerUser": args.user_b,
            "runId": run_id,
            "findingId": finding_id,
            "tested": len(cross_user),
            "passed": sum(1 for row in cross_user if row["passed"]),
            "failed": sum(1 for row in cross_user if not row["passed"]),
            "failures": [row for row in cross_user if not row["passed"]],
            "routes": cross_user,
        },
        "verticalAdmin": {
            "attackerUser": args.user_a,
            "tested": len(vertical_admin),
            "passed": sum(1 for row in vertical_admin if row["passed"]),
            "failed": sum(1 for row in vertical_admin if not row["passed"]),
            "failures": [row for row in vertical_admin if not row["passed"]],
            "routes": vertical_admin,
        },
    }
    result["allPassed"] = (result["anonymous"]["failed"] == 0
                           and result["crossUser"]["failed"] == 0
                           and result["verticalAdmin"]["failed"] == 0)
    Path(args.output).parent.mkdir(parents=True, exist_ok=True)
    Path(args.output).write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({
        "routeCount": result["routeCount"],
        "anonymous": {k: result["anonymous"][k] for k in ("tested", "passed", "failed")},
        "crossUser": {k: result["crossUser"][k] for k in ("tested", "passed", "failed")},
        "verticalAdmin": {k: result["verticalAdmin"][k] for k in ("tested", "passed", "failed")},
        "allPassed": result["allPassed"],
        "output": args.output,
    }, ensure_ascii=False, indent=2))
    return 0 if result["allPassed"] else 1


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:18080")
    parser.add_argument(
        "--controllers",
        default=str(PROJECT_ROOT / "backend" / "src" / "main" / "java" / "com" / "canjian" / "multiagent" / "controller"),
    )
    parser.add_argument("--output", required=True)
    parser.add_argument("--expected-route-count", type=int, default=170)
    parser.add_argument("--user-a", default=os.environ.get("CANJIAN_QA_USER_A", ""))
    parser.add_argument("--password-a", default=os.environ.get("CANJIAN_QA_USER_A_PASS", ""))
    parser.add_argument("--user-b", default=os.environ.get("CANJIAN_QA_USER_B", ""))
    parser.add_argument("--password-b", default=os.environ.get("CANJIAN_QA_USER_B_PASS", ""))
    args = parser.parse_args()
    if not args.user_a or not args.user_b:
        parser.error("set CANJIAN_QA_USER_A and CANJIAN_QA_USER_B or pass both usernames explicitly")
    if args.user_a == args.user_b:
        parser.error("the two QA usernames must be different")
    if not args.password_a or not args.password_b:
        parser.error("set CANJIAN_QA_USER_A_PASS and CANJIAN_QA_USER_B_PASS or pass both passwords explicitly")
    raise SystemExit(run_matrix(args))


if __name__ == "__main__":
    main()
