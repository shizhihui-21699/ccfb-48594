#!/usr/bin/env bash
# 编译主代码到 target/classes（零外部依赖，JDK 17+）。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/java-env.sh
source "${ROOT}/scripts/java-env.sh"

echo "使用编译器: $JAVAC"
"$JAVAC" -version

rm -rf "${ROOT}/target/classes"
mkdir -p "${ROOT}/target/classes"
find "${ROOT}/src/main/java" -name '*.java' > "${ROOT}/target/main-sources.txt"
"$JAVAC" -encoding UTF-8 --release 17 \
    -d "${ROOT}/target/classes" \
    @"${ROOT}/target/main-sources.txt"

echo "BUILD OK: ${ROOT}/target/classes"
