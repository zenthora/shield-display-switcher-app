# Shield Display Switcher App (`shield-display-switcher-app`)

Standalone, open-source per-app **display mode and refresh rate switcher** for **NVIDIA Shield TV** and **Android TV** — built as a **no-root, no-Tasker, no-Accessibility** replacement for the delisted *Refresh Rate* (`mobi.bytearray.refreshrate`) utility.

> **Tested On**: **NVIDIA Shield TV Pro (`mdarcy`)** running **SHIELD Experience `9.2.4` (`33.2.0.400`)** — Android 11 (SDK 30), build `RQ1A.210105.003.7825230_4387.0822`, security patch `2026-01-05`.

---

## Features

- **No-Accessibility App Watcher (`UsageWatcherService`)**: Uses Android **Usage Access** (`UsageStatsManager` / `GET_USAGE_STATS`) to detect when your chosen apps enter/exit the foreground — **zero Android Accessibility service required**, avoiding Shield TV D-pad / button-mapper conflicts, and starts automatically on boot when permitted.
- **Per-App Selection & Configurable Exit-Task Debounce Guard**: Only apps you explicitly add in **+ Add App Rule** trigger display-mode switches; leaving a matched app waits (`0s` / `1.5s` / `3.0s` / `5.0s`, default `3.0s`) before restoring the default HDMI mode, ignoring transient system/IME/permission overlays. You can also toggle **Auto-Switch: ON / OFF** at any time for manual/intent-only mode.
- **Android TV UI**:
  - Live active HDMI mode & permission status dashboard.
  - **Supported Modes Browser** querying `display.getSupportedModes()` with a **10-second auto-revert safety dialog** when testing modes.
  - **Installed App Picker** pinning popular streaming & media apps (Artemis, Moonlight, GeForce NOW, Steam Link, RetroArch, Kodi, Plex, Jellyfin, SmartTube).
  - **Fix UI Scaling & Opt-In Boot Scale Fix:** Detects when Shield TV boots without its standard `1920x1080` UI override (`3840x2160` at `320dpi`) and restores normal UI scaling on demand (**Fix UI Scaling** / auto-shown warning banner) or automatically on boot/wake (**Boot Scale Fix: ON**) via a brief `1080p -> 4K` resolution cycle.
  - **Permissions & Setup** screen with direct shortcuts to Usage Access and Overlay settings plus ADB fallback commands.
- **Power-User Intent API Preserved**: Exposes `com.shield.MODE_120HZ`, `MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, `MODE_LIST`, and `MODE_FIX_SCALING` on `com.shield.displayswitcher/.DisplayModeReceiver`.

---

## Prerequisites & Shield Setup

1. **TV / AVR EDID**: Your TV (and any AVR/soundbar in between) must support the target resolution/refresh rate.
2. **Unlock 1440p / extended modes on NVIDIA Shield TV**:
   - **Settings -> Device Preferences -> About** -> click **Build** 7 times to enable **Developer Options**.
   - **Settings -> Device Preferences -> Developer Options -> HDMI** -> enable **Show all supported modes in custom display modes**.

---

## Install & Build

### Download Release APK (Recommended)
Download `ShieldDisplaySwitcher.apk` from **GitHub Releases**, sideload onto your Shield TV, and grant the two required permissions (either in-app via **Permissions & Setup** or over ADB):

```bash
adb connect <SHIELD_IP>:5555
adb install -r ShieldDisplaySwitcher.apk
adb shell appops set com.shield.displayswitcher SYSTEM_ALERT_WINDOW allow
adb shell appops set com.shield.displayswitcher GET_USAGE_STATS allow
```

### Build & Deploy from Source
No Gradle or AndroidX dependencies are required — only standard Android SDK build tools (`aapt2`, `d8`, `apksigner`) and JDK 8+:

```bash
./app/build.sh
./scripts/deploy_to_shield.sh --install-apk <SHIELD_IP>:5555
```

Then open **Shield Display Switcher** on your Shield TV and select **+ Add App Rule** to bind apps (such as Artemis, Moonlight, or Kodi) to your preferred resolution and refresh rate.

---

## Broadcast Intent API

Target component: `com.shield.displayswitcher/.DisplayModeReceiver`

| Action | Description | Extras |
| :--- | :--- | :--- |
| `com.shield.MODE_120HZ` | Picks highest `2560x1440` > 100Hz mode (fallback `1920x1080` > 100Hz). | `silent` (`boolean`) |
| `com.shield.MODE_SET` | Switches to `width`+`height` (+ closest `fps` within ±2Hz) or `mode_id`. | `mode_id`, `width`, `height`, `fps`, `auto_revert_ms`, `silent` |
| `com.shield.MODE_TOGGLE` | Restores default if active; otherwise applies `MODE_SET` extras or `MODE_120HZ`. | Same as `MODE_SET` |
| `com.shield.MODE_RESET` | Removes the overlay and restores the system default display mode. | `silent` (`boolean`) |
| `com.shield.MODE_LIST` | Logs all `Display.Mode` entries (with `[ACTIVE]` marker) to `logcat` tag `DisplaySwitcher`. | `silent` (`boolean`) |
| `com.shield.MODE_FIX_SCALING` | Cycles briefly to `1920x1080` (or another non-4K mode) and restores the prior/default mode to reinstate Shield's `1920x1080` UI override. | `only_if_broken` (`boolean`), `silent` (`boolean`) |

---

## Troubleshooting & Known Quirks

- **Shield TV UI scaling / tiny UI after reboot (including Projectivy Launcher):** Enabling **Show all supported modes in custom display modes** in Shield Developer Options causes Shield TV firmware to occasionally drop its `1920x1080` WindowManager UI override on a full reboot, rendering menus and launchers at raw `3840x2160` (`320dpi`, half linear size). Refresh-rate-only switches at 4K do not reset it, whereas switching to a different physical resolution and back (`1080p -> 4K`) immediately restores normal scaling.
  - **Fix in-app:** Tap **Fix UI Scaling** (or the yellow **4K UI Scaling Bug Detected** banner when shown), or turn **Boot Scale Fix: ON** to automatically detect and cycle `1080p -> 4K` once per affected boot/wake.
  - **Custom launcher tip:** Adding **Projectivy Launcher** (or your custom launcher) in **+ Add App Rule** assigned to your default display mode (`3840x2160 @ 59.94Hz`) also ensures launcher layouts stay consistent after exiting 1080p/1440p apps.
- **Reverting stuck UI scaling (no factory reset required):** Shield Display Switcher never modifies `wm size`, `wm density`, or persistent system settings. If scaling got stuck, tap **Fix UI Scaling** (or **Toggle 120Hz** then **Restore Default Mode**) to trigger a physical resolution cycle; if you want to disable custom modes permanently, tap **Restore Default Mode**, turn off **Show all supported modes in custom display modes** in Developer Options, and restart. *(Only run `adb shell wm size reset && adb shell wm density reset && adb reboot` if you previously ran manual `wm` commands.)*
- **Missing 1440p / 120Hz (or 4K120):** The app can only switch to modes reported by Android and your display's EDID (`Display.getSupportedModes()`). Ensure your TV/AVR port has **HDMI Enhanced / Deep Color** enabled and Shield Developer Options **Show all supported modes in custom display modes** is turned on. NVIDIA Shield TV hardware (HDMI 2.0b / Tegra X1+) does not expose 4K120 modes.

---

## References & License

- [Roadmap & Architecture Spec](docs/ROADMAP.md)
- [ADR-0004: Shield TV Moonlight Display Mode Switching](docs/adr/0004-shieldtv-moonlight-display-switching.md)
- [Domain Context](CONTEXT.md)
- Headless CLI/Tasker/Home Assistant companion repo: [`shield-tv-display-switcher`](https://github.com/zenthora/shield-tv-display-switcher)
- Licensed under the [MIT License](LICENSE).
