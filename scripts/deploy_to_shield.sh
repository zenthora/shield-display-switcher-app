#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

INSTALL_APK=false
SKIP_TASKER=false
APK_PATH=""
DEVICE_ARG=""

usage() {
    cat <<EOF
Usage: $(basename "$0") [--install-apk] [--apk PATH] [--skip-tasker] <host:port|serial>
  --install-apk  Install the helper APK via adb install -r
  --apk PATH     Use a specific APK file (default: shield-display-helper/build/ShieldDisplayHelper.apk)
  --skip-tasker  Skip pushing Tasker XML profiles and checking Tasker permissions
  host:port      Target ADB device (or set SHIELD_DEVICE env var)
EOF
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        --install-apk)
            INSTALL_APK=true
            shift
            ;;
        --skip-tasker)
            SKIP_TASKER=true
            shift
            ;;
        --apk)
            if [ "$#" -lt 2 ]; then
                echo "Error: --apk requires a file path." >&2
                exit 1
            fi
            APK_PATH="$2"
            shift 2
            ;;
        -h | --help)
            usage
            exit 0
            ;;
        -*)
            echo "Unknown option: $1" >&2
            usage >&2
            exit 1
            ;;
        *)
            if [ -n "$DEVICE_ARG" ]; then
                echo "Error: Unexpected extra argument: $1" >&2
                usage >&2
                exit 1
            fi
            DEVICE_ARG="$1"
            shift
            ;;
    esac
done

DEVICE="${DEVICE_ARG:-${SHIELD_DEVICE:-}}"
if [ -z "$DEVICE" ]; then
    echo "Error: Target device is required. Pass <host:port|serial> or set SHIELD_DEVICE." >&2
    usage >&2
    exit 1
fi

if ! command -v adb >/dev/null 2>&1; then
    echo "Error: adb not found in PATH." >&2
    exit 1
fi

TASKER_PRJ="$PROJECT_ROOT/tasker/Moonlight_120Hz.prj.xml"
TASKER_OFFICIAL_PRJ="$PROJECT_ROOT/tasker/Moonlight_Official_120Hz.prj.xml"
TASKER_PRF="$PROJECT_ROOT/tasker/Moonlight_Active.prf.xml"
HELPER_APK="${APK_PATH:-$PROJECT_ROOT/shield-display-helper/build/ShieldDisplayHelper.apk}"

if [ -n "$APK_PATH" ] && [ ! -f "$HELPER_APK" ]; then
    echo "Error: Specified APK not found: $HELPER_APK" >&2
    exit 1
fi

if [ ! -f "$HELPER_APK" ]; then
    echo "=== Helper APK not found at $HELPER_APK; building from source ==="
    bash "$PROJECT_ROOT/shield-display-helper/build.sh"
fi

echo "=== Connecting to Shield TV at $DEVICE ==="
if [[ "$DEVICE" == *:* ]]; then
    adb connect "$DEVICE"
fi

echo "Waiting for ADB authorization..."
until [ "$(adb -s "$DEVICE" get-state 2>/dev/null || true)" = "device" ]; do
    echo "Device is not ready/authorized yet. Check your Shield TV screen and accept the ADB prompt."
    sleep 3
    if [[ "$DEVICE" == *:* ]]; then
        adb connect "$DEVICE" >/dev/null 2>&1 || true
    fi
done

echo "ADB authorized!"

if [ "$SKIP_TASKER" = false ]; then
    echo "=== Checking Tasker permissions ==="
    if adb -s "$DEVICE" shell pm list packages net.dinglisch.android.taskerm | tr -d '\r' | grep -qx 'package:net\.dinglisch\.android\.taskerm'; then
        echo "Granting WRITE_SECURE_SETTINGS to Tasker..."
        adb -s "$DEVICE" shell pm grant net.dinglisch.android.taskerm android.permission.WRITE_SECURE_SETTINGS 2>/dev/null || true
    else
        echo "Note: Tasker (net.dinglisch.android.taskerm) not installed; skipping Tasker permission grant."
    fi

    echo "=== Pushing Tasker XML files to /storage/emulated/0/Download/ ==="
    adb -s "$DEVICE" push "$TASKER_PRJ" /storage/emulated/0/Download/
    if [ -f "$TASKER_OFFICIAL_PRJ" ]; then
        adb -s "$DEVICE" push "$TASKER_OFFICIAL_PRJ" /storage/emulated/0/Download/
    fi
    adb -s "$DEVICE" push "$TASKER_PRF" /storage/emulated/0/Download/
fi

if [[ "$DEVICE" != *:* ]]; then
    echo "=== Enabling ADB TCP port 5555 ==="
    adb -s "$DEVICE" tcpip 5555 || true
fi

echo "=== Pushing ShieldDisplayHelper.apk to /storage/emulated/0/Download/ ==="
adb -s "$DEVICE" push "$HELPER_APK" /storage/emulated/0/Download/ShieldDisplayHelper.apk

if [ "$INSTALL_APK" = true ]; then
    echo "=== Installing ShieldDisplayHelper.apk ==="
    if ! adb -s "$DEVICE" install -r "$HELPER_APK"; then
        echo "Install failed (likely a signing-key mismatch with a previous debug build)." >&2
        echo "Uninstall the existing package first, then re-run:" >&2
        echo "  adb -s \"$DEVICE\" uninstall com.shield.displayhelper" >&2
        exit 1
    fi
fi

if adb -s "$DEVICE" shell pm list packages com.shield.displayhelper | tr -d '\r' | grep -qx 'package:com\.shield\.displayhelper'; then
    echo "=== Granting SYSTEM_ALERT_WINDOW permission to com.shield.displayhelper ==="
    adb -s "$DEVICE" shell appops set com.shield.displayhelper SYSTEM_ALERT_WINDOW allow
else
    echo "Note: com.shield.displayhelper is not installed yet. Re-run with --install-apk or sideload /storage/emulated/0/Download/ShieldDisplayHelper.apk."
fi

echo "=== Deployment complete! ==="
