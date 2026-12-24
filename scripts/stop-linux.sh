#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATA_DIR="${CANJIAN_DATA_DIR:-${DUOAGENT_DATA_DIR:-${ROOT_DIR}/data}}"

for name in backend frontend; do
  PID_FILE="${DATA_DIR}/${name}.pid"
  if [ -f "${PID_FILE}" ]; then
    PID="$(cat "${PID_FILE}")"
    if kill -0 "${PID}" 2>/dev/null; then
      kill "${PID}" || true
      echo "Stopped ${name} (PID ${PID})"
    fi
    rm -f "${PID_FILE}"
  fi
done
