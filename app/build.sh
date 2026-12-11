#!/usr/bin/env bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="$APP_DIR/build"
SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"

if { ! command -v aapt2 >/dev/null 2>&1 || ! command -v d8 >/dev/null 2>&1 || ! command -v zipalign >/dev/null 2>&1 || ! command -v apksigner >/dev/null 2>&1; } && [ -d "$SDK_ROOT/build-tools" ]; then
    LATEST_BUILD_TOOLS="$(find "$SDK_ROOT/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1 || true)"
    if [ -n "$LATEST_BUILD_TOOLS" ]; then
        export PATH="$LATEST_BUILD_TOOLS:$PATH"
    fi
fi

# Locate android.jar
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

# Locate framework resources (-I target for aapt2/aapt). Termux's android.jar omits resources.arsc.
if [ -n "${ANDROID_RES_APK:-}" ] && [ -f "$ANDROID_RES_APK" ]; then
    :
elif unzip -l "$ANDROID_JAR" resources.arsc >/dev/null 2>&1; then
    ANDROID_RES_APK="$ANDROID_JAR"
elif [ -f "/system/framework/framework-res.apk" ]; then
    ANDROID_RES_APK="/system/framework/framework-res.apk"
elif [ -f "$HOME/.local/share/apktool/framework/1.apk" ]; then
    ANDROID_RES_APK="$HOME/.local/share/apktool/framework/1.apk"
else
    echo "Error: Could not find framework resources (resources.arsc). Set ANDROID_RES_APK=/path/to/framework-res.apk." >&2
    exit 1
fi

rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/classes"

echo "Using ANDROID_JAR=$ANDROID_JAR"
echo "Using ANDROID_RES_APK=$ANDROID_RES_APK"

# 1. Compile resources & generate R.java + unsigned.apk
if command -v aapt2 >/dev/null 2>&1; then
    aapt2 compile --dir "$APP_DIR/res" -o "$BUILD_DIR/res.zip"
    aapt2 link \
        -o "$BUILD_DIR/unsigned.apk" \
        -I "$ANDROID_RES_APK" \
        --manifest "$APP_DIR/AndroidManifest.xml" \
        --min-sdk-version 26 \
        --target-sdk-version 30 \
        --java "$BUILD_DIR/gen" \
        "$BUILD_DIR/res.zip"
elif command -v aapt >/dev/null 2>&1; then
    aapt package -f -m \
        -J "$BUILD_DIR/gen" \
        -M "$APP_DIR/AndroidManifest.xml" \
        -S "$APP_DIR/res" \
        -I "$ANDROID_RES_APK" \
        -F "$BUILD_DIR/unsigned.apk"
else
    echo "Error: Neither aapt2 nor aapt found in PATH." >&2
    exit 1
fi

# 2. Compile Java sources (target Java 8 bytecode for D8 compatibility)
mapfile -t JAVA_SOURCES < <(find "$APP_DIR/src" "$BUILD_DIR/gen" -type f -name '*.java' | sort)
javac -source 8 -target 8 -Xlint:-options \
    -cp "$ANDROID_JAR" \
    -d "$BUILD_DIR/classes" \
    "${JAVA_SOURCES[@]}"

# 3. Convert class files to classes.dex
mapfile -t CLASS_FILES < <(find "$BUILD_DIR/classes" -type f -name '*.class' | sort)
if command -v d8 >/dev/null 2>&1; then
    d8 --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD_DIR" "${CLASS_FILES[@]}"
elif [ -n "${D8_JAR:-}" ] && [ -f "$D8_JAR" ]; then
    java -cp "$D8_JAR" com.android.tools.r8.D8 \
        --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD_DIR" "${CLASS_FILES[@]}"
else
    echo "Error: d8 not found in PATH and D8_JAR not set." >&2
    exit 1
fi

# 4. Package classes.dex into unsigned.apk
if command -v zip >/dev/null 2>&1; then
    (cd "$BUILD_DIR" && zip -q -u unsigned.apk classes.dex)
elif command -v aapt >/dev/null 2>&1; then
    (cd "$BUILD_DIR" && aapt add unsigned.apk classes.dex)
else
    echo "Error: Neither zip nor aapt found to add classes.dex to unsigned.apk." >&2
    exit 1
fi

# 4b. Align APK entries (required on 4-byte boundaries for SDK 30+ resources.arsc)
if ! command -v zipalign >/dev/null 2>&1; then
    echo "Error: zipalign not found in PATH." >&2
    exit 1
fi
zipalign -p -f 4 "$BUILD_DIR/unsigned.apk" "$BUILD_DIR/aligned.apk"

# 5. Sign APK into build/ShieldDisplaySwitcher.apk
REQUIRE_RELEASE_SIGNING="${REQUIRE_RELEASE_SIGNING:-0}"
if [ "$REQUIRE_RELEASE_SIGNING" = "1" ]; then
    if [ -z "${KEYSTORE:-}" ] || [ -z "${KEYSTORE_PASS:-}" ] || [ -z "${KEY_ALIAS:-}" ] || [ ! -f "$KEYSTORE" ]; then
        echo "Error: Release signing required (REQUIRE_RELEASE_SIGNING=1), but KEYSTORE, KEYSTORE_PASS, or KEY_ALIAS is missing/invalid." >&2
        exit 1
    fi
else
    KEYSTORE="${KEYSTORE:-$HOME/.android/debug.keystore}"
    KEYSTORE_PASS="${KEYSTORE_PASS:-android}"
    KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"

    if [ ! -f "$KEYSTORE" ]; then
        mkdir -p "$(dirname "$KEYSTORE")"
        keytool -genkeypair -v \
            -keystore "$KEYSTORE" \
            -storepass "$KEYSTORE_PASS" \
            -keypass "$KEYSTORE_PASS" \
            -alias "$KEY_ALIAS" \
            -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
    fi
fi

apksigner sign \
    --ks "$KEYSTORE" \
    --ks-pass "pass:$KEYSTORE_PASS" \
    --ks-key-alias "$KEY_ALIAS" \
    --key-pass "pass:$KEYSTORE_PASS" \
    --out "$BUILD_DIR/ShieldDisplaySwitcher.apk" \
    "$BUILD_DIR/aligned.apk"

apksigner verify "$BUILD_DIR/ShieldDisplaySwitcher.apk"
zipalign -c -p 4 "$BUILD_DIR/ShieldDisplaySwitcher.apk"

ls -lh "$BUILD_DIR/ShieldDisplaySwitcher.apk"
