#!/usr/bin/env bash
# 编译主代码 + 自检代码并运行零依赖断言自检（全部通过退出码 0）。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/java-env.sh
source "${ROOT}/scripts/java-env.sh"

"${ROOT}/build.sh"

mkdir -p "${ROOT}/target/test-classes"
find "${ROOT}/src/test/java" -name '*.java' > "${ROOT}/target/test-sources.txt"
"$JAVAC" -encoding UTF-8 --release 17 \
    -cp "${ROOT}/target/classes" \
    -d "${ROOT}/target/test-classes" \
    @"${ROOT}/target/test-sources.txt"

exec "$JAVA_BIN" -Dfile.encoding=UTF-8 \
    -cp "${ROOT}/target/classes:${ROOT}/target/test-classes" \
    com.bloodcenter.dispatch.SelfTest
