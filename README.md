# Shield TV Display Switcher (`shield-tv-display-switcher`)

Headless Android TV display-mode switcher for **NVIDIA Shield TV / Shield TV Pro** (`Android 11 / SDK 30`, no root required).

Because the NVIDIA Shield TV uses an HDMI 2.0b port, it cannot output 4K @ 120Hz — it maxes out at **4K @ 60Hz** for media/UI or **1440p @ 120Hz / 1080p @ 120Hz** for game streaming (Moonlight, Artemis, GeForce NOW). Leaving the Shield permanently set to 1440p120 degrades 4K playback and can trigger the Shield UI-scaling glitch on reboot.

**Shield Display Helper** (`com.shield.displayhelper`) solves this by attaching an invisible `1x1` non-focusable `TYPE_APPLICATION_OVERLAY` window with `WindowManager.LayoutParams.preferredDisplayModeId` on demand, letting you keep your Shield at **4K60** by default and switch to **1440p120 / 1080p120** (or any display mode exposed by your TV) via **ADB**, **Home Assistant**, **remote button mappers (`tvQuickActions Pro` / Button Mapper)**, **launcher icon tap**, or **Tasker**.

---

## Prerequisites & Limitations

1. **TV / AVR EDID support**: Your TV (and any AV receiver or soundbar in the HDMI chain) must report the target mode (e.g., `2560x1440 @ 120Hz` or `1920x1080 @ 120Hz`) to the Shield. Many AVRs block `1440p120` EDID timings while allowing `1080p120`.
2. **Unlock extended display modes on the Shield** (required for `1440p120` and some custom modes):
   - Go to **Settings -> Device Preferences -> About** and click **Build** 7 times to enable **Developer Options**.
   - Go to **Settings -> Device Preferences -> Developer Options -> HDMI** and enable **Show all supported modes in custom display modes**.
3. **No root required**, but the helper app needs the **Display over other apps** (`SYSTEM_ALERT_WINDOW`) permission.
4. **How `preferredDisplayModeId` works**: Android only holds the requested display mode while the `1x1` overlay service is running (shown by a low-priority ongoing notification). Sending `com.shield.MODE_RESET` (or toggling off) removes the overlay and restores the Shield's system default mode (e.g., `4K60`).

---

## Installation

### 1. Get the APK
- Download `ShieldDisplayHelper.apk` from **GitHub Releases** (built by CI), or build it locally from source:
  ```bash
  ./shield-display-helper/build.sh
  ```

### 2. Install & Grant Overlay Permission
Using ADB (enable **Settings -> Device Preferences -> Developer Options -> Network debugging** on your Shield):

```bash
adb connect <SHIELD_IP>:5555
adb install -r shield-display-helper/build/ShieldDisplayHelper.apk
adb shell appops set com.shield.displayhelper SYSTEM_ALERT_WINDOW allow
```

Or use the deployment helper script (add `--skip-tasker` if you don't use Tasker):

```bash
./scripts/deploy_to_shield.sh --install-apk [--skip-tasker] <SHIELD_IP>:5555
```

### 3. Verify Supported Modes on Your TV
Run `MODE_LIST` and inspect `logcat` to see the exact `mode_id`, resolution, and refresh rate pairs your Shield + TV expose:

```bash
adb shell am broadcast -a com.shield.MODE_LIST -n com.shield.displayhelper/.DisplayModeReceiver
adb logcat -d -s DisplayModeHelper
```

---

## Broadcast Intent API

Target component: `com.shield.displayhelper/.DisplayModeReceiver` (you can also launch `com.shield.displayhelper/.MainActivity` from the Android TV launcher or a button mapper to toggle 120Hz on/off).

| Action | Description | Supported Extras |
| :--- | :--- | :--- |
| `com.shield.MODE_120HZ` | Picks highest `2560x1440` > 100Hz mode, falling back to `1920x1080` > 100Hz. | `silent` (`boolean`, optional) |
| `com.shield.MODE_SET` | Switches to a specific `mode_id` or `width` + `height` (+ optional `fps`, closest match within ±2Hz). | `mode_id` (`int`), or `width` (`int`) + `height` (`int`) + `fps` (`float`/`int`/`string`), `silent` (`boolean`) |
| `com.shield.MODE_TOGGLE` | Restores default if an overlay is active; otherwise applies `MODE_SET` extras (if given) or `MODE_120HZ`. | Same as `MODE_SET`, plus `silent` (`boolean`) |
| `com.shield.MODE_RESET` | Removes the overlay and restores the Shield's system default display mode. | `silent` (`boolean`, optional) |
| `com.shield.MODE_LIST` | Logs all `Display.Mode` entries (with `[ACTIVE]` marker) to `logcat` tag `DisplayModeHelper`. | `silent` (`boolean`, optional) |

---

## Trigger Recipes (No Tasker Required!)

### 1. Direct ADB Commands

```bash
# Auto-switch to 1440p120 (or 1080p120 fallback)
adb shell am broadcast -a com.shield.MODE_120HZ -n com.shield.displayhelper/.DisplayModeReceiver

# Switch to an exact resolution & refresh rate (e.g. 1080p @ 120Hz or 1440p @ 120Hz)
adb shell am broadcast -a com.shield.MODE_SET \
  -n com.shield.displayhelper/.DisplayModeReceiver \
  --ei width 2560 --ei height 1440 --ef fps 120.0

# Toggle 120Hz <-> system default (4K60)
adb shell am broadcast -a com.shield.MODE_TOGGLE -n com.shield.displayhelper/.DisplayModeReceiver

# Restore system default (4K60)
adb shell am broadcast -a com.shield.MODE_RESET -n com.shield.displayhelper/.DisplayModeReceiver
```

### 2. Home Assistant (`androidtv.adb_command`)

Using the [Android Debug Bridge](https://www.home-assistant.io/integrations/androidtv/) integration, you can trigger mode switches when Moonlight/Artemis opens or from a dashboard button:

```yaml
action: androidtv.adb_command
target:
  entity_id: media_player.nvidia_shield
data:
  command: >-
    am broadcast -a com.shield.MODE_TOGGLE
    -n com.shield.displayhelper/.DisplayModeReceiver
```

### 3. Remote Button / Launcher (`tvQuickActions Pro`, Button Mapper, or App Icon)

- **App icon**: Clicking **Shield Display Helper** in the Android TV launcher triggers `com.shield.MODE_TOGGLE` (one click enables 120Hz, clicking again restores 4K60).
- **Button mappers (`tvQuickActions Pro` / Button Mapper)**: Bind a remote shortcut (e.g., long-press Menu) to launch **Shield Display Helper** or send a broadcast intent with action `com.shield.MODE_TOGGLE` to `com.shield.displayhelper/.DisplayModeReceiver`.

### 4. Tasker (Automatic Per-App Switching)

Verified Tasker `6.7.6-beta` XML configurations are included in `tasker/`:

- [`tasker/Moonlight_120Hz.prj.xml`](tasker/Moonlight_120Hz.prj.xml) — Full project for **Artemis** (`com.limelight.qiin`), requesting `2560x1440@120Hz`.
- [`tasker/Moonlight_Official_120Hz.prj.xml`](tasker/Moonlight_Official_120Hz.prj.xml) — Full project for official **Moonlight** (`com.limelight`), sending `com.shield.MODE_120HZ` (auto-selects `1440p120` with `1080p120` fallback).
- [`tasker/Moonlight_Active.prf.xml`](tasker/Moonlight_Active.prf.xml) — Standalone importable profile for Artemis.

To import in Tasker on the Shield TV:
1. Push files with `./scripts/deploy_to_shield.sh <SHIELD_IP>:5555`.
2. Long-press the **Projects** tab -> **Import Project** -> select `/storage/emulated/0/Download/Moonlight_120Hz.prj.xml` (or `Moonlight_Official_120Hz.prj.xml`).
3. Ensure Tasker is enabled and `Shield Display Helper` has `SYSTEM_ALERT_WINDOW` allowed.

Both profiles include a 3-second **Exit-Task Debounce Guard** (`Wait 3s` -> abort if `%PACTIVE` reactivated) so quick system overlays or transient focus dips do not prematurely drop back to 4K60.

---

## Building from Source

No Gradle or AndroidX dependencies are required — only standard Android SDK build tools (`aapt2`, `d8`, `apksigner`) and JDK 8+ (`javac`):

```bash
./shield-display-helper/build.sh
```

The signed APK is written to `shield-display-helper/build/ShieldDisplayHelper.apk`.

---

## Troubleshooting

- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE` when upgrading**: Local builds use an auto-generated debug keystore (`shield-display-helper/build/debug.keystore`). If switching between a CI-signed APK and a locally built APK, uninstall first:
  ```bash
  adb uninstall com.shield.displayhelper
  adb install shield-display-helper/build/ShieldDisplayHelper.apk
  adb shell appops set com.shield.displayhelper SYSTEM_ALERT_WINDOW allow
  ```
- **Toast says `No 120Hz mode supported`**: Enable **Developer Options -> HDMI -> Show all supported modes in custom display modes** on the Shield, then run `com.shield.MODE_LIST` and check `adb logcat -d -s DisplayModeHelper`. If `1440p120` is still missing, test connecting the Shield directly to the TV instead of through an AVR/soundbar.
- **Permission error on overlay**: Re-run `adb shell appops set com.shield.displayhelper SYSTEM_ALERT_WINDOW allow` or toggle **Settings -> Apps -> Special app access -> Display over other apps -> Shield Display Helper**.

---

## References & License

- [ADR-0004: Shield TV Moonlight Display Mode Switching](docs/adr/0004-shieldtv-moonlight-display-switching.md)
- [Domain Context](CONTEXT.md)
- Licensed under the [MIT License](LICENSE).
