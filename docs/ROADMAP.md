# Standalone App Roadmap (`shield-display-switcher-app`)

This document defines the milestones to evolve the headless `DisplayModeOverlay` engine (seeded from `shield-tv-display-switcher` v1.2) into a zero-Tasker, D-pad-operable Android TV replacement for the delisted *Refresh Rate* app.

---

## Design Principles

1. **Non-root & focus-safe**: Keep the `1x1` non-focusable `TYPE_APPLICATION_OVERLAY` + `preferredDisplayModeId` mechanism so switching modes never steals input focus from active games or media players.
2. **TV-first UX**: Every screen must be navigable with a standard 5-way D-pad remote (no touchscreen assumptions, no tiny checkboxes, clear focus highlights).
3. **Safe by default**: Switching to an unsupported HDMI timing can blank a TV. Any manual test or newly bound rule should include an automatic revert countdown unless confirmed.
4. **Power-user compatible**: Preserve the exported `DisplayModeReceiver` broadcast API (`MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, `MODE_LIST`) alongside the built-in watcher.

---

## Milestones

### M1 — Built-In Foreground App Watcher (Zero Tasker)

Goal: Replace the external Tasker profile with an in-app `AccessibilityService`.

- **Foreground watcher service (`DisplayWatcherService extends AccessibilityService`)**:
  - Listen for `TYPE_WINDOW_STATE_CHANGED` events (plus minimal `packageNames = null` filter) to track the active foreground package.
  - Maintain a **system/transient overlay ignore list** (e.g., `com.android.systemui`, volume HUDs, keyboard IMEs, launcher quick-settings overlays, and `com.shield.displayhelper` itself) so transient popups do not trigger false exits.
- **Configurable Exit-Task Debounce Guard**:
  - When leaving a matched app for an unmatched package (or home launcher), wait a configurable debounce period (default `3000ms`, matching ADR-0004) before tearing down the `DisplayModeOverlay`.
  - Cancel the pending restore immediately if the user returns to a matched app before the timer fires.
- **Rule engine & persistence**:
  - Store `packageName -> { modeId, width, height, fps, enabled }` mappings plus a global enabled toggle and debounce duration in `SharedPreferences` (exported/imported as JSON later if desired).
  - Resolve rules by `width`/`height`/`fps` first (with `modeId` fallback) so rules survive minor EDID mode-ID renumbering across reboots or TV firmware updates.
- **Safe boot behavior**:
  - Never automatically apply a non-default overlay at boot; start clean on the system default mode until a configured foreground app opens.

### M2 — D-Pad / Leanback Android TV UI

Goal: Allow full setup and per-app configuration using only the Shield remote (no PC/ADB required beyond optional initial sideload).

- **Main dashboard (`MainActivity` Leanback/TV layout)**:
  - Display current active HDMI mode (`Display.getMode()`), service status (Overlay permission + Accessibility watcher status), and quick **Toggle 120Hz** / **Restore Default** actions.
- **Supported Modes Browser**:
  - Query `display.getSupportedModes()` on the user's actual TV/Shield and group modes cleanly (e.g., `3840x2160`, `2560x1440`, `1920x1080` with exact Hz rates).
  - Show a one-line warning if no `> 100Hz` or `1440p` modes are exposed, explaining the Shield **Developer Options -> HDMI -> Show all supported modes in custom display modes** toggle.
  - **10-second auto-revert safety dialog**: When testing any mode from the UI, start a 10s countdown; if the user does not press **Keep Mode**, automatically restore the default mode.
- **Installed App Picker & Per-App Rule Editor**:
  - List launchable apps (`ACTION_MAIN` + `CATEGORY_LEANBACK_LAUNCHER` and `CATEGORY_LAUNCHER`), pinning common streaming/gaming apps (Artemis `com.limelight.qiin`, Moonlight `com.limelight`, GeForce NOW, Steam Link, Kodi, Plex) at the top.
  - Let the user pick a target mode (or **System Default**) per app.
- **Guided Permission Onboarding**:
  - Detect missing `SYSTEM_ALERT_WINDOW` and disabled `AccessibilityService` states.
  - Provide direct D-pad buttons opening `Settings.ACTION_MANAGE_OVERLAY_PERMISSION` and `Settings.ACTION_ACCESSIBILITY_SETTINGS`, plus an inline ADB fallback cheat-sheet for devices where Android TV hides system permission toggles.

### M3 — Power-User API, Build & Distribution

Goal: Make the standalone app easy to trust, verify, and automate.

- **Keep Broadcast Intent API intact**:
  - Ensure `MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, and `MODE_LIST` work seamlessly for Home Assistant (`androidtv.adb_command`) and `tvQuickActions Pro` users, updating shared state cleanly when rules and manual intents interact.
- **Build & CI**:
  - Decide whether to retain the dependency-free SDK build script (`build.sh`) or adopt a minimal Gradle project if Leanback/UI views warrant it; keep CI producing signed APKs + SHA-256 checksums on GitHub Releases.
- **Launch & Support Assets**:
  - Add TV screenshots and a short 10–15s TV info-banner demo clip showing `4K60 -> 1440p120 -> 4K60` auto-switching for community release (`r/ShieldAndroidTV`, `r/MoonlightStreaming`).
