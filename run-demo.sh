#!/usr/bin/env bash
# 编译并运行自造样例的每日发血分配演示。
# 可选参数：分配基准日 yyyy-MM-dd（默认使用样例固定日 2026-12-07，保证可复现）。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/java-env.sh
source "${ROOT}/scripts/java-env.sh"

"${ROOT}/build.sh"

exec "$JAVA_BIN" -Dfile.encoding=UTF-8 \
    -cp "${ROOT}/target/classes" \
    com.bloodcenter.dispatch.Main "$@"
