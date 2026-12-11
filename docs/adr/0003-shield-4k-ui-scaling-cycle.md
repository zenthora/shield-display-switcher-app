# 0003: Physical Resolution Cycle for Shield TV 4K UI Scaling Bug

## Status

Accepted

## Context

When NVIDIA Shield TV Developer Options **Show all supported modes in custom display modes** is enabled, Shield TV firmware intermittently boots without applying its normal `1920x1080` WindowManager override size, leaving menus and custom launchers rendered at raw `3840x2160` (`320dpi`, half linear size). Modifying `wm size` or `wm density` directly can persist broken state across HDMI swaps, and refresh-rate-only switches at `3840x2160` do not reinstate the override.

## Decision

1. **Non-Destructive Detection Heuristic**: Detect affected boots via `DisplayModeHelper.isBroken4kUiScaling()` (`physical >= 3840x2160`, `realMetrics >= 3840x2160`, and `densityDpi <= 320`), avoiding false positives on native 4K `640dpi` Android TV 12+ UIs.
2. **Temporary Resolution Cycle (`1080p -> prior/4K`)**: Briefly apply an alternate physical resolution (`1920x1080` preferred, falling back to `2560x1440` or another non-4K mode) for 1.5 seconds via `DisplayModeOverlay`, then restore the prior overlay or system default without writing persistent `wm` overrides.
3. **Safe Boot/Wake Deferral**: When **Boot Scale Fix** is enabled, `DisplayModeService` checks interactive state after a 2-second handshake delay; if asleep at boot, it waits for `ACTION_SCREEN_ON` and only records `lastBootFixCount` after verifying `SYSTEM_ALERT_WINDOW` and interactive state.

## Consequences

- Restores Shield TV UI scaling cleanly on demand (**Fix UI Scaling** / `com.shield.MODE_FIX_SCALING`) or automatically once per affected boot/wake, regardless of whether **Auto-Switch** is ON or OFF.
- Never mutates system settings or leaves persistent `wm size`/`wm density` overrides behind.
