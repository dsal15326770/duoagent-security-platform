#!/usr/bin/env python3
"""Verify that a fresh 残剑多智能体安全检测平台 data directory starts without demo runs.

The script keeps all generated credentials, databases and logs in the explicitly
supplied QA directory. It never writes them into the source tree.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path


PROJECT_ROOT = Path(__file__).resolve().parents[1]


def request_json(url: str, *, method: str = "GET", payload: dict | None = None, token: str | None = None):
    body = None if payload is None else json.dumps(payload).encode("utf-8")
    headers = {"Accept": "application/json"}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=3) as response:
        raw = response.read().decode("utf-8")
        return response.status, json.loads(raw) if raw else None


def wait_ready(base_url: str, process: subprocess.Popen, timeout_seconds: int) -> bool:
    deadline = time.monotonic() + timeout_seconds
    while time.monotonic() < deadline:
        if process.poll() is not None:
            return False
        try:
            status, _ = request_json(f"{base_url}/api/auth/status")
            if status == 200:
                return True
        except (OSError, urllib.error.URLError, json.JSONDecodeError):
            pass
        time.sleep(0.5)
    return False


def read_bootstrap_password(path: Path) -> str:
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("password="):
            password = line.removeprefix("password=").strip()
            if password:
                return password
    raise RuntimeError(f"No password entry in {path}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--project", type=Path, default=PROJECT_ROOT)
    parser.add_argument("--skill-root", type=Path, required=True)
    parser.add_argument("--qa-dir", type=Path, required=True)
    parser.add_argument("--port", type=int, default=18081)
    parser.add_argument("--timeout", type=int, default=120)
    args = parser.parse_args()

    project = args.project.resolve()
    skill_root = args.skill_root.resolve()
    qa_dir = args.qa_dir.resolve()
    if project == qa_dir or project in qa_dir.parents:
        raise SystemExit("--qa-dir must be outside the source tree")
    if not skill_root.is_dir():
        raise SystemExit(f"Skill root does not exist: {skill_root}")

    jar = project / "backend" / "build" / "libs" / "canjian-multi-agent-security-platform-backend-1.0.0.jar"
    if not jar.is_file():
        raise SystemExit(f"Backend JAR is missing: {jar}")

    data_dir = qa_dir / "data"
    workspaces = data_dir / "workspaces"
    log_dir = data_dir / "logs"
    temp_dir = qa_dir / "tmp"
    for directory in (data_dir / "db", workspaces, log_dir, temp_dir):
        directory.mkdir(parents=True, exist_ok=True)

    env = os.environ.copy()
    env.update(
        {
            "CANJIAN_PORT": str(args.port),
            "CANJIAN_BIND_ADDRESS": "127.0.0.1",
            "CANJIAN_DATA_DIR": str(data_dir),
            "CANJIAN_DB_PATH": str(data_dir / "db" / "canjian_multi_agent_security_platform"),
            "CANJIAN_WORKSPACES_DIR": str(workspaces),
            "CANJIAN_LOG_FILE": str(log_dir / "backend.log"),
            "CANJIAN_SKILL_ROOT": str(skill_root),
            "CANJIAN_H2_CONSOLE": "false",
        }
    )
    env.pop("CANJIAN_ADMIN_PASSWORD", None)
    env.pop("CANJIAN_JWT_SECRET", None)

    creationflags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
    stdout_path = qa_dir / "stdout.log"
    stderr_path = qa_dir / "stderr.log"
    base_url = f"http://127.0.0.1:{args.port}"
    process: subprocess.Popen | None = None
    result: dict[str, object] = {
        "testedAt": datetime.now(timezone.utc).isoformat(),
        "qaDirectory": str(qa_dir),
        "baseUrl": base_url,
    }

    with stdout_path.open("wb") as stdout, stderr_path.open("wb") as stderr:
        try:
            process = subprocess.Popen(
                ["java", f"-Djava.io.tmpdir={temp_dir}", "-jar", str(jar)],
                cwd=project,
                env=env,
                stdout=stdout,
                stderr=stderr,
                creationflags=creationflags,
            )
            if not wait_ready(base_url, process, args.timeout):
                raise RuntimeError(f"Backend did not become ready; exit={process.poll()}")

            credential_file = data_dir / "admin-secrets" / "bootstrap-admin.txt"
            password = read_bootstrap_password(credential_file)
            _, login = request_json(
                f"{base_url}/api/auth/login",
                method="POST",
                payload={"username": "admin", "password": password},
            )
            token = login.get("token") if isinstance(login, dict) else None
            if not token:
                raise RuntimeError("Login did not return a token")

            runs_status, runs = request_json(f"{base_url}/api/runs", token=token)
            if not isinstance(runs, list):
                raise RuntimeError("Runs endpoint did not return a list")
            workspace_files = [path for path in workspaces.rglob("*") if path.is_file()]
            result.update(
                {
                    "backendHttpStatus": 200,
                    "bootstrapCredentialGenerated": credential_file.is_file(),
                    "adminLoginSucceeded": True,
                    "runsHttpStatus": runs_status,
                    "runCount": len(runs),
                    "workspaceFileCount": len(workspace_files),
                    "demoDataAbsent": len(runs) == 0 and len(workspace_files) == 0,
                    "projectDataDirectoryAbsent": not (project / "data").exists(),
                }
            )
        except Exception as exc:  # keep a machine-readable failure beside the logs
            result["error"] = f"{type(exc).__name__}: {exc}"
        finally:
            if process is not None:
                if os.name == "nt":
                    # Kill the exact QA process tree. Some Windows Java shims can leave
                    # the real JVM alive after their launcher process exits.
                    subprocess.run(
                        ["taskkill", "/PID", str(process.pid), "/T", "/F"],
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                        check=False,
                    )
                elif process.poll() is None:
                    process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=10)

    result_path = qa_dir / "clean-bootstrap-result.json"
    result_path.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result.get("demoDataAbsent") is True else 1


if __name__ == "__main__":
    sys.exit(main())
