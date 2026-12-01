#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

INSTALL_APK=false
ENABLE_ACCESSIBILITY=false
DISABLE_ACCESSIBILITY=false
APK_PATH=""
DEVICE_ARG=""
PKG="com.shield.displayswitcher"
ACCESSIBILITY_COMPONENT="$PKG/$PKG.DisplayWatcherService"
ACCESSIBILITY_SHORT="$PKG/.DisplayWatcherService"

usage() {
    cat <<EOF
Usage: $(basename "$0") [--install-apk] [--enable-accessibility | --disable-accessibility] [--apk PATH] <host:port|serial>
  --install-apk            Install ShieldDisplaySwitcher.apk via adb install -r
  --enable-accessibility   Enable DisplayWatcherService in enabled_accessibility_services
  --disable-accessibility  Remove DisplayWatcherService from enabled_accessibility_services
  --apk PATH               Use a specific APK file (default: app/build/ShieldDisplaySwitcher.apk)
  host:port                Target ADB device (or set SHIELD_DEVICE env var)
EOF
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        --install-apk)
            INSTALL_APK=true
            shift
            ;;
        --enable-accessibility)
            ENABLE_ACCESSIBILITY=true
            shift
            ;;
        --disable-accessibility)
            DISABLE_ACCESSIBILITY=true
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

if [ "$ENABLE_ACCESSIBILITY" = true ] && [ "$DISABLE_ACCESSIBILITY" = true ]; then
    echo "Error: Choose either --enable-accessibility or --disable-accessibility, not both." >&2
    exit 1
fi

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

APP_APK="${APK_PATH:-$PROJECT_ROOT/app/build/ShieldDisplaySwitcher.apk}"

if [ -n "$APK_PATH" ] && [ ! -f "$APP_APK" ]; then
    echo "Error: Specified APK not found: $APP_APK" >&2
    exit 1
fi

if [ ! -f "$APP_APK" ]; then
    echo "=== App APK not found at $APP_APK; building from source ==="
    bash "$PROJECT_ROOT/app/build.sh"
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

if [[ "$DEVICE" != *:* ]]; then
    echo "=== Enabling ADB TCP port 5555 ==="
    adb -s "$DEVICE" tcpip 5555 || true
fi

echo "=== Pushing ShieldDisplaySwitcher.apk to /storage/emulated/0/Download/ ==="
adb -s "$DEVICE" push "$APP_APK" /storage/emulated/0/Download/ShieldDisplaySwitcher.apk

if [ "$INSTALL_APK" = true ]; then
    echo "=== Installing ShieldDisplaySwitcher.apk ==="
    if ! adb -s "$DEVICE" install -r "$APP_APK"; then
        echo "Install failed (likely a signing-key mismatch with a previous debug build)." >&2
        echo "Uninstall the existing package first, then re-run:" >&2
        echo "  adb -s \"$DEVICE\" uninstall $PKG" >&2
        exit 1
    fi
fi

if adb -s "$DEVICE" shell pm list packages "$PKG" | tr -d '\r' | grep -qx "package:${PKG//./\\.}"; then
    echo "=== Granting SYSTEM_ALERT_WINDOW and GET_USAGE_STATS to $PKG ==="
    adb -s "$DEVICE" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
    adb -s "$DEVICE" shell appops set "$PKG" GET_USAGE_STATS allow

    if [ "$ENABLE_ACCESSIBILITY" = true ]; then
        echo "=== Enabling Accessibility watcher service ($ACCESSIBILITY_COMPONENT) ==="
        EXISTING_SERVICES="$(adb -s "$DEVICE" shell settings get secure enabled_accessibility_services | tr -d '\r' || true)"
        if [ -z "$EXISTING_SERVICES" ] || [ "$EXISTING_SERVICES" = "null" ]; then
            NEW_SERVICES="$ACCESSIBILITY_COMPONENT"
        elif echo "$EXISTING_SERVICES" | grep -qF "$ACCESSIBILITY_COMPONENT" || echo "$EXISTING_SERVICES" | grep -qF "$ACCESSIBILITY_SHORT"; then
            NEW_SERVICES="$EXISTING_SERVICES"
        else
            NEW_SERVICES="$EXISTING_SERVICES:$ACCESSIBILITY_COMPONENT"
        fi
        adb -s "$DEVICE" shell settings put secure enabled_accessibility_services "$NEW_SERVICES"
        adb -s "$DEVICE" shell settings put secure accessibility_enabled 1
    elif [ "$DISABLE_ACCESSIBILITY" = true ]; then
        echo "=== Removing DisplayWatcherService from enabled_accessibility_services ==="
        EXISTING_SERVICES="$(adb -s "$DEVICE" shell settings get secure enabled_accessibility_services | tr -d '\r' || true)"
        if [ -n "$EXISTING_SERVICES" ] && [ "$EXISTING_SERVICES" != "null" ]; then
            FILTERED_SERVICES=""
            IFS=':' read -r -a SERVICE_LIST <<<"$EXISTING_SERVICES"
            for svc in "${SERVICE_LIST[@]}"; do
                if [ -z "$svc" ] || [ "$svc" = "$ACCESSIBILITY_COMPONENT" ] || [ "$svc" = "$ACCESSIBILITY_SHORT" ]; then
                    continue
                fi
                if [ -z "$FILTERED_SERVICES" ]; then
                    FILTERED_SERVICES="$svc"
                else
                    FILTERED_SERVICES="$FILTERED_SERVICES:$svc"
                fi
            done
            if [ -n "$FILTERED_SERVICES" ]; then
                adb -s "$DEVICE" shell settings put secure enabled_accessibility_services "$FILTERED_SERVICES"
            else
                adb -s "$DEVICE" shell settings delete secure enabled_accessibility_services
            fi
        fi
    fi
else
    echo "Note: $PKG is not installed yet. Re-run with --install-apk or sideload /storage/emulated/0/Download/ShieldDisplaySwitcher.apk."
fi

echo "=== Deployment complete! ==="
