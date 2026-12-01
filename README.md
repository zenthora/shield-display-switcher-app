# Shield TV Display Switcher (`shield-tv-display-switcher`)

Automated 1440p @ 120Hz display mode switching on NVIDIA Shield TV Pro (`mdarcy`, Android 11 / SDK 30) when game streaming with Artemis/Moonlight (`com.limelight.qiin`), restoring the default 4K60 mode on exit.

## Directory Layout

- `tasker/` — Verified Tasker `6.7.6-beta` XML configurations:
  - `Moonlight_120Hz.prj.xml` — Full Tasker project bundle (`Moonlight 120Hz`) containing profile `Moonlight Active` (`100`) and tasks `Switch To 1440p120` (`101`) & `Restore Display Mode` (`102`).
  - `Moonlight_Active.prf.xml` — Standalone importable profile with the same profile and tasks.
- `shield-display-helper/` — Android helper app (`com.shield.displayhelper`, `versionName="1.1"`, `versionCode="2"`):
  - `AndroidManifest.xml`, `res/values/strings.xml`, `src/com/shield/displayhelper/*.java` — Original Java/XML source code.
  - `prebuilt/ShieldDisplayHelper.apk` — Original signed APK matching the build installed on the Shield TV.
  - `build.sh` — Rebuilds the APK from source into `shield-display-helper/build/ShieldDisplayHelper.apk` (never overwrites `prebuilt/`).
- `scripts/deploy_to_shield.sh` — ADB deployment helper to push XMLs/APK, grant Tasker `WRITE_SECURE_SETTINGS`, enable ADB TCP `5555`, and ensure `SYSTEM_ALERT_WINDOW`.
- `CONTEXT.md` — Domain glossary.
- `docs/adr/0004-shieldtv-moonlight-display-switching.md` — Architecture Decision Record explaining why `DisplayModeReceiver` + `Flash` (`548`) + `<se>false</se>` + 3s Exit-Task Debounce Guard are used.

## How It Works

1. **Trigger**: Tasker watches foreground app `com.limelight.qiin` (`com.limelight.LauncherSaba`).
2. **Enter (`Switch To 1440p120`)**: Sets `%TARGET_WIDTH=2560`, `%TARGET_HEIGHT=1440`, `%TARGET_HZ=120.0`, shows a non-fatal `Flash` toast (`548`, `<se>false</se>`), and sends an explicit broadcast (`877`, `arg9=0`) with action `com.shield.MODE_SET` to `com.shield.displayhelper/.DisplayModeReceiver`.
3. **Overlay (`ShieldDisplayHelper`)**: `DisplayModeReceiver` starts foreground `DisplayModeService`, which attaches a `1x1` non-focusable `TYPE_APPLICATION_OVERLAY` window with `preferredDisplayModeId` matching `2560x1440@120.0Hz`. Supported broadcast actions:
   - `com.shield.MODE_SET` (extras: `mode_id` int, or `width` int + `height` int + `fps` float)
   - `com.shield.MODE_120HZ` (auto-picks `2560x1440` > 100Hz, fallback `1920x1080` > 100Hz)
   - `com.shield.MODE_RESET` (removes overlay and stops foreground service)
4. **Exit (`Restore Display Mode`)**: Waits 3 seconds (`30`, `arg1=3`), aborts if `%PACTIVE ~ *,Moonlight Active,*` (Exit-Task Debounce Guard), then broadcasts `com.shield.MODE_RESET` to `DisplayModeReceiver`.

## Deployment & Tasker Import

```bash
./scripts/deploy_to_shield.sh [--install-apk] [host:port]
```

Default target is `192.168.1.128:5555` (override via positional arg or `SHIELD_DEVICE`).

In Tasker on the Shield TV:
1. Long-press the **Projects** tab (bottom bar) -> **Import Project** -> select `/storage/emulated/0/Download/Moonlight_120Hz.prj.xml` (or import `Moonlight_Active.prf.xml` via the **Profiles** tab).
2. Ensure Tasker is enabled and `ShieldDisplayHelper` has `SYSTEM_ALERT_WINDOW` allowed (`deploy_to_shield.sh` sets this automatically).

## Rebuilding from Source

```bash
./shield-display-helper/build.sh
```

The output APK is written to `shield-display-helper/build/ShieldDisplayHelper.apk`. Keep `prebuilt/ShieldDisplayHelper.apk` intact when upgrading an existing install on the Shield TV to avoid signing-key mismatch errors; if installing a build signed with a newly generated keystore, run `adb uninstall com.shield.displayhelper` first.

## References

- [ADR-0004: Shield TV Moonlight Display Mode Switching](docs/adr/0004-shieldtv-moonlight-display-switching.md)
- [Domain Context](CONTEXT.md)
