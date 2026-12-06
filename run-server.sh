#!/usr/bin/env bash
# 编译并以 HTTP 服务模式启动（零依赖 JDK 内置 HttpServer）。
# 用法: ./run-server.sh [port]   （默认 8080，也可用环境变量 PORT）
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/java-env.sh
source "${ROOT}/scripts/java-env.sh"

"${ROOT}/build.sh"

PORT="${1:-${PORT:-8080}}"
exec "$JAVA_BIN" -Dfile.encoding=UTF-8 \
    -cp "${ROOT}/target/classes" \
    com.bloodcenter.dispatch.Main serve "$PORT"
