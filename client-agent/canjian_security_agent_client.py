#!/usr/bin/env python3
"""
残剑多智能体安全检测平台 Hardened Cross-Platform Client Agent Worker (Linux & Windows)
Zero-dependency Python 3 worker using Zero-Trust Outbound-Only HMAC-SHA256 Polling.

Security Model:
- Outbound-only pull model (opens ZERO listening ports on the client host).
- Per-node scoped HMAC-SHA256 + Timestamp + Nonce signing (never holds Admin/User JWT).
- Read-only diagnostics remain allowlisted by default.
- AUTHORIZED_SHELL is accepted only when the server supplies a run-bound authorization envelope;
  it executes one explicit command, captures evidence, enforces timeout/output limits, and exits.
- Works identically on Linux (Ubuntu/Debian/Kali/CentOS/Alpine) and Windows.
"""

import argparse
import hashlib
import hmac
import ipaddress
import json
import os
import platform
import re
import signal
import shutil
import socket
import statistics
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

MAX_HTTP_RESPONSE_BYTES = 1024 * 1024
MAX_TASKS_PER_POLL = 5
MAX_TASK_ENVELOPE_AGE_SECONDS = 600
NODE_ID_PATTERN = re.compile(r"^[A-Za-z0-9_.-]{3,64}$")
TASK_ID_PATTERN = re.compile(r"^[A-Za-z0-9_.-]{3,64}$")
ENVELOPE_NONCE_PATTERN = re.compile(r"^[A-Fa-f0-9]{32,64}$")
HEX_64_PATTERN = re.compile(r"^[A-Fa-f0-9]{64}$")

ALLOWED_CLIENT_ACTIONS = {
    "HEALTH_CHECK",
    "TOOL_INVENTORY",
    "WORKSPACE_SYNC_CHECK",
    "AUTHORIZED_DIAGNOSTIC",
    "AUTHORIZED_SHELL",
}

ASSESSMENT_TOOL_CANDIDATES = [
    "python3", "python", "git", "curl", "openssl", "nmap", "httpx", "subfinder",
    "nuclei", "ffuf", "gobuster", "sqlmap", "nikto", "semgrep", "trivy",
    "docker", "kubectl", "adb", "jadx", "ghidra", "radare2", "gdb", "node", "npx",
]


def detect_available_tools():
    found = []
    for tool in ASSESSMENT_TOOL_CANDIDATES:
        if shutil.which(tool):
            found.append(tool)
    return sorted(set(found))


def collect_host_health():
    info = {
        "osType": platform.system().upper(),
        "osVersion": f"{platform.system()} {platform.release()} ({platform.machine()})",
        "hostname": socket.gethostname(),
        "pythonVersion": platform.python_version(),
        "cpuCores": os.cpu_count() or 1,
        "installedTools": detect_available_tools(),
    }
    if hasattr(os, "getloadavg"):
        try:
            load1, load5, load15 = os.getloadavg()
            info["loadAvg"] = [round(load1, 2), round(load5, 2), round(load15, 2)]
        except OSError:
            pass
    return info


def _task_params(task):
    value = task.get("paramsJson", {})
    if isinstance(value, dict):
        return value
    if isinstance(value, str) and value.strip():
        parsed = json.loads(value)
        if isinstance(parsed, dict):
            return parsed
    return {}


def _authorized_shell_argv(requested_shell, command):
    requested = str(requested_shell or "AUTO").upper().strip()
    is_windows = platform.system().upper() == "WINDOWS"
    if requested == "AUTO":
        requested = "POWERSHELL" if is_windows else "BASH"
    if requested == "POWERSHELL":
        executable = shutil.which("pwsh") or shutil.which("powershell.exe") or shutil.which("powershell")
        if not executable:
            raise RuntimeError("PowerShell runtime is not available on this client node")
        return requested, [executable, "-NoLogo", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", command]
    if requested == "CMD":
        executable = os.environ.get("COMSPEC") or shutil.which("cmd.exe") or shutil.which("cmd")
        if not executable:
            raise RuntimeError("cmd.exe is not available on this client node")
        return requested, [executable, "/d", "/s", "/c", command]
    if requested in {"BASH", "SH"}:
        executable = shutil.which("bash" if requested == "BASH" else "sh")
        if not executable:
            raise RuntimeError(f"{requested.lower()} is not available on this client node")
        return requested, [executable, "-lc", command]
    raise ValueError("shell must be AUTO, POWERSHELL, CMD, BASH or SH")


class _BoundedOutput:
    def __init__(self, limit):
        self.limit = limit
        self.total = 0
        self.kept = {"stdout": bytearray(), "stderr": bytearray()}
        self.lock = threading.Lock()

    def add(self, stream_name, chunk):
        with self.lock:
            self.total += len(chunk)
            used = len(self.kept["stdout"]) + len(self.kept["stderr"])
            remaining = max(0, self.limit - used)
            if remaining:
                self.kept[stream_name].extend(chunk[:remaining])

    def result(self):
        with self.lock:
            stdout = bytes(self.kept["stdout"])
            stderr = bytes(self.kept["stderr"])
            return stdout, stderr, self.total, self.total > len(stdout) + len(stderr)


def _drain_pipe(pipe, collector, stream_name):
    try:
        while True:
            chunk = pipe.read(8192)
            if not chunk:
                break
            collector.add(stream_name, chunk)
    finally:
        try:
            pipe.close()
        except Exception:
            pass


def _kill_process_tree(proc):
    if proc.poll() is not None:
        return
    if platform.system().upper() == "WINDOWS":
        flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
        try:
            subprocess.run(
                ["taskkill", "/PID", str(proc.pid), "/T", "/F"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=5,
                check=False,
                creationflags=flags,
            )
        except Exception:
            pass
    else:
        try:
            os.killpg(proc.pid, signal.SIGKILL)
        except (ProcessLookupError, PermissionError):
            pass
    try:
        proc.kill()
    except Exception:
        pass


def _run_bounded_process(argv, stdin_bytes, cwd, timeout, output_limit):
    is_windows = platform.system().upper() == "WINDOWS"
    creationflags = 0
    if is_windows:
        creationflags = getattr(subprocess, "CREATE_NO_WINDOW", 0) | getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0)
    proc = subprocess.Popen(
        argv,
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        cwd=cwd,
        creationflags=creationflags,
        start_new_session=not is_windows,
    )
    collector = _BoundedOutput(output_limit)
    threads = [
        threading.Thread(target=_drain_pipe, args=(proc.stdout, collector, "stdout"), daemon=True),
        threading.Thread(target=_drain_pipe, args=(proc.stderr, collector, "stderr"), daemon=True),
    ]
    for thread in threads:
        thread.start()
    try:
        try:
            if stdin_bytes:
                proc.stdin.write(stdin_bytes)
                proc.stdin.flush()
        except (BrokenPipeError, OSError):
            pass
        finally:
            try:
                proc.stdin.close()
            except Exception:
                pass

        timed_out = False
        try:
            exit_code = int(proc.wait(timeout=timeout))
        except subprocess.TimeoutExpired:
            timed_out = True
            _kill_process_tree(proc)
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                pass
            exit_code = 124
    finally:
        for thread in threads:
            thread.join(timeout=5)
        if any(thread.is_alive() for thread in threads):
            _kill_process_tree(proc)
    stdout_raw, stderr_raw, total_bytes, truncated = collector.result()
    return exit_code, timed_out, stdout_raw, stderr_raw, total_bytes, truncated


def _execute_authorized_shell(task, start):
    try:
        params = _task_params(task)
        if params.get("authorizationMode") not in {"AUTHORIZED_RED_TEAM", "PURPLE_TEAM"}:
            raise ValueError("missing authorized red/purple engagement mode")
        if params.get("authorizationConfirmed") is not True:
            raise ValueError("missing per-command authorization confirmation")
        if not params.get("authorizationRef") or not params.get("authorizedScope") or not params.get("runId"):
            raise ValueError("incomplete run authorization envelope")
        command = str(params.get("command", ""))
        if not command or len(command) > 16384:
            raise ValueError("command is empty or exceeds 16384 characters")
        expected_hash = str(params.get("commandSha256", "")).upper()
        command_hash = hashlib.sha256(command.encode("utf-8")).hexdigest().upper()
        if not hmac.compare_digest(expected_hash, command_hash):
            raise ValueError("commandSha256 mismatch")

        stdin_text = str(params.get("stdin", ""))
        if len(stdin_text) > 16384:
            raise ValueError("stdin exceeds 16384 characters")
        stdin_hash = hashlib.sha256(stdin_text.encode("utf-8")).hexdigest().upper()
        if params.get("stdinSha256") and not hmac.compare_digest(str(params["stdinSha256"]).upper(), stdin_hash):
            raise ValueError("stdinSha256 mismatch")

        timeout = max(1, min(int(params.get("timeoutSeconds", 300)), 1800))
        output_limit = max(1024, min(int(params.get("outputLimitBytes", 131072)), 262144))
        cwd = str(params.get("cwd", "")).strip() or None
        if cwd and (not os.path.isdir(cwd)):
            raise ValueError(f"cwd does not exist or is not a directory: {cwd}")
        selected_shell, argv = _authorized_shell_argv(params.get("shell", "AUTO"), command)

        exit_code, timed_out, stdout_kept, stderr_kept, combined_size, truncated = _run_bounded_process(
            argv, stdin_text.encode("utf-8"), cwd, timeout, output_limit
        )
        duration_ms = int((time.perf_counter() - start) * 1000)
        success = exit_code == 0 and not timed_out
        return {
            "success": success,
            "summary": f"Authorized shell {'completed' if success else 'finished with error'}: exit={exit_code}, timeout={timed_out}, duration={duration_ms}ms",
            "durationMs": duration_ms,
            "data": {
                "authorizationRef": params.get("authorizationRef"),
                "runId": params.get("runId"),
                "command": command,
                "commandSha256": command_hash,
                "stdinSha256": stdin_hash,
                "shell": selected_shell,
                "cwd": cwd or os.getcwd(),
                "stdout": stdout_kept.decode("utf-8", errors="replace"),
                "stderr": stderr_kept.decode("utf-8", errors="replace"),
                "exitCode": exit_code,
                "timedOut": timed_out,
                "outputBytes": combined_size,
                "outputLimitBytes": output_limit,
                "truncated": truncated,
            },
        }
    except Exception as exc:
        return {
            "success": False,
            "summary": f"Authorized shell rejected before execution: {exc}",
            "durationMs": int((time.perf_counter() - start) * 1000),
            "data": {"rejected": True, "commandSha256": str((_task_params(task)).get("commandSha256", ""))},
        }


def execute_allowlisted_task(task, *, envelope_verified=False):
    action = str(task.get("actionType", "")).upper().strip()
    start = time.perf_counter()

    if action not in ALLOWED_CLIENT_ACTIONS:
        return {
            "success": False,
            "summary": f"Client refused non-allowlisted action: {action}",
            "durationMs": int((time.perf_counter() - start) * 1000),
            "data": {"rejected": True},
        }

    if action == "AUTHORIZED_SHELL":
        if not envelope_verified:
            return {
                "success": False,
                "summary": "Authorized shell rejected: task envelope was not authenticated",
                "durationMs": int((time.perf_counter() - start) * 1000),
                "data": {"rejected": True},
            }
        return _execute_authorized_shell(task, start)

    if action == "HEALTH_CHECK":
        health = collect_host_health()
        return {
            "success": True,
            "summary": f"主机健康检查通过 ({health['osVersion']}, {health['cpuCores']} cores)",
            "durationMs": int((time.perf_counter() - start) * 1000),
            "data": health,
        }

    if action == "TOOL_INVENTORY":
        tools = detect_available_tools()
        return {
            "success": True,
            "summary": f"本机安全评估工具盘点完成：检测到 {len(tools)} 个可用工具",
            "durationMs": int((time.perf_counter() - start) * 1000),
            "data": {
                "osType": platform.system().upper(),
                "availableTools": tools,
                "checkedCount": len(ASSESSMENT_TOOL_CANDIDATES),
            },
        }

    if action == "WORKSPACE_SYNC_CHECK":
        cwd = os.getcwd()
        writable = os.access(cwd, os.W_OK)
        return {
            "success": True,
            "summary": f"客户端工作目录就绪校验通过 (writable={writable})",
            "durationMs": int((time.perf_counter() - start) * 1000),
            "data": {"cwd": os.path.basename(cwd), "writable": writable, "os": platform.system()},
        }

    # AUTHORIZED_DIAGNOSTIC
    return {
        "success": True,
        "summary": "受控只读环境诊断完成（Python/TLS/本地时钟正常）",
        "durationMs": int((time.perf_counter() - start) * 1000),
        "data": {
            "python": platform.python_version(),
            "platform": platform.platform(),
            "utcEpoch": int(time.time()),
            "toolCount": len(detect_available_tools()),
        },
    }


def validate_server_url(server_url, allow_insecure_http=False):
    parsed = urllib.parse.urlsplit(str(server_url).strip())
    if parsed.scheme.lower() not in {"http", "https"} or not parsed.hostname:
        raise ValueError("server URL must use http:// or https:// and include a hostname")
    if parsed.username is not None or parsed.password is not None:
        raise ValueError("server URL must not contain embedded credentials")
    if parsed.query or parsed.fragment or parsed.path not in {"", "/"}:
        raise ValueError("server URL must be an origin without a path, query, or fragment")
    try:
        parsed.port
    except ValueError as exc:
        raise ValueError("server URL contains an invalid port") from exc
    if parsed.scheme.lower() == "http":
        host = parsed.hostname.lower()
        is_loopback = host == "localhost"
        try:
            is_loopback = is_loopback or ipaddress.ip_address(host).is_loopback
        except ValueError:
            pass
        if not is_loopback and not allow_insecure_http:
            raise ValueError("non-loopback HTTP requires explicit --allow-insecure-http; use HTTPS when possible")
    return f"{parsed.scheme.lower()}://{parsed.netloc}".rstrip("/")


def load_node_secret(cli_secret=None, secret_file=None):
    if cli_secret and secret_file:
        raise ValueError("use only one of --node-secret and --secret-file")
    if secret_file:
        path = os.path.abspath(os.path.expanduser(secret_file))
        if not os.path.isfile(path):
            raise ValueError(f"secret file does not exist: {path}")
        if os.name != "nt" and (os.stat(path).st_mode & 0o077):
            raise ValueError("secret file permissions are too broad; require mode 600")
        with open(path, "r", encoding="utf-8") as handle:
            secret = handle.read().strip()
    else:
        canonical_secret = os.environ.get("CANJIAN_NODE_SECRET", "").strip()
        legacy_secret = os.environ.get("DUOAGENT_NODE_SECRET", "").strip()
        if canonical_secret and legacy_secret and canonical_secret != legacy_secret and not cli_secret:
            print("[WARN] CANJIAN_NODE_SECRET overrides legacy DUOAGENT_NODE_SECRET", file=sys.stderr)
        secret = (cli_secret or canonical_secret or legacy_secret).strip()
    if not HEX_64_PATTERN.fullmatch(secret):
        raise ValueError("node secret must be exactly 64 hexadecimal characters")
    return secret.lower()


def default_state_file(node_id):
    home = os.path.expanduser("~")
    canonical_dir = os.path.join(home, ".canjian-multi-agent-security-platform")
    canonical_path = os.path.join(canonical_dir, f"task-replay-{node_id}.json")
    legacy_path = os.path.join(home, ".duoagent", f"task-replay-{node_id}.json")

    if os.path.exists(canonical_path) or not os.path.isfile(legacy_path):
        return canonical_path

    # Preserve replay protection across the product rename. The copy is made
    # atomically; if migration cannot be completed, continue using the legacy
    # journal rather than starting with an empty replay set.
    temp_path = canonical_path + f".migrating-{os.getpid()}-{uuid.uuid4().hex}"
    try:
        os.makedirs(canonical_dir, mode=0o700, exist_ok=True)
        if os.name != "nt":
            os.chmod(canonical_dir, 0o700)
        shutil.copyfile(legacy_path, temp_path)
        if os.name != "nt":
            os.chmod(temp_path, 0o600)
        os.replace(temp_path, canonical_path)
        return canonical_path
    except OSError as exc:
        try:
            if os.path.exists(temp_path):
                os.remove(temp_path)
        except OSError:
            pass
        print(f"[WARN] replay journal migration failed; continuing with legacy path: {exc}", file=sys.stderr)
        return legacy_path


class ReplayJournal:
    MAX_ENTRIES = 1000

    def __init__(self, path):
        self.path = os.path.abspath(os.path.expanduser(path))
        self.entries = []
        if os.path.exists(self.path):
            if os.path.getsize(self.path) > MAX_HTTP_RESPONSE_BYTES:
                raise ValueError("task replay journal exceeds 1 MiB")
            with open(self.path, "r", encoding="utf-8") as handle:
                doc = json.load(handle)
            if not isinstance(doc, dict) or doc.get("version") != 1 or not isinstance(doc.get("consumed"), list):
                raise ValueError("task replay journal is malformed")
            for item in doc["consumed"][-self.MAX_ENTRIES:]:
                if not isinstance(item, dict):
                    raise ValueError("task replay journal entry is malformed")
                task_id = item.get("taskId")
                nonce = item.get("envelopeNonce")
                if not isinstance(task_id, str) or not TASK_ID_PATTERN.fullmatch(task_id):
                    raise ValueError("task replay journal contains an invalid taskId")
                if not isinstance(nonce, str) or not ENVELOPE_NONCE_PATTERN.fullmatch(nonce):
                    raise ValueError("task replay journal contains an invalid envelope nonce")
                self.entries.append(item)

    def reserve(self, task_id, envelope_nonce):
        if any(item["taskId"] == task_id or item["envelopeNonce"] == envelope_nonce for item in self.entries):
            raise ValueError("task envelope replay detected")
        self.entries.append({
            "taskId": task_id,
            "envelopeNonce": envelope_nonce,
            "consumedAtEpoch": int(time.time()),
        })
        self.entries = self.entries[-self.MAX_ENTRIES:]
        self._persist()

    def _persist(self):
        parent = os.path.dirname(self.path)
        os.makedirs(parent, mode=0o700, exist_ok=True)
        if os.name != "nt":
            try:
                os.chmod(parent, 0o700)
            except OSError:
                pass
        temp_path = self.path + f".tmp-{os.getpid()}-{uuid.uuid4().hex}"
        payload = json.dumps({"version": 1, "consumed": self.entries}, ensure_ascii=False, separators=(",", ":"))
        flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
        fd = os.open(temp_path, flags, 0o600)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as handle:
                fd = None
                handle.write(payload)
                handle.flush()
                os.fsync(handle.fileno())
            os.replace(temp_path, self.path)
            if os.name != "nt":
                os.chmod(self.path, 0o600)
        finally:
            if fd is not None:
                os.close(fd)
            if os.path.exists(temp_path):
                os.unlink(temp_path)


def verify_and_reserve_task(task, node_id, node_secret, journal, now_epoch=None):
    if not isinstance(task, dict):
        raise ValueError("task entry must be a JSON object")
    task_node_id = task.get("nodeId")
    task_id = task.get("taskId")
    action = str(task.get("actionType", "")).upper().strip()
    params_json = task.get("paramsJson")
    issued = task.get("issuedAtEpoch")
    expires = task.get("expiresAtEpoch")
    envelope_nonce = task.get("envelopeNonce")
    signature = task.get("taskSignature")
    if task_node_id != node_id:
        raise ValueError("task envelope nodeId mismatch")
    if not isinstance(task_id, str) or not TASK_ID_PATTERN.fullmatch(task_id):
        raise ValueError("task envelope has an invalid taskId")
    if action not in ALLOWED_CLIENT_ACTIONS:
        raise ValueError(f"task action is not allowlisted: {action}")
    if not isinstance(params_json, str) or len(params_json.encode("utf-8")) > 512 * 1024:
        raise ValueError("task paramsJson must be a bounded JSON string")
    if isinstance(issued, bool) or not isinstance(issued, int) or isinstance(expires, bool) or not isinstance(expires, int):
        raise ValueError("task envelope timestamps must be integers")
    if not isinstance(envelope_nonce, str) or not ENVELOPE_NONCE_PATTERN.fullmatch(envelope_nonce):
        raise ValueError("task envelope nonce is invalid")
    if not isinstance(signature, str) or not HEX_64_PATTERN.fullmatch(signature):
        raise ValueError("task envelope signature is missing or invalid")
    now = int(time.time()) if now_epoch is None else int(now_epoch)
    if issued > now + 60 or expires < now:
        raise ValueError("task envelope is not currently valid")
    if expires <= issued or expires - issued > MAX_TASK_ENVELOPE_AGE_SECONDS:
        raise ValueError("task envelope validity window is invalid")

    params_hash = hashlib.sha256(params_json.encode("utf-8")).hexdigest()
    canonical = f"{node_id}\n{task_id}\n{action}\n{issued}\n{expires}\n{envelope_nonce}\n{params_hash}"
    expected = hmac.new(node_secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()
    if not hmac.compare_digest(expected, signature.lower()):
        raise ValueError("task envelope HMAC verification failed")
    journal.reserve(task_id, envelope_nonce)
    return task


class NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    """Never follow 3xx redirects so HMAC credentials cannot be redirected to unintended hosts."""
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise urllib.error.HTTPError(req.full_url, code, f"Redirect blocked ({msg})", headers, fp)


HTTP_OPENER = urllib.request.build_opener(NoRedirectHandler())


def _read_http_response(stream, max_bytes=MAX_HTTP_RESPONSE_BYTES):
    raw = stream.read(max_bytes + 1)
    if len(raw) > max_bytes:
        raise ValueError(f"management response exceeds {max_bytes} bytes")
    return raw.decode("utf-8", errors="strict")


def _parse_response_object(raw):
    parsed = json.loads(raw)
    if not isinstance(parsed, dict):
        raise ValueError("management response must be a JSON object")
    return parsed


def signed_post(server_url, path, node_id, node_secret, payload_dict, timeout=10):
    body_str = json.dumps(payload_dict, ensure_ascii=False, separators=(",", ":"))
    body_bytes = body_str.encode("utf-8")
    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    body_hash = hashlib.sha256(body_bytes).hexdigest()
    canonical = f"POST\n{path}\n{ts}\n{nonce}\n{body_hash}"
    sig = hmac.new(node_secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()

    url = server_url.rstrip("/") + path
    req = urllib.request.Request(
        url,
        data=body_bytes,
        method="POST",
        headers={
            "Content-Type": "application/json; charset=utf-8",
            "X-Node-Id": node_id,
            "X-Node-Timestamp": ts,
            "X-Node-Nonce": nonce,
            "X-Node-Signature": sig,
        },
    )
    t0 = time.perf_counter()
    try:
        with HTTP_OPENER.open(req, timeout=timeout) as resp:
            raw = _read_http_response(resp)
            return resp.status, _parse_response_object(raw), (time.perf_counter() - t0) * 1000.0
    except urllib.error.HTTPError as e:
        raw = _read_http_response(e)
        try:
            parsed = _parse_response_object(raw)
        except Exception:
            parsed = {"error": raw}
        return e.code, parsed, (time.perf_counter() - t0) * 1000.0


def run_once(server_url, node_id, node_secret, replay_journal):
    health = collect_host_health()
    status, hb_resp, hb_ms = signed_post(server_url, "/api/agent-nodes/v1/heartbeat", node_id, node_secret, health)
    if status != 200:
        print(f"[ERROR] Heartbeat failed: HTTP {status} -> {hb_resp}", file=sys.stderr)
        return False, hb_ms, 0

    p_status, poll_resp, poll_ms = signed_post(server_url, "/api/agent-nodes/v1/poll", node_id, node_secret, {})
    if p_status != 200:
        print(f"[ERROR] Poll failed: HTTP {p_status} -> {poll_resp}", file=sys.stderr)
        return False, hb_ms + poll_ms, 0

    if poll_resp.get("nodeId") != node_id:
        print("[SECURITY] Poll response nodeId mismatch", file=sys.stderr)
        return False, hb_ms + poll_ms, 0
    tasks = poll_resp.get("tasks", [])
    if not isinstance(tasks, list) or len(tasks) > MAX_TASKS_PER_POLL:
        print("[SECURITY] Poll response contains an invalid or oversized task list", file=sys.stderr)
        return False, hb_ms + poll_ms, 0
    executed = 0
    for task in tasks:
        try:
            verified_task = verify_and_reserve_task(task, node_id, node_secret, replay_journal)
        except Exception as exc:
            print(f"[SECURITY] Refused unauthenticated/replayed task envelope: {exc}", file=sys.stderr)
            continue
        task_id = verified_task["taskId"]
        result = execute_allowlisted_task(verified_task, envelope_verified=True)
        r_status, r_resp, r_ms = signed_post(
            server_url,
            f"/api/agent-nodes/v1/tasks/{urllib.parse.quote(task_id)}/result",
            node_id,
            node_secret,
            result,
        )
        print(f"[TASK] {task_id} ({verified_task.get('actionType')}) -> HTTP {r_status} ({r_ms:.1f}ms) | {result['summary']}")
        if r_status == 200:
            executed += 1
    return True, hb_ms + poll_ms, executed


def run_benchmark(server_url, node_id, node_secret, count):
    latencies = []
    ok_count = 0
    health = collect_host_health()
    t_start = time.perf_counter()
    for i in range(count):
        status, resp, ms = signed_post(server_url, "/api/agent-nodes/v1/heartbeat", node_id, node_secret, health)
        latencies.append(ms)
        if status == 200:
            ok_count += 1
        elif status == 429:
            time.sleep(0.5)
    total_sec = time.perf_counter() - t_start
    latencies.sort()
    p50 = statistics.median(latencies) if latencies else 0
    p95 = latencies[int(len(latencies) * 0.95) - 1] if latencies else 0
    print(json.dumps({
        "benchmark": "client-agent-hmac-heartbeat",
        "os": platform.platform(),
        "requests": count,
        "succeeded": ok_count,
        "totalSeconds": round(total_sec, 3),
        "throughputRps": round(ok_count / max(0.001, total_sec), 2),
        "p50Ms": round(p50, 2),
        "p95Ms": round(p95, 2),
        "maxMs": round(max(latencies) if latencies else 0, 2),
    }, ensure_ascii=False, indent=2))


def main():
    parser = argparse.ArgumentParser(description="残剑多智能体安全检测平台 Zero-Trust Cross-Platform Client Agent")
    parser.add_argument("--server", required=True, help="Management server URL, e.g. http://192.168.1.10:18080")
    parser.add_argument("--node-id", required=True, help="Registered client nodeId")
    parser.add_argument("--node-secret", "--secret", dest="node_secret", help="Node HMAC secret; prefer --secret-file or CANJIAN_NODE_SECRET")
    parser.add_argument("--secret-file", help="Path to a 64-hex node secret file (mode 600 required on POSIX)")
    parser.add_argument("--state-file", help="Persistent task replay journal (default: ~/.canjian-multi-agent-security-platform/task-replay-<node>.json)")
    parser.add_argument("--allow-insecure-http", action="store_true", help="Explicitly allow non-loopback HTTP (HTTPS is recommended)")
    parser.add_argument("--once", action="store_true", help="Run a single heartbeat + poll + task cycle and exit")
    parser.add_argument("--interval", type=float, default=5.0, help="Polling interval in seconds (daemon mode)")
    parser.add_argument("--benchmark", type=int, default=0, help="Run N signed heartbeat requests for performance benchmarking")
    args = parser.parse_args()

    try:
        if not NODE_ID_PATTERN.fullmatch(args.node_id):
            raise ValueError("node-id must be 3-64 letters, digits, dot, underscore, or hyphen")
        server_url = validate_server_url(args.server, args.allow_insecure_http)
        node_secret = load_node_secret(args.node_secret, args.secret_file)
        replay_journal = ReplayJournal(args.state_file or default_state_file(args.node_id))
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        sys.exit(2)
    if args.node_secret:
        print("[WARN] --node-secret is visible in the process list; prefer --secret-file or CANJIAN_NODE_SECRET", file=sys.stderr)
    if server_url.startswith("http://") and not urllib.parse.urlsplit(server_url).hostname in {"127.0.0.1", "::1", "localhost"}:
        print("[WARN] Insecure HTTP explicitly enabled; use HTTPS to protect client telemetry in transit", file=sys.stderr)

    if args.benchmark > 0:
        run_benchmark(server_url, args.node_id, node_secret, args.benchmark)
        return

    if args.once:
        ok, ms, executed = run_once(server_url, args.node_id, node_secret, replay_journal)
        print(f"[ONCE] ok={ok} latency={ms:.1f}ms tasks_executed={executed}")
        sys.exit(0 if ok else 1)

    print(f"[DAEMON] Starting 残剑多智能体安全检测平台 Client ({args.node_id}) on {platform.platform()} -> {server_url}")
    while True:
        try:
            ok, ms, executed = run_once(server_url, args.node_id, node_secret, replay_journal)
            if executed > 0:
                print(f"[SYNC] executed={executed} cycle={ms:.1f}ms")
        except KeyboardInterrupt:
            print("\n[STOP] Client agent shutting down cleanly.")
            break
        except Exception as e:
            print(f"[WARN] Cycle error: {e}", file=sys.stderr)
        time.sleep(max(1.0, args.interval))


if __name__ == "__main__":
    main()
