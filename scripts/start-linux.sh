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
if [ -f "${PID_FILE}" ] && kill -0 "$(cat "${PID_FILE}")" 2>/dev/null; then
  echo "Backend already running (PID $(cat "${PID_FILE}"))."
  exit 0
fi

nohup java "-Djava.io.tmpdir=${TMPDIR}" -jar "${JAR_PATH}" > "${CANJIAN_DATA_DIR}/logs/stdout.log" 2>&1 &
echo $! > "${PID_FILE}"
echo "Started 残剑多智能体安全检测平台 Backend on ${CANJIAN_BIND_ADDRESS}:${CANJIAN_PORT} (PID $(cat "${PID_FILE}"))."

CANJIAN_START_FRONTEND="${CANJIAN_START_FRONTEND:-${DUOAGENT_START_FRONTEND:-1}}"
CANJIAN_FRONTEND_HOST="${CANJIAN_FRONTEND_HOST:-${DUOAGENT_FRONTEND_HOST:-127.0.0.1}}"
CANJIAN_FRONTEND_PORT="${CANJIAN_FRONTEND_PORT:-${DUOAGENT_FRONTEND_PORT:-5173}}"
if [ "${CANJIAN_START_FRONTEND}" = "1" ] && command -v npm >/dev/null 2>&1; then
  FE_PID_FILE="${CANJIAN_DATA_DIR}/frontend.pid"
  cd "${ROOT_DIR}/frontend"
  export npm_config_cache="${ROOT_DIR}/.npm-cache"
  nohup npm run dev -- --host "${CANJIAN_FRONTEND_HOST}" --port "${CANJIAN_FRONTEND_PORT}" > "${CANJIAN_DATA_DIR}/logs/frontend.log" 2>&1 &
  echo $! > "${FE_PID_FILE}"
  echo "Started 残剑多智能体安全检测平台 Frontend on port ${CANJIAN_FRONTEND_PORT} (PID $(cat "${FE_PID_FILE}"))."
fi
