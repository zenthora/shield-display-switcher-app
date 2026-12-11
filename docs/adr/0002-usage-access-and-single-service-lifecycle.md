# 0002: Usage Access Watcher and Single Foreground Service Lifecycle

## Status

Accepted

## Context

Android `AccessibilityService` watchers interfere with Shield TV D-pad navigation, CEC remotes, and third-party button mappers, and earlier versions of this app split foreground-app watching (`UsageWatcherService`) from overlay management (`DisplayModeService`) using `static volatile` globals. That dual-service split caused `BOOT_COMPLETED` races, `START_STICKY` desyncs, stale package tracking clobbering manual overrides, and wasted 24/7 Binder/ContentProvider polling while the Shield slept.

## Decision

1. **Usage Access Only (`UsageStatsManager`)**: Detect foreground app transitions (`UsageEvents.Event.ACTIVITY_RESUMED`) via `UsageAppWatcher` (`PACKAGE_USAGE_STATS`) instead of `AccessibilityService`.
2. **Single Unified Foreground Service**: Collapse all background responsibilities into `DisplayModeService`, which owns `UsageAppWatcher`, `AutoRevertState`, the `1x1` overlay window, and a dynamic `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF` receiver (`RECEIVER_NOT_EXPORTED` on API 33+).
3. **Event-Gated Polling & Lifecycle Hygiene**:
   - Pause polling on `ACTION_SCREEN_OFF` and resume on `ACTION_SCREEN_ON`.
   - Call `DisplayModeService` as the single source of truth from `ForegroundRuleController` (no shadow `mActiveWatchedPackage` field).
   - Keep `CONFIRM_MODE`, `REVERT_TEST`, `SYNC_STATE`, `BOOT_INIT`, and `boot_fix` un-exported and guarded by a per-process token, call `startForeground()` unconditionally in `onStartCommand()`, and gate teardown on `stopSelfResult(mLastStartId)`.

## Consequences

- Eliminates dual-service notification churn and IPC races between boot, wake, watcher, and manual mode overrides.
- Zero Accessibility conflicts with Shield remotes or button mappers, and zero background polling while the TV/Shield is asleep.
- Boot/wake UI scaling checks continue to work on wake even when **Auto-Switch** is turned OFF.
