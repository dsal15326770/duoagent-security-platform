#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export CANJIAN_PORT="${CANJIAN_PORT:-${DUOAGENT_PORT:-18080}}"
export CANJIAN_BIND_ADDRESS="${CANJIAN_BIND_ADDRESS:-${DUOAGENT_BIND_ADDRESS:-127.0.0.1}}"
export CANJIAN_DATA_DIR="${CANJIAN_DATA_DIR:-${DUOAGENT_DATA_DIR:-${ROOT_DIR}/data}}"
export CANJIAN_WORKSPACES_DIR="${CANJIAN_WORKSPACES_DIR:-${DUOAGENT_WORKSPACES_DIR:-${CANJIAN_DATA_DIR}/workspaces}}"
export CANJIAN_LOG_FILE="${CANJIAN_LOG_FILE:-${DUOAGENT_LOG_FILE:-${CANJIAN_DATA_DIR}/logs/backend.log}}"
export CANJIAN_SKILL_ROOT="${CANJIAN_SKILL_ROOT:-${DUOAGENT_SKILL_ROOT:-${ROOT_DIR}/pentest-skill}}"
export CANJIAN_PYTHON="${CANJIAN_PYTHON:-${DUOAGENT_PYTHON:-python3}}"
if [ "${CANJIAN_PYTHON}" = "auto" ]; then export CANJIAN_PYTHON="python3"; fi

if [ -z "${CANJIAN_DB_PATH:-}" ]; then
  if [ -n "${DUOAGENT_DB_PATH:-}" ]; then
    CANJIAN_DB_PATH="${DUOAGENT_DB_PATH}"
  elif [ -f "${CANJIAN_DATA_DIR}/db/duoagent_platform.mv.db" ] && [ ! -f "${CANJIAN_DATA_DIR}/db/canjian_multi_agent_security_platform.mv.db" ]; then
    CANJIAN_DB_PATH="${CANJIAN_DATA_DIR}/db/duoagent_platform"
  else
    CANJIAN_DB_PATH="${CANJIAN_DATA_DIR}/db/canjian_multi_agent_security_platform"
  fi
fi
export CANJIAN_DB_PATH
export CANJIAN_H2_CONSOLE="false"
export TMPDIR="${ROOT_DIR}/.tmp"

mkdir -p "${CANJIAN_DATA_DIR}/db" "${CANJIAN_WORKSPACES_DIR}" "${CANJIAN_DATA_DIR}/logs" "${TMPDIR}"
chmod 700 "${CANJIAN_DATA_DIR}" 2>/dev/null || true

JAR_PATH="${ROOT_DIR}/backend/build/libs/canjian-multi-agent-security-platform-backend-1.0.0.jar"
if [ ! -f "${JAR_PATH}" ]; then
  echo "JAR not found at ${JAR_PATH}. Run scripts/build-linux.sh first." >&2
  exit 1
fi

PID_FILE="${CANJIAN_DATA_DIR}/backend.pid"
port_is_listening() {
  "${CANJIAN_PYTHON}" - "$1" <<'PY'
import sys

port = int(sys.argv[1])
for table in ("/proc/net/tcp", "/proc/net/tcp6"):
    try:
        with open(table, encoding="ascii") as rows:
            for row in list(rows)[1:]:
                fields = row.split()
                if fields[3] == "0A" and int(fields[1].split(":")[1], 16) == port:
                    sys.exit(0)
    except OSError:
        pass
sys.exit(1)
PY
}

pid_owns_service_port() {
  "${CANJIAN_PYTHON}" - "$1" "$2" "$3" "${JAR_PATH}" "${ROOT_DIR}/frontend" <<'PY'
import os
import sys

pid, port, component = int(sys.argv[1]), int(sys.argv[2]), sys.argv[3]
jar_path, frontend_dir = sys.argv[4], sys.argv[5]
try:
    args = open(f"/proc/{pid}/cmdline", "rb").read().decode("utf-8").strip("\0").split("\0")
    if component == "backend":
        if "-jar" not in args or jar_path not in args:
            sys.exit(1)
    elif component == "frontend":
        command = " ".join(args).lower()
        if not all(word in command for word in ("npm", "run", "dev")):
            sys.exit(1)
        if os.path.realpath(f"/proc/{pid}/cwd") != os.path.realpath(frontend_dir):
            sys.exit(1)
    else:
        sys.exit(1)

    socket_inodes = set()
    for table in ("/proc/net/tcp", "/proc/net/tcp6"):
        try:
            with open(table, encoding="ascii") as rows:
                for row in list(rows)[1:]:
                    fields = row.split()
                    if fields[3] == "0A" and int(fields[1].split(":")[1], 16) == port:
                        socket_inodes.add(fields[9])
        except OSError:
            pass
    if not socket_inodes:
        sys.exit(1)

    children = {pid}
    while True:
        previous = len(children)
        for item in os.listdir("/proc"):
            if not item.isdecimal() or int(item) in children:
                continue
            try:
                with open(f"/proc/{item}/status", encoding="ascii") as status:
                    parent = next(int(line.split()[1]) for line in status if line.startswith("PPid:"))
                if parent in children:
                    children.add(int(item))
            except (OSError, StopIteration, ValueError):
                pass
        if len(children) == previous:
            break

    socket_links = {f"socket:[{inode}]" for inode in socket_inodes}
    for owner in children:
        try:
            for fd in os.listdir(f"/proc/{owner}/fd"):
                try:
                    if os.readlink(f"/proc/{owner}/fd/{fd}") in socket_links:
                        sys.exit(0)
                except OSError:
                    continue
        except OSError:
            continue
except (OSError, ValueError, UnicodeDecodeError):
    pass
sys.exit(1)
PY
}

check_platform_http() {
  "${CANJIAN_PYTHON}" - "$1" "$2" <<'PY'
import sys
import urllib.request

try:
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    with opener.open(sys.argv[1], timeout=3) as response:
        body = response.read(16384).decode("utf-8")
        if response.status != 200:
            raise ValueError("unexpected HTTP status")
        if sys.argv[2] == "backend":
            import json
            data = json.loads(body)
            if data.get("platform") != "残剑多智能体安全检测平台" or data.get("loginRequired") is not True:
                raise ValueError("not this platform")
        else:
            if 'id="app"' not in body or '/src/main.ts' not in body:
                raise ValueError("not this platform")
except Exception:
    sys.exit(1)
PY
}

wait_for_platform_http() {
  local url="$1" component="$2" pid="$3" port="$4"
  for (( attempt=0; attempt<60; attempt++ )); do
    if ! kill -0 "$pid" 2>/dev/null; then break; fi
    if pid_owns_service_port "$pid" "$port" "$component" && check_platform_http "$url" "$component"; then return 0; fi
    sleep 1
  done
  echo "${component} process did not become this platform's healthy HTTP service." >&2
  return 1
}

backend_pid=""
if [ -f "${PID_FILE}" ]; then read -r backend_pid < "${PID_FILE}" || true; fi
if [[ "${backend_pid}" =~ ^[0-9]+$ ]] && kill -0 "${backend_pid}" 2>/dev/null; then
  if ! pid_owns_service_port "${backend_pid}" "${CANJIAN_PORT}" backend ||
     ! check_platform_http "http://127.0.0.1:${CANJIAN_PORT}/api/auth/status" backend; then
    echo "Backend PID file does not identify this healthy platform service; refusing to start another instance." >&2
    exit 1
  fi
  echo "Backend already running (PID ${backend_pid})."
else
  if port_is_listening "${CANJIAN_PORT}"; then
    echo "Backend port ${CANJIAN_PORT} is already listening without a matching live platform PID; refusing to start another instance." >&2
    exit 1
  fi
  nohup java "-Djava.io.tmpdir=${TMPDIR}" -jar "${JAR_PATH}" > "${CANJIAN_DATA_DIR}/logs/stdout.log" 2>&1 &
  backend_pid=$!
  echo "${backend_pid}" > "${PID_FILE}"
  wait_for_platform_http "http://127.0.0.1:${CANJIAN_PORT}/api/auth/status" backend "${backend_pid}" "${CANJIAN_PORT}"
  echo "Started 残剑多智能体安全检测平台 Backend on ${CANJIAN_BIND_ADDRESS}:${CANJIAN_PORT} (PID ${backend_pid})."
fi

CANJIAN_START_FRONTEND="${CANJIAN_START_FRONTEND:-${DUOAGENT_START_FRONTEND:-1}}"
CANJIAN_FRONTEND_HOST="${CANJIAN_FRONTEND_HOST:-${DUOAGENT_FRONTEND_HOST:-127.0.0.1}}"
CANJIAN_FRONTEND_PORT="${CANJIAN_FRONTEND_PORT:-${DUOAGENT_FRONTEND_PORT:-5173}}"
if [ "${CANJIAN_START_FRONTEND}" = "1" ]; then
  if ! command -v npm >/dev/null 2>&1; then
    echo "Frontend requested but npm is not available." >&2
    exit 1
  fi
  FE_PID_FILE="${CANJIAN_DATA_DIR}/frontend.pid"
  cd "${ROOT_DIR}/frontend"
  export npm_config_cache="${ROOT_DIR}/.npm-cache"
  frontend_pid=""
  if [ -f "${FE_PID_FILE}" ]; then read -r frontend_pid < "${FE_PID_FILE}" || true; fi
  if [[ "${frontend_pid}" =~ ^[0-9]+$ ]] && kill -0 "${frontend_pid}" 2>/dev/null; then
    if ! pid_owns_service_port "${frontend_pid}" "${CANJIAN_FRONTEND_PORT}" frontend ||
       ! check_platform_http "http://127.0.0.1:${CANJIAN_FRONTEND_PORT}/login" frontend; then
      echo "Frontend PID file does not identify this healthy platform service; refusing to start another instance." >&2
      exit 1
    fi
    echo "Frontend already running (PID ${frontend_pid})."
  else
    if port_is_listening "${CANJIAN_FRONTEND_PORT}"; then
      echo "Frontend port ${CANJIAN_FRONTEND_PORT} is already listening without a matching live platform PID; refusing to start another instance." >&2
      exit 1
    fi
    nohup npm run dev -- --host "${CANJIAN_FRONTEND_HOST}" --port "${CANJIAN_FRONTEND_PORT}" --strictPort > "${CANJIAN_DATA_DIR}/logs/frontend.log" 2>&1 &
    frontend_pid=$!
    echo "${frontend_pid}" > "${FE_PID_FILE}"
    wait_for_platform_http "http://127.0.0.1:${CANJIAN_FRONTEND_PORT}/login" frontend "${frontend_pid}" "${CANJIAN_FRONTEND_PORT}"
    echo "Started 残剑多智能体安全检测平台 Frontend on port ${CANJIAN_FRONTEND_PORT} (PID ${frontend_pid})."
  fi
fi
