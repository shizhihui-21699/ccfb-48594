#!/usr/bin/env bash
# 公共 JDK 探测：设置 JAVAC / JAVA_BIN。
# 本机 /usr/bin/java 是 macOS 占位 stub，Homebrew 的 openjdk 未注册到 java_home，
# 因此优先直接使用 Homebrew 安装的 JDK 17/21；若用户已导出 JAVA_HOME 则尊重它。

if [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME}/bin/javac" ]; then
    for j in \
        /opt/homebrew/opt/openjdk@21 \
        /opt/homebrew/opt/openjdk@17 \
        /opt/homebrew/opt/openjdk \
        /usr/local/opt/openjdk@21 \
        /usr/local/opt/openjdk@17 \
        /Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home; do
        if [ -x "$j/bin/javac" ]; then
            export JAVA_HOME="$j"
            break
        fi
    done
fi

if [ -x "${JAVA_HOME:-}/bin/javac" ]; then
    JAVAC="${JAVA_HOME}/bin/javac"
    JAVA_BIN="${JAVA_HOME}/bin/java"
else
    JAVAC="javac"
    JAVA_BIN="java"
fi
