# Standalone App Roadmap (`shield-display-switcher-app`)

This document tracks the architecture and milestones for `shield-display-switcher-app`, a zero-Tasker, no-root, no-Accessibility replacement for the delisted *Refresh Rate* app built on the `DisplayModeOverlay` engine from [`shield-tv-display-switcher`](https://github.com/zenthora/shield-tv-display-switcher).

---

## Design Principles

1. **Non-root & focus-safe**: Keep the `1x1` non-focusable `TYPE_APPLICATION_OVERLAY` + `preferredDisplayModeId` mechanism so switching modes never steals input focus from active games or media players.
2. **Zero Accessibility conflicts**: Use `UsageStatsManager` (`PACKAGE_USAGE_STATS`) instead of `AccessibilityService` so Shield TV D-pad navigation and button remappers are never interfered with.
3. **Safe by default**: Manual mode tests use a 10-second automatic revert countdown unless explicitly confirmed.
4. **Power-user compatible**: Preserve the exported `DisplayModeReceiver` broadcast API (`MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, `MODE_LIST`) alongside the built-in watcher.

---

## Milestones

### M1 — Built-In Foreground App Watcher (Zero Tasker, Zero Accessibility) — **Shipped (`v1.0.0`)**

- `UsageWatcherService` using `UsageStatsManager.queryEvents` (`PACKAGE_USAGE_STATS`) with `WatcherBootReceiver` resuming cleanly after reboot when permitted.
- `ForegroundRuleController` with transient overlay ignore list (`com.android.systemui`, `android`, IMEs, permission controller, `com.shield.displayswitcher`, `com.shield.displayhelper`).
- Configurable Exit-Task Debounce Guard (`RuleStore`, default `3000ms`, cycling `0s` / `1.5s` / `3.0s` / `5.0s`) and **Auto-Switch: ON / OFF** toggle.
- `SharedPreferences`-backed `RuleStore` + `DisplayModeRule` resolving `width`x`height`@`fps` first with `modeId` fallback so rules survive EDID mode-ID renumbering.
- Safe boot behavior (never auto-applies an HDMI override on boot).

### M2 — Android TV UI & Safety Flows — **Shipped (`v1.0.0`)**

- `MainActivity` 10-foot dark TV dashboard with live active HDMI mode, overlay status, permission status, and Developer Options warning banner when `1440p` or `>100Hz` modes are missing.
- Supported Modes Browser (`DisplayModeHelper.getSortedSupportedModes`) with **10-second auto-revert safety dialog** (`EXTRA_AUTO_REVERT_MS` + `ACTION_CONFIRM_MODE`).
- Installed App Picker (`CATEGORY_LEANBACK_LAUNCHER` + `CATEGORY_LAUNCHER`) pinning streaming/gaming/media packages at the top, plus per-app rule editing/pausing/testing/removal.
- Permissions & Setup dialog with direct Usage Access and Overlay Settings intents and ADB fallback commands.

### M3 — Post-1.0 Enhancements — **Planned**

- Optional JSON backup/restore of `RuleStore` rules.
- Custom app-icon artwork and TV banner polish.
- Verification reports across Android TV 12 / 14+ devices.
