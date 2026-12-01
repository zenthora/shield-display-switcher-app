# Standalone App Roadmap (`shield-display-switcher-app`)

This document tracks the milestones to evolve the headless `DisplayModeOverlay` engine (seeded from `shield-tv-display-switcher` v1.2) into a zero-Tasker, D-pad-operable Android TV replacement for the delisted *Refresh Rate* app.

---

## Design Principles

1. **Non-root & focus-safe**: Keep the `1x1` non-focusable `TYPE_APPLICATION_OVERLAY` + `preferredDisplayModeId` mechanism so switching modes never steals input focus from active games or media players.
2. **TV-first UX**: Every screen is navigable with a standard 5-way D-pad remote with clear focus highlights.
3. **Safe by default**: Manual mode tests use a 10-second automatic revert countdown unless explicitly confirmed.
4. **Power-user compatible**: Preserve the exported `DisplayModeReceiver` broadcast API (`MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, `MODE_LIST`) alongside the built-in watcher.

---

## Milestones

### M1 — Built-In Foreground App Watcher (Zero Tasker) — **Implemented (`v0.1.0` / `v0.2.0`)**

- **Dual watcher backends (`ForegroundRuleController`)**:
  - **Usage Access watcher (`UsageWatcherService`, default in `v0.2.0`)**: Uses `UsageStatsManager.queryEvents` (`PACKAGE_USAGE_STATS`) so users can keep Android Accessibility completely off and avoid Shield TV D-pad / remapper conflicts, with `WatcherBootReceiver` resuming cleanly after reboot when permitted.
  - **Accessibility watcher (`DisplayWatcherService`, optional)**: `AccessibilityService` (`TYPE_WINDOW_STATE_CHANGED`, `canRetrieveWindowContent="false"`) with one-click `disableSelf()` support from the TV UI.
  - **Off mode**: Manual toggles and broadcast intents only.
- Transient overlay ignore list (`com.android.systemui`, `android`, IMEs, permission controller, `com.shield.displayswitcher`, `com.shield.displayhelper`).
- Configurable Exit-Task Debounce Guard (`RuleStore`, default `3000ms`, cycling `0s` / `1.5s` / `3.0s` / `5.0s`).
- `SharedPreferences`-backed `RuleStore` + `DisplayModeRule` resolving `width`x`height`@`fps` first with `modeId` fallback so rules survive EDID mode-ID renumbering.
- Safe boot behavior (never auto-applies an HDMI override on boot).

### M2 — D-Pad / Leanback Android TV UI — **Implemented (`v0.1.0`)**

- `MainActivity` 10-foot dark TV dashboard with live active HDMI mode, overlay status, permission status, and Developer Options warning banner when `1440p` or `>100Hz` modes are missing.
- Supported Modes Browser (`DisplayModeHelper.getSortedSupportedModes`) with **10-second auto-revert safety dialog** (`EXTRA_AUTO_REVERT_MS` + `ACTION_CONFIRM_MODE`).
- Installed App Picker (`CATEGORY_LEANBACK_LAUNCHER` + `CATEGORY_LAUNCHER`) pinning streaming/gaming/media packages at the top, plus per-app rule editing/pausing/testing/removal.
- Permissions & Setup dialog with direct Settings intents and ADB fallback commands.

### M3 — Distribution, Polish & Community Launch — **Planned**

- On-device verification across NVIDIA Shield TV Pro (Android 11) and Android TV 12/14+ devices.
- Optional JSON backup/restore of `RuleStore` rules and custom app-icon artwork.
- Signed GitHub Releases APK (`v0.1.0` / `v1.0.0`) with consistent release keystore.
- TV info-banner demo clip (`4K60 -> 1440p120 -> 4K60`) and screenshots for `r/ShieldAndroidTV` and `r/MoonlightStreaming`.
