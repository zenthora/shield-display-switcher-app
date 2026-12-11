# Shield Display Switcher App (`shield-display-switcher-app`)

Canonical domain concepts and vocabulary for the `shield-display-switcher-app` project.

## Language

**DisplayModeOverlay**:
A minimal `1x1` non-focusable, non-touchable `TYPE_APPLICATION_OVERLAY` window whose `preferredDisplayModeId` holds a target HDMI resolution and refresh rate without stealing input focus from streaming or media apps.
_Avoid_: Resolution hack, fake window

**DisplayModeService**:
The single foreground service owning the `DisplayModeOverlay`, the `AutoRevertState` confirmation timer, the post-boot/wake `4K UI Scaling Cycle`, `ACTION_SCREEN_ON`/`ACTION_SCREEN_OFF` handling, and `UsageAppWatcher`.
_Avoid_: Dual-service watcher, background helper service

**DisplayModeReceiver**:
The exported broadcast receiver accepting public `com.shield.MODE_*` automation intents (`MODE_120HZ`, `MODE_SET`, `MODE_TOGGLE`, `MODE_RESET`, `MODE_LIST`, `MODE_FIX_SCALING`) for ADB, Home Assistant, and button mappers without launching an Activity.
_Avoid_: Intent launcher, background activity

**DisplayModeRule**:
A persisted per-app rule (`RuleStore`) binding a package name to a target `width`, `height`, `fps`, `modeId`, and `enabled` state. Lookup via `DisplayModeHelper.findBestMode()` matches `width`x`height` (and closest `fps` within ±2.0Hz) strictly when dimensions are specified, using `modeId` only when resolution is omitted.
_Avoid_: Hardcoded mode ID mapping

**UsageAppWatcher**:
The non-Accessibility foreground-app watcher component inside `DisplayModeService` backed by `UsageStatsManager.queryEvents()` (`ACTIVITY_RESUMED`), pausing polling while the display is off (`ACTION_SCREEN_OFF`) and delegating rule matching to `ForegroundRuleController`.
_Avoid_: Accessibility watcher, always-on polling service

**Exit-Task Debounce Guard**:
The configurable wait-and-recheck delay (`0s`, `1.5s`, `3.0s`, `5.0s`) inside `ForegroundRuleController` when leaving a ruled app for an unruled package, preventing transient system/IME/permission overlays from prematurely tearing down the `DisplayModeOverlay` while leaving manual overrides untouched.
_Avoid_: Sleep check, race workaround

**Auto-Revert Safety Guard**:
The 10-second confirmation timer (`AutoRevertState`) used when testing unverified display modes from `MainActivity` or `MODE_SET` with `auto_revert_ms`, ensuring both timeout expiration and **Revert Now** restore the exact prior overlay mode or system default.
_Avoid_: Blind reset fallback

**4K UI Scaling Cycle**:
The temporary physical resolution switch (`1080p -> prior/4K`) triggered manually (**Fix UI Scaling** / `MODE_FIX_SCALING`) or once per affected boot/wake (**Boot Scale Fix**) when Shield TV drops its `1920x1080` WindowManager override (`>=3840x2160` at `<=320dpi`).
_Avoid_: Persistent `wm size` override
