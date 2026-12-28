#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${GRADLE_HOME:?Set GRADLE_HOME to Gradle 8.7}"
: "${JAVA_HOME:?Set JAVA_HOME}"
U=app/src/main/cpp/upstream
D=app/src/main/java/dev/arib/canonpocket/driver
mkdir -p build/host-tests
cc -O2 -std=c11 -I"$U" tests/codec_ref.c "$U/hiscoa-compress.c" "$U/hiscoa-common.c" -o build/host-tests/ref
"$JAVA_HOME/bin/java" -cp "$GRADLE_HOME/lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$GRADLE_HOME/lib/kotlin-stdlib-1.9.22.jar" -d build/host-tests/tests.jar "$D/HiScoa.kt" "$D/CaptDriver.kt" tests/HostTests.kt
"$JAVA_HOME/bin/java" -cp "build/host-tests/tests.jar:$GRADLE_HOME/lib/kotlin-stdlib-1.9.22.jar" HostTestsKt build/host-tests/ref
