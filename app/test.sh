#!/usr/bin/env bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TEST_BUILD_DIR="$APP_DIR/build/test"
SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"

# Locate android.jar (same resolution order as app/build.sh)
if [ -n "${ANDROID_JAR:-}" ] && [ -f "$ANDROID_JAR" ]; then
    :
elif [ -n "${PREFIX:-}" ] && [ -f "$PREFIX/share/java/android.jar" ]; then
    ANDROID_JAR="$PREFIX/share/java/android.jar"
elif [ -d "$SDK_ROOT/platforms" ]; then
    ANDROID_JAR="$(find "$SDK_ROOT/platforms" -maxdepth 2 -type f -name 'android.jar' 2>/dev/null | sort -V | tail -n 1 || true)"
fi

if [ -z "${ANDROID_JAR:-}" ] || [ ! -f "$ANDROID_JAR" ]; then
    echo "Error: Could not find android.jar. Set ANDROID_JAR=/path/to/android.jar." >&2
    exit 1
fi

rm -rf "$TEST_BUILD_DIR"
mkdir -p "$TEST_BUILD_DIR/stubs" "$TEST_BUILD_DIR/app-classes" "$TEST_BUILD_DIR/test-classes"

mapfile -t STUB_SOURCES < <(find "$APP_DIR/test/stubs" -type f -name '*.java' | sort)
javac -source 8 -target 8 -Xlint:-options \
    -d "$TEST_BUILD_DIR/stubs" \
    "${STUB_SOURCES[@]}"

mapfile -t APP_SOURCES < <(
    find "$APP_DIR/src" -type f -name '*.java' ! -name 'MainActivity.java' | sort
)
javac -source 8 -target 8 -Xlint:-options \
    -cp "$TEST_BUILD_DIR/stubs:$ANDROID_JAR" \
    -d "$TEST_BUILD_DIR/app-classes" \
    "${APP_SOURCES[@]}"

mapfile -t TEST_SOURCES < <(find "$APP_DIR/test/com" -type f -name '*.java' | sort)
javac -source 8 -target 8 -Xlint:-options \
    -cp "$TEST_BUILD_DIR/stubs:$TEST_BUILD_DIR/app-classes:$ANDROID_JAR" \
    -d "$TEST_BUILD_DIR/test-classes" \
    "${TEST_SOURCES[@]}"

java -ea \
    -cp "$TEST_BUILD_DIR/stubs:$TEST_BUILD_DIR/test-classes:$TEST_BUILD_DIR/app-classes:$ANDROID_JAR" \
    com.shield.displayswitcher.TestRunner
