#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export DUOAGENT_PORT="${DUOAGENT_PORT:-18080}"
export DUOAGENT_BIND_ADDRESS="${DUOAGENT_BIND_ADDRESS:-127.0.0.1}"
export DUOAGENT_DATA_DIR="${DUOAGENT_DATA_DIR:-${ROOT_DIR}/data}"
export DUOAGENT_DB_PATH="${DUOAGENT_DB_PATH:-${DUOAGENT_DATA_DIR}/db/duoagent_platform}"
export DUOAGENT_WORKSPACES_DIR="${DUOAGENT_WORKSPACES_DIR:-${DUOAGENT_DATA_DIR}/workspaces}"
export DUOAGENT_LOG_FILE="${DUOAGENT_LOG_FILE:-${DUOAGENT_DATA_DIR}/logs/backend.log}"
export DUOAGENT_SKILL_ROOT="${DUOAGENT_SKILL_ROOT:-${ROOT_DIR}/pentest-skill}"
export DUOAGENT_PYTHON="${DUOAGENT_PYTHON:-python3}"
export DUOAGENT_H2_CONSOLE="false"
export TMPDIR="${ROOT_DIR}/.tmp"

mkdir -p "${DUOAGENT_DATA_DIR}/db" "${DUOAGENT_WORKSPACES_DIR}" "${DUOAGENT_DATA_DIR}/logs" "${TMPDIR}"
chmod 700 "${DUOAGENT_DATA_DIR}" 2>/dev/null || true

JAR_PATH="${ROOT_DIR}/backend/build/libs/duoagent-platform-backend-1.0.0.jar"
if [ ! -f "${JAR_PATH}" ]; then
  echo "JAR not found at ${JAR_PATH}. Run scripts/build-linux.sh first." >&2
  exit 1
fi

PID_FILE="${DUOAGENT_DATA_DIR}/backend.pid"
if [ -f "${PID_FILE}" ] && kill -0 "$(cat "${PID_FILE}")" 2>/dev/null; then
  echo "Backend already running (PID $(cat "${PID_FILE}"))."
  exit 0
fi

nohup java "-Djava.io.tmpdir=${TMPDIR}" -jar "${JAR_PATH}" > "${DUOAGENT_DATA_DIR}/logs/stdout.log" 2>&1 &
echo $! > "${PID_FILE}"
echo "Started DuoAgent Backend on ${DUOAGENT_BIND_ADDRESS}:${DUOAGENT_PORT} (PID $(cat "${PID_FILE}"))."

if [ "${DUOAGENT_START_FRONTEND:-1}" = "1" ] && command -v npm >/dev/null 2>&1; then
  FE_PID_FILE="${DUOAGENT_DATA_DIR}/frontend.pid"
  cd "${ROOT_DIR}/frontend"
  export npm_config_cache="${ROOT_DIR}/.npm-cache"
  nohup npm run dev -- --host "${DUOAGENT_FRONTEND_HOST:-127.0.0.1}" --port "${DUOAGENT_FRONTEND_PORT:-5173}" > "${DUOAGENT_DATA_DIR}/logs/frontend.log" 2>&1 &
  echo $! > "${FE_PID_FILE}"
  echo "Started DuoAgent Frontend on port ${DUOAGENT_FRONTEND_PORT:-5173} (PID $(cat "${FE_PID_FILE}"))."
fi
