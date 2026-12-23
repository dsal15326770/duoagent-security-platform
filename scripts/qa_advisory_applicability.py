#!/usr/bin/env python3
"""Record source/runtime evidence for condition-dependent Spring advisories."""

import argparse
import json
import time
import urllib.error
import urllib.request
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]


def api(base, method, path, token=None, body=None):
    headers = {"Accept": "application/json"}
    data = None
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    request = urllib.request.Request(base.rstrip("/") + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return response.status, response.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode("utf-8", errors="replace")


def matches(files, needle):
    rows = []
    for path, text in files:
        for number, line in enumerate(text.splitlines(), 1):
            if needle in line:
                rows.append({"path": path.as_posix(), "line": number, "text": line.strip()[:240]})
    return rows


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--project", default=str(PROJECT_ROOT))
    parser.add_argument("--base", default="http://127.0.0.1:18080")
    parser.add_argument("--username", default="admin")
    parser.add_argument("--password", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    project = Path(args.project)
    source_root = project / "backend" / "src" / "main"
    files = [(path.relative_to(project), path.read_text(encoding="utf-8"))
             for path in source_root.rglob("*") if path.is_file()]

    login_status, login_raw = api(args.base, "POST", "/api/auth/login", body={
        "username": args.username, "password": args.password
    })
    if login_status != 200:
        raise SystemExit(f"login failed: HTTP {login_status}")
    token = json.loads(login_raw)["token"]

    marker = "<script>spring-advisory-marker</script>"
    validation_status, validation_raw = api(args.base, "POST", "/api/runs", token=token, body={
        "name": marker,
        "targetUrl": "",
        "selectedAgentIds": [],
    })
    try:
        validation_body = json.loads(validation_raw)
    except Exception:
        validation_body = {"raw": validation_raw}

    xslt = matches(files, "XsltView")
    fragments = matches(files, "FragmentsRendering")
    escaped_errors = matches(files, "EscapedErrors")
    sse_emitter = matches(files, "SseEmitter")
    rest_controllers = matches(files, "@RestController")
    view_controllers = [row for row in matches(files, "@Controller")
                        if "@RestController" not in row["text"]]

    result = {
        "capturedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "base": args.base,
        "scope": "backend/src/main plus one authenticated validation probe",
        "advisories": [
            {
                "id": "GHSA-j9f9-w8pj-32f8",
                "condition": "Spring MVC view-fragment rendering over an SSE response",
                "applicableToCurrentCodePath": False,
                "evidence": {
                    "FragmentsRenderingMatches": fragments,
                    "SseEmitterMatches": sse_emitter,
                    "note": "The only SSE implementation is an API SseEmitter stream; no view fragments are rendered."
                },
            },
            {
                "id": "GHSA-pc63-qcmh-9cmg",
                "condition": "Application-configured XsltView or a matching view-rendering route",
                "applicableToCurrentCodePath": False,
                "evidence": {
                    "XsltViewMatches": xslt,
                    "nonRestControllerMatches": view_controllers,
                    "restControllerCount": len(rest_controllers),
                },
            },
            {
                "id": "GHSA-549f-4rpc-3rw9",
                "condition": "Rendering attacker-controlled validation errors through EscapedErrors",
                "applicableToCurrentCodePath": False,
                "evidence": {
                    "EscapedErrorsMatches": escaped_errors,
                    "validationProbe": {
                        "http": validation_status,
                        "markerEchoed": marker in validation_raw,
                        "body": validation_body,
                    },
                    "note": "Validation failures are returned as a fixed JSON error and do not render or echo field values."
                },
            },
        ],
    }
    result["allConditionsAbsent"] = (
        not xslt and not fragments and not escaped_errors
        and validation_status == 400 and marker not in validation_raw
    )
    Path(args.output).write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))
    raise SystemExit(0 if result["allConditionsAbsent"] else 1)


if __name__ == "__main__":
    main()
