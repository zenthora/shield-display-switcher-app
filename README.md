# Shield Display Switcher App (`shield-display-switcher-app`)

Standalone, open-source per-app **display mode and refresh rate switcher** for **NVIDIA Shield TV** and **Android TV** — built as a zero-Tasker, no-root replacement for the delisted *Refresh Rate* (`mobi.bytearray.refreshrate`) utility.

> **Status (`v0.1.0` — M1 & M2 Implemented)**: Includes the built-in `AccessibilityService` foreground app watcher, configurable Exit-Task Debounce Guard, D-pad Android TV UI with live mode browser + 10-second auto-revert safety dialog, and full backwards compatibility with the `com.shield.MODE_*` broadcast API. See [docs/ROADMAP.md](docs/ROADMAP.md) for M3 distribution items.

---

## Features

- **Zero-Tasker Per-App Switching (`M1`)**: `DisplayWatcherService` (`AccessibilityService`) watches `TYPE_WINDOW_STATE_CHANGED` transitions and applies your per-app rule automatically, ignoring transient system/IME/permission overlays.
- **Configurable Exit-Task Debounce Guard**: Waits (`0s` / `1.5s` / `3.0s` / `5.0s`, default `3.0s`) before restoring the default HDMI mode when leaving a watched app so transient focus dips do not cause HDMI resync flicker.
- **D-Pad Android TV UI (`M2`)**:
  - Live active HDMI mode & permission status dashboard.
  - **Supported Modes Browser** querying `display.getSupportedModes()` with a **10-second auto-revert safety dialog** when testing modes.
  - **Installed App Picker** pinning popular streaming & media apps (Artemis, Moonlight, GeForce NOW, Steam Link, RetroArch, Kodi, Plex, Jellyfin, SmartTube).
  - **Permissions & Setup** screen with direct shortcuts to Overlay and Accessibility settings plus ADB fallback commands.
- **Power-User Intent API Preserved**: Still exposes `com.shield.MODE_120HZ`, `MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, and `MODE_LIST` on `com.shield.displayswitcher/.DisplayModeReceiver`.

---

## Prerequisites & Shield Setup

1. **TV / AVR EDID**: Your TV (and any AVR/soundbar in between) must support the target resolution/refresh rate.
2. **Unlock 1440p / extended modes on NVIDIA Shield TV**:
   - **Settings -> Device Preferences -> About** -> click **Build** 7 times to enable **Developer Options**.
   - **Settings -> Device Preferences -> Developer Options -> HDMI** -> enable **Show all supported modes in custom display modes**.
3. **Target / Development Device**: **NVIDIA Shield TV Pro (`mdarcy`)** running **SHIELD Experience `9.2.4` (`33.2.0.400`)** — Android 11 (SDK 30), build `RQ1A.210105.003.7825230_4387.0822`, security patch `2026-01-05`.

---

## Build & Install

No Gradle or AndroidX dependencies are required — only standard Android SDK build tools (`aapt2`, `d8`, `apksigner`) and JDK 8+:

```bash
./app/build.sh
```

Deploy to your Shield TV over ADB (optionally enabling the Accessibility watcher service in one command):

```bash
./scripts/deploy_to_shield.sh --install-apk --enable-accessibility <SHIELD_IP>:5555
```

Or manually via `adb`:

```bash
adb -s <SHIELD_IP>:5555 install -r app/build/ShieldDisplaySwitcher.apk
adb -s <SHIELD_IP>:5555 shell appops set com.shield.displayswitcher SYSTEM_ALERT_WINDOW allow
```

Then open **Shield Display Switcher** on your Shield TV to grant any remaining permissions (or use `--enable-accessibility` above) and bind your apps to target display modes.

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

---

## References & License

- [Roadmap & Architecture Spec](docs/ROADMAP.md)
- [ADR-0004: Shield TV Moonlight Display Mode Switching](docs/adr/0004-shieldtv-moonlight-display-switching.md)
- [Domain Context](CONTEXT.md)
- Origin headless helper repo: [`shield-tv-display-switcher`](https://github.com/zenthora/shield-tv-display-switcher)
- Licensed under the [MIT License](LICENSE).
