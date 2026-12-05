# 0001: Auto-revert never fires on app exit when exit debounce > 0s

- **Status:** Verified on Shield TV
- **Priority:** High (P0)
- **Affects:** `v1.0.0` (introduced in `a1677f0` when `UsageWatcherService` was added)
- **Component:** `UsageWatcherService`, `ForegroundRuleController`, `MainActivity`
- **Source:** User report (`SeanOS10` on `r/MoonlightStreaming`)

---

## Problem Summary

Opening a ruled app (e.g., Moonlight / Artemis configured for `1440p120`) switches the HDMI display mode cleanly, but exiting the app back to the launcher or another unruled app never reverts to the system default mode (e.g., `4K60`) while the Shield TV remains awake, for any non-zero Exit Debounce setting (`1.5s`, default `3.0s`, `5.0s`).

Auto-revert currently only succeeds if:
- Exit Debounce is set to `0.0s`,
- the Shield goes to sleep (`!PowerManager.isInteractive()` pauses polling), or
- the user switches into another app that has its own matching rule (for example, a Projectivy Launcher rule).

---

## Root Cause

### Primary Bug: Exit Debounce Starvation

1. `UsageWatcherService.pollForegroundApp()` (`app/src/com/shield/displayswitcher/UsageWatcherService.java:182-229`) polls every `POLL_INTERVAL_MS = 1000L` using `start = mLastEventTimestamp - OVERLAP_LOOKBACK_MS` (`2000L`) and initializes `latestTs = mLastEventTimestamp`.
2. Inside the event loop (`UsageWatcherService.java:216`), the condition:
   ```java
   if (!mRuleStore.isIgnoredPackage(pkg) && ts >= latestTs)
   ```
   re-matches the **same already-processed event** at `ts == mLastEventTimestamp` on every 1-second poll and repeatedly calls `mController.onForegroundPackage(latestPkg)`.
3. In `ForegroundRuleController.onForegroundPackage()` (`app/src/com/shield/displayswitcher/ForegroundRuleController.java:49-51`), any unruled foreground package calls `scheduleRestore()`, which unconditionally calls `cancelPendingRestore()` (line 61) and posts a fresh `debounceMs` (`3000L` by default) delayed runnable.
4. Because `1000ms < 3000ms` (as well as `< 1500ms` and `< 5000ms`), each 1-second poll cancels and restarts the restore countdown indefinitely.

### Related Defects in the Same Code Path

1. **Manual Restore re-overridden after 1s:** Entering `MainActivity` directly from a ruled app (`com.shield.displayswitcher` is in `RuleStore.IGNORED_PACKAGES`, `RuleStore.java:44`) and tapping **Restore Default Mode** resets `sActiveOverlayModeId` to `0`. One second later, the stale re-emitted ruled-app event hits `DisplayModeService.getActiveOverlayModeId() == 0` (`ForegroundRuleController.java:44`) and immediately re-applies the overlay.
2. **Unbounded `queryEvents` window when idle:** Because `start` anchors on `mLastEventTimestamp - 2000L`, remaining in a single app for hours causes every 1-second poll to scan an ever-growing multi-hour `UsageEvents` window.
3. **Orphaned rule overlay on watcher stop/restart or rule pause/removal:**
   - `UsageWatcherService.stopWatcherCleanly()` (`UsageWatcherService.java:166-179`) and `ForegroundRuleController.onForegroundPackage()` when `!mRuleStore.isWatcherEnabled()` (`ForegroundRuleController.java:30-33`) call `clearState()` without resetting an active rule-driven overlay.
   - If Android restarts `UsageWatcherService` (`START_STICKY`), `mActiveWatchedPackage` starts as `null` even while `DisplayModeService.getActiveOverlayModeId() > 0` and `DisplayModeService.getActiveRulePackage()` is non-empty, so later exiting the ruled app never triggers restore.
   - Pausing or removing the currently active rule in `MainActivity` (`MainActivity.java:518-520`, `562-568`) leaves that rule's overlay active until a manual reset.

---

## Fix Plan

### 1. `app/src/com/shield/displayswitcher/UsageWatcherService.java`

- Add `private long mLastPollTimestamp = 0L;` alongside `mLastEventTimestamp = 0L;` and reset both when polling starts in `onStartCommand()` and in `stopWatcherCleanly()`.
- In `pollForegroundApp()`:
  - Guard against backward wall-clock jumps (e.g., NTP sync): if `now < mLastEventTimestamp`, reset `mLastEventTimestamp = 0L`; if `now < mLastPollTimestamp`, reset `mLastPollTimestamp = 0L`.
  - Compute a bounded query window:
    ```java
    long minStart = Math.max(0L, now - INITIAL_LOOKBACK_MS);
    long start = (mLastPollTimestamp > 0L && mLastPollTimestamp <= now)
            ? Math.max(minStart, mLastPollTimestamp - OVERLAP_LOOKBACK_MS)
            : minStart;
    ```
  - Advance `mLastPollTimestamp = now;` once `events != null`.
  - Only accept strictly newer events across polls while preserving chronological tie-breaking within the same poll:
    ```java
    if (!mRuleStore.isIgnoredPackage(pkg) && ts > mLastEventTimestamp && ts >= latestTs) {
        latestTs = ts;
        latestPkg = pkg;
    }
    ```
  - Only update `mLastEventTimestamp = latestTs;` and call `mController.onForegroundPackage(latestPkg);` when `latestPkg != null` (i.e., an actual new foreground transition occurred).
- In `stopWatcherCleanly()` (explicit disable or revoked permission — **not** `onDestroy()`, where an OS memory kill should not yank a user mid-game): call `mController.clearStateAndResetRuleOverlay()` so turning Auto-Switch OFF cleanly removes any rule-driven overlay while leaving manual overrides intact.

### 2. `app/src/com/shield/displayswitcher/ForegroundRuleController.java`

- Add helper `hasActiveRuleOverlay()`:
  - Returns `mActiveWatchedPackage != null || (DisplayModeService.getActiveOverlayModeId() > 0 && !DisplayModeService.getActiveRulePackage().isEmpty())`.
  - Ensures manual overrides (`sourcePkg == ""`, e.g., **Toggle 120Hz** or **Supported Modes Browser**) remain untouched by the watcher.
- Update `onForegroundPackage(String packageName)`:
  - When `!mRuleStore.isWatcherEnabled()`: call `clearStateAndResetRuleOverlay()` and return.
  - When `rule != null`: keep `cancelPendingRestore()`, apply if `!packageName.equals(mActiveWatchedPackage) || DisplayModeService.getActiveOverlayModeId() == 0` (preserving instant ruled-app-to-ruled-app transitions such as Moonlight -> Projectivy Launcher).
  - Otherwise (`rule == null`): check `else if (hasActiveRuleOverlay())` and call `scheduleRestore()`.
- Harden `scheduleRestore()`:
  - If `mPendingRestore != null`, return immediately so repeated unruled foreground events (e.g., Launcher -> another unruled app during the debounce window) do **not** starve or restart an already-running restore countdown.
  - If `debounceMs <= 0L`, restore synchronously immediately (`clearState()` + `dispatchReset()`).
  - Inside `mPendingRestore.run()`, check `hasActiveRuleOverlay()` (not only `mActiveWatchedPackage != null`) before resetting `mActiveWatchedPackage = null` and calling `dispatchReset()`.
- Add `clearStateAndResetRuleOverlay()`:
  - Check `boolean shouldReset = hasActiveRuleOverlay();`, call `clearState()`, and if `shouldReset`, call `dispatchReset()`.

### 3. `app/src/com/shield/displayswitcher/MainActivity.java`

- Add helper `resetOverlayIfRuleActive(String packageName)` that checks `DisplayModeService.getActiveOverlayModeId() > 0 && packageName.equals(DisplayModeService.getActiveRulePackage())` and dispatches `DisplayModeService.ACTION_MODE_RESET`.
- Invoke `resetOverlayIfRuleActive(...)` when pausing an active rule (`showRuleActionsDialog`, lines 562-564) or removing an active rule (`showRuleActionsDialog`, lines 565-568, and `showModeSelectionForApp`, lines 518-520).

---

## Edge Cases & Compatibility

- **Ruled-to-ruled transitions (e.g., Projectivy Launcher default-mode hotfix):** Remains instant; `rule != null` cancels any pending restore and applies the target rule immediately, and subsequently entering an unruled app cleanly restores default after debounce.
- **Transient focus dips within debounce window:** Returning to a ruled app within `debounceMs` emits a new `ACTIVITY_RESUMED` (`ts > mLastEventTimestamp`), cancels `mPendingRestore`, and keeps the display mode without flicker.
- **Manual overrides untouched:** **Toggle 120Hz** and **Supported Modes Browser** leave `sourcePkg` empty (`""`), so `hasActiveRuleOverlay()` returns `false` and the watcher does not reset them.
- **OS service kill mid-stream:** `UsageWatcherService.onDestroy()` calls `clearState()` only (does not dispatch reset), while `hasActiveRuleOverlay()` allows a restarted watcher to still restore when the user later exits the app.

---

## Verification Plan

- **Local build & static verification:** Passed (`google-java-format --aosp --dry-run --set-exit-if-changed`, `prek run --all-files`, and `bash ./app/build.sh` with `apksigner verify` on `app/build/ShieldDisplaySwitcher.apk`).
- **On-device Shield TV verification:** Passed on `SHIELD Android TV` (`mdarcy`, `RQ1A.210105.003.7825230_4387.0822`) after in-place `adb install -r` upgrade:
  - **Baseline `v1.0.0` reproduction (`Exit Debounce: 3.0s`):** Launching `com.limelight.qiin` switched to `mActiveModeId=96` (`2560x1440 @ 120.00Hz`); exiting to unruled `com.android.tv.settings/.MainSettings` for >5s produced zero `DisplaySwitcher` restore logs while `mActiveModeId` stayed `96` and `DisplayModeService` remained foreground.
  - **Test 1 (`3.0s` debounce auto-revert):** `com.limelight.qiin` (`mActiveModeId=96`) -> `com.android.tv.settings` -> logged `Debounce expired after leaving com.limelight.qiin; restoring default display mode` -> `Overlay removed. Reverted to system default display mode.`, `mActiveModeId=97` (`3840x2160 @ 59.94Hz`), `DisplayModeService` stopped, `UsageWatcherService` running.
  - **Test 2 (Ruled-to-ruled -> unruled exit):** `com.limelight.qiin` (`mActiveModeId=96`) -> `com.spocky.projengmenu` instantly switched (`Matched foreground app com.spocky.projengmenu -> 3840x2160 @ 59.94Hz`, `mActiveModeId=97`) -> `com.android.tv.settings` logged `Debounce expired after leaving com.spocky.projengmenu; restoring default display mode` -> `Overlay removed. Reverted to system default display mode.`, `mActiveModeId=97`.
  - **Test 3 (Manual Restore Default from `MainActivity`):** While `com.limelight.qiin` held `mActiveModeId=96`, pressing `Restore Default Mode` logged `Overlay removed. Reverted to system default display mode.` and stayed at `mActiveModeId=97` over >4s with zero 1s re-apply.
  - **Test 4 (Auto-Switch OFF & manual `Toggle 120Hz` preservation):** Toggling Auto-Switch OFF while `com.limelight.qiin` was active logged `Watcher stopped; restoring default display mode` -> `UsageWatcherService stopped` -> `Overlay removed. Reverted to system default display mode.` (`mActiveModeId=97`). Re-enabling Auto-Switch, switching briefly to Settings, then triggering manual `Toggle 120Hz` (`mActiveModeId=96`) and entering `com.android.tv.settings` for >5s kept `mActiveModeId=96` with zero restore logs; `Restore Default Mode` reverted cleanly to `mActiveModeId=97`.
  - **Test 5 (`5.0s` debounce, transient focus dip, & `0.0s` immediate restore):** With `Exit Debounce: 5.0s`, staying in `com.android.tv.settings` triggered `Debounce expired` (`mActiveModeId=97`), while a brief dip to `com.android.tv.settings` and back to `com.limelight.qiin` kept `mActiveModeId=96` across >6s with zero restore logs. With `Exit Debounce: 0.0s`, exiting `com.limelight.qiin` to `com.android.tv.settings` logged `Immediate restore after leaving com.limelight.qiin; restoring default display mode` -> `Overlay removed. Reverted to system default display mode.` (`mActiveModeId=97`).
  - **Restored device metrics:** `Auto-Switch: ON`, `Exit Debounce: 0.0s`, `Switch Toasts: OFF`, all 3 user rules preserved, Projectivy Launcher active (`mActiveModeId=97`), `wm size` (`Physical size: 3840x2160`, `Override size: 1920x1080`), `wm density` (`Physical density: 320`), `UsageWatcherService` running.

### Formatting & Static Checks

```bash
google-java-format --aosp --dry-run --set-exit-if-changed app/src/com/shield/displayswitcher/*.java
# or: prek run --all-files
bash -n app/build.sh scripts/deploy_to_shield.sh
```

### Build

```bash
bash ./app/build.sh
```
Verify `apksigner verify` passes on `app/build/ShieldDisplaySwitcher.apk`.

### On-Device Shield TV / ADB `logcat -s DisplaySwitcher` Test Matrix

1. **Default `3.0s` debounce:** Open Moonlight (`1440p120`) -> exit to an unruled launcher -> verify `Debounce expired after leaving ...; restoring default display mode` and `Overlay removed` log ~3-4s after exit, and HDMI reverts to `4K60`.
2. **`0.0s` debounce:** Exit Moonlight -> verify immediate restore without waiting.
3. **Transient focus dip (`3.0s` debounce):** Leave Moonlight for <3s and return -> verify `Debounce guard aborted restore` and no HDMI drop.
4. **Manual restore from app:** Open Moonlight -> switch directly to Shield Display Switcher -> tap **Restore Default Mode** -> wait 5s -> verify overlay stays inactive (no 1s re-apply).
5. **Auto-Switch OFF while active:** Open Moonlight -> disable Auto-Switch -> verify active rule overlay resets cleanly (while a manual **Toggle 120Hz** override stays active when Auto-Switch is OFF).
6. **Ruled-to-ruled switch:** Moonlight (`1440p120`) -> Projectivy Launcher (`4K60` rule) -> unruled app -> verify instant switch to Projectivy's rule and clean overlay removal on entering the unruled app.
