#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

INSTALL_APK=false
DEVICE_ARG=""

for arg in "$@"; do
    case "$arg" in
        --install-apk)
            INSTALL_APK=true
            ;;
        -h | --help)
            echo "Usage: $(basename "$0") [--install-apk] [host:port]"
            echo "  --install-apk  Also install shield-display-helper/prebuilt/ShieldDisplayHelper.apk via adb install -r"
            echo "  host:port      Override SHIELD_DEVICE (default: 192.168.1.128:5555)"
            exit 0
            ;;
        -*)
            echo "Unknown option: $arg" >&2
            exit 1
            ;;
        *)
            DEVICE_ARG="$arg"
            ;;
    esac
done

DEVICE="${DEVICE_ARG:-${SHIELD_DEVICE:-192.168.1.128:5555}}"

TASKER_PRJ="$PROJECT_ROOT/tasker/Moonlight_120Hz.prj.xml"
TASKER_PRF="$PROJECT_ROOT/tasker/Moonlight_Active.prf.xml"
HELPER_APK="$PROJECT_ROOT/shield-display-helper/prebuilt/ShieldDisplayHelper.apk"

echo "=== Connecting to Shield TV Pro at $DEVICE ==="
adb connect "$DEVICE"

echo "Waiting for ADB authorization..."
until [ "$(adb -s "$DEVICE" get-state 2>/dev/null || true)" = "device" ]; do
    echo "Device is still unauthorized. Please check your Shield TV screen and click 'Always allow from this computer' -> 'OK'."
    sleep 3
    adb connect "$DEVICE" >/dev/null 2>&1 || true
done

echo "ADB Authorized successfully!"

echo "=== Checking Tasker permissions ==="
if adb -s "$DEVICE" shell pm list packages net.dinglisch.android.taskerm | tr -d '\r' | grep -qx 'package:net\.dinglisch\.android\.taskerm'; then
    echo "Granting WRITE_SECURE_SETTINGS to Tasker..."
    adb -s "$DEVICE" shell pm grant net.dinglisch.android.taskerm android.permission.WRITE_SECURE_SETTINGS 2>/dev/null || true
    echo "Tasker found and permission granted."
else
    echo "Note: Tasker (net.dinglisch.android.taskerm) not found yet or installed under a different package."
fi

echo "=== Ensuring ADB TCP port 5555 is active for Tasker ADB Wifi ==="
adb -s "$DEVICE" tcpip 5555 || true

echo "=== Deploying XML files and ShieldDisplayHelper.apk to /storage/emulated/0/Download/ ==="
adb -s "$DEVICE" push "$TASKER_PRJ" /storage/emulated/0/Download/
adb -s "$DEVICE" push "$TASKER_PRF" /storage/emulated/0/Download/
adb -s "$DEVICE" push "$HELPER_APK" /storage/emulated/0/Download/

if [ "$INSTALL_APK" = true ]; then
    echo "=== Installing ShieldDisplayHelper.apk ==="
    adb -s "$DEVICE" install -r "$HELPER_APK"
fi

if adb -s "$DEVICE" shell pm list packages com.shield.displayhelper | tr -d '\r' | grep -qx 'package:com\.shield\.displayhelper'; then
    echo "=== Ensuring SYSTEM_ALERT_WINDOW permission for com.shield.displayhelper ==="
    adb -s "$DEVICE" shell appops set com.shield.displayhelper SYSTEM_ALERT_WINDOW allow
else
    echo "Note: com.shield.displayhelper not installed yet. Re-run with --install-apk or install from /storage/emulated/0/Download/ShieldDisplayHelper.apk."
fi

echo "=== Verifying files on Shield TV ==="
adb -s "$DEVICE" shell ls -la '/storage/emulated/0/Download/Moonlight*' /storage/emulated/0/Download/ShieldDisplayHelper.apk

echo "=== Deployment complete! ==="
