# Shield Display Switcher App (`shield-display-switcher-app`)

Standalone, open-source per-app **display mode and refresh rate switcher** for **NVIDIA Shield TV** and **Android TV** — built as a modern, zero-Tasker successor to the delisted *Refresh Rate* (`mobi.bytearray.refreshrate`) utility.

> **Current Status (v1.2 — Seeded Engine)**: This repository was seeded from [`shield-tv-display-switcher`](https://github.com/zenthora/shield-tv-display-switcher) and currently contains the verified headless `DisplayModeOverlay` engine (`com.shield.displayhelper` v1.2). The standalone `AccessibilityService` watcher and D-pad Leanback TV UI are planned in [docs/ROADMAP.md](docs/ROADMAP.md).

---

## Vision & Why This Exists

NVIDIA Shield TV Pro uses an HDMI 2.0b output: it handles **4K @ 60Hz** for media/UI and **1440p @ 120Hz / 1080p @ 120Hz** for PC game streaming (Moonlight, Artemis, GeForce NOW), but cannot output 4K @ 120Hz. Existing solutions have major gaps:

- **Legacy *Refresh Rate* app**: Removed from the Google Play Store, closed-source, unmaintained, and prone to permission/freeze issues on newer firmware.
- **Tasker-based workflows**: Require paid/sideloaded Tasker and manual XML imports.
- **Built-in Shield Match Frame Rate**: Matches video FPS at the current resolution, rather than switching between `4K60` and `1440p120` / `1080p120` per app.

**Shield Display Switcher App** combines the reliable `1x1` `TYPE_APPLICATION_OVERLAY` + `preferredDisplayModeId` engine from `shield-tv-display-switcher` with an on-device **AccessibilityService** foreground watcher and a **D-pad-friendly Android TV UI** so users can configure per-app resolution & refresh-rate rules directly with their TV remote.

---

## Current Capabilities (v1.2 Headless Engine)

Until M1 and M2 in [docs/ROADMAP.md](docs/ROADMAP.md) land, the v1.2 helper APK in `shield-display-helper/` supports:

- `com.shield.MODE_120HZ` — Auto-selects `2560x1440` > 100Hz (with `1920x1080` > 100Hz fallback).
- `com.shield.MODE_SET` — Switches by `mode_id` or `width` + `height` (+ closest `fps` within ±2Hz).
- `com.shield.MODE_TOGGLE` — Toggles between the requested/120Hz mode and the system default (also triggered by clicking the app icon).
- `com.shield.MODE_RESET` — Removes the overlay and restores the system default display mode.
- `com.shield.MODE_LIST` — Logs all `Display.Mode` entries (with `[ACTIVE]` marker) to `logcat` tag `DisplayModeHelper`.

### Building & Installing the Current Engine

```bash
./shield-display-helper/build.sh
adb install -r shield-display-helper/build/ShieldDisplayHelper.apk
adb shell appops set com.shield.displayhelper SYSTEM_ALERT_WINDOW allow
```

*(Note: To unlock `1440p120` on NVIDIA Shield TV, enable **Settings -> Device Preferences -> Developer Options -> HDMI -> Show all supported modes in custom display modes**.)*

---

## Roadmap

See [docs/ROADMAP.md](docs/ROADMAP.md) for the full milestone breakdown:
- **M1**: Built-in `AccessibilityService` foreground app watcher + configurable Exit-Task Debounce Guard.
- **M2**: D-pad / Leanback Android TV UI (live `getSupportedModes()` browser, app picker, persistent per-app rules, guided permission onboarding, 10s auto-revert safety dialog).
- **M3**: Power-user broadcast API compatibility, Gradle/CI release packaging, and community launch assets.

---

## References & License

- [Option B Roadmap & Architecture Spec](docs/ROADMAP.md)
- [ADR-0004: Shield TV Moonlight Display Mode Switching](docs/adr/0004-shieldtv-moonlight-display-switching.md)
- [Domain Context](CONTEXT.md)
- Licensed under the [MIT License](LICENSE).
