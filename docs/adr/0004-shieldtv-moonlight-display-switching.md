# 0004: Shield TV Moonlight Display Mode Switching

Drive NVIDIA Shield TV Pro (Android 11) 1440p120 display mode switching via `ShieldDisplayHelper` (`DisplayModeOverlay` + `DisplayModeReceiver`) triggered by a Tasker `Send Intent` (`877`) profile watching `com.limelight.qiin`, using `Flash` (`548`) with `<se>false</se>` instead of `Say` (`559`) and keeping an Exit-Task Debounce Guard on restore.

## Status

Accepted

## Context

On NVIDIA Shield TV Pro (`mdarcy`, Android 11 / SDK 30), the system defaults to `3840x2160 @ 59.94Hz` (mode `1012`), while game streaming via Moonlight/Artemis targets `2560x1440 @ 120Hz` (mode `1011`). Three constraints and failures shaped this design:

1. **No Android 11 CLI mode switcher**: On Android 11, `cmd display` exposes no display-mode switching subcommand. Display mode changes require a window setting `WindowManager.LayoutParams.preferredDisplayModeId` (with `SYSTEM_ALERT_WINDOW`).
2. **Package & ghost-state drift**: The active streaming client on Shield TV is `com.limelight.qiin` (Artemis/Moonlight fork), not `com.limelight`. In addition, both `com.shield.displayhelper` and `com.google.android.tts` existed on device as Ghost Packages (`pkg=null` with missing `/data/app/` directories), leaving no installed Android TTS engine (`tts_enabled_plugins=null`).
3. **Tasker `559` vs `548` mismatch and strict stop-on-error**: Earlier Tasker XMLs emitted action code `559` intending a toast (`Flash`), because `.agents/skills/tasker-xml/SKILL.md` misdocumented `559` as `Flash`. In Tasker (`6.7.6-beta`), `559` is `Say` (TTS) and `548` is `Flash`. Without a TTS engine, `Say` (`559`) failed TTS initialization and aborted `Switch To 1440p120` before reaching `Send Intent` (`877`), because Tasker's `se` (Stop On Error) defaults to `true` when `<se>` is omitted.

## Considered Options

- **Shell `cmd display` / `settings` mutations**: Rejected; Android 11 `cmd display` lacks mode switching, and `settings` keys (`resolution_ui_filter`, `refreshrate_ui_filter`) do not dynamically override active HDMI mode per-app.
- **Keep `Say` (`559`) for status feedback**: Rejected; requires installing and maintaining a TTS engine on a headless TV box and adds audio interruption over game streams for trivial status feedback.
- **Launch `ShieldDisplayHelper` via `Activity` (`arg9=1`) vs `DisplayModeReceiver` (`arg9=0`)**: Rejected Activity-only launch because launching an Activity risks stealing foreground focus from `com.limelight.qiin` and re-triggering profile exit/entry loops; `DisplayModeReceiver` starts `DisplayModeService` cleanly in the background.

## Decision

1. **Overlay-Based Mode Switcher via Broadcast**: Reinstall `com.shield.displayhelper` cleanly (uninstalling any Ghost Package first and granting `SYSTEM_ALERT_WINDOW`) and trigger `.DisplayModeReceiver` using Tasker `Send Intent` (`877`, `arg9=0`) rather than launching an Activity.
2. **Match Active Streaming Package**: Bind the `Moonlight Active` Tasker Profile to `com.limelight.qiin`.
3. **Toast Feedback with Action Error Continuation**: Replace `Say` (`559`) status steps with `Flash` (`548`) and set `<se>false</se>` on non-critical status actions so display mode switching never aborts if a toast fails.
4. **Exit-Task Debounce Guard**: Retain the 3-second `Wait` (`30`) followed by `If %PACTIVE ~ *,Moonlight Active,*` → `Stop` (`137`) at the start of `Restore Display Mode` so transient overlays or quick app-switcher dips do not prematurely tear down the `DisplayModeOverlay`.

## Consequences

- `Switch To 1440p120` and `Restore Display Mode` no longer depend on Android TTS (`com.google.android.tts`).
- `ShieldDisplayHelper` requires `SYSTEM_ALERT_WINDOW` (`appops set com.shield.displayhelper SYSTEM_ALERT_WINDOW allow`) and must remain installed to provide the `1x1` overlay.
- Exiting `com.limelight.qiin` incurs an intentional 3-second delay before restoring 4K60, trading instantaneous restore for immunity to transient focus loss.
