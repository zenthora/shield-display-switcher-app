# Standalone App Roadmap (`shield-display-switcher-app`)

This document tracks the architecture and milestones for `shield-display-switcher-app`, a zero-Tasker, no-root, no-Accessibility replacement for the delisted *Refresh Rate* app built on the `DisplayModeOverlay` engine from [`shield-tv-display-switcher`](https://github.com/zenthora/shield-tv-display-switcher).

---

## Design Principles

1. **Non-root & focus-safe**: Keep the `1x1` non-focusable `TYPE_APPLICATION_OVERLAY` + `preferredDisplayModeId` mechanism so switching modes never steals input focus from active games or media players.
2. **Zero Accessibility conflicts**: Use `UsageStatsManager` (`PACKAGE_USAGE_STATS`) instead of `AccessibilityService` so Shield TV D-pad navigation and button remappers are never interfered with, and pause polling while the screen is off.
3. **Safe by default**: Manual mode tests use a 10-second automatic revert countdown (`AutoRevertState`) restoring the exact prior mode or default on timeout or **Revert Now**, and **Boot Scale Fix** avoids touching `wm size`/`wm density`.
4. **Power-user compatible**: Preserve the exported `DisplayModeReceiver` broadcast API (`MODE_120HZ`, `MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, `MODE_LIST`, `MODE_FIX_SCALING`) alongside the built-in watcher.

---

## Milestones

### M1 — Built-In Foreground App Watcher (Zero Tasker, Zero Accessibility) — **Shipped**

- Unified `DisplayModeService` owning `UsageAppWatcher` (`UsageStatsManager.queryEvents` on `ACTIVITY_RESUMED`), `AutoRevertState`, `ACTION_SCREEN_ON`/`ACTION_SCREEN_OFF` sleep gating, and `WatcherBootReceiver` startup.
- `ForegroundRuleController` using `DisplayModeService` as the single source of truth (no shadow state) with transient overlay ignore list (`com.android.systemui`, `android`, IMEs, permission controller, `com.shield.displayswitcher`, `com.shield.displayhelper`).
- Configurable Exit-Task Debounce Guard (`RuleStore`, default `3000ms`, cycling `0s` / `1.5s` / `3.0s` / `5.0s`) and **Auto-Switch: ON / OFF** toggle.
- `SharedPreferences`-backed `RuleStore` + `DisplayModeRule` with strict `width`x`height`@`fps` matching in `DisplayModeHelper.findBestMode()` (`modeId`-only lookup when dimensions are omitted).
- Safe boot behavior (never auto-applies an HDMI override on boot) plus opt-in `Boot Scale Fix` (`1080p -> 4K` resolution cycle on affected boot or wake).

### M2 — Android TV UI, Build Hygiene & Unit Tests — **Shipped**

- `MainActivity` 10-foot dark TV dashboard preserving `mSafetyDialog` across resolution/density changes (`android:configChanges`) and preserving D-pad focus across rule refreshes.
- Supported Modes Browser (`DisplayModeHelper.getSortedSupportedModes`) with **10-second auto-revert safety dialog**.
- Async Installed App Picker (`CATEGORY_LEANBACK_LAUNCHER` + `CATEGORY_LAUNCHER`) pinning popular streaming/gaming/media packages, plus per-app rule editing/pausing/testing/removal.
- Zero-Gradle `app/build.sh` (`zipalign -p -f 4` + `apksigner` with hard-fail release signing on `v*` tags) and pure-JVM unit test suite (`app/test.sh`) verified in CI.

### M3 — Future Enhancements — **Planned**

- Optional JSON backup/restore of `RuleStore` rules.
- Custom app-icon artwork and TV banner polish.
- Android 12+/14+ migration (`targetSdkVersion` 31+/34+): background FGS start restriction handling, mandatory `foregroundServiceType` declaration, and verification reports across non-Shield Android TV devices.
