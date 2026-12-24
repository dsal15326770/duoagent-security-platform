#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export GRADLE_USER_HOME="${ROOT_DIR}/.gradle"
export npm_config_cache="${ROOT_DIR}/.npm-cache"
export TMPDIR="${ROOT_DIR}/.tmp"
mkdir -p "${GRADLE_USER_HOME}" "${npm_config_cache}" "${TMPDIR}" "${ROOT_DIR}/data/db" "${ROOT_DIR}/data/workspaces" "${ROOT_DIR}/data/logs"

echo "[1/2] Building Java Spring Boot backend on Linux ($(uname -srm))..."
cd "${ROOT_DIR}/backend"
if [ -x "./gradlew" ]; then
  ./gradlew bootJar -x test --no-daemon
else
  gradle bootJar -x test --no-daemon
fi

echo "[2/2] Building Vue 3 frontend..."
cd "${ROOT_DIR}/frontend"
npm ci --prefer-offline 2>/dev/null || npm install
npm run build

echo "Build complete. JAR: ${ROOT_DIR}/backend/build/libs/canjian-multi-agent-security-platform-backend-1.0.0.jar"
