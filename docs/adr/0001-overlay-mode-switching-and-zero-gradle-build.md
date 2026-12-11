# 0001: Overlay Mode Switching and Zero-Gradle Build Pipeline

## Status

Accepted

## Context

On NVIDIA Shield TV (Android 11 / SDK 30), neither shell `cmd display` nor `settings` keys dynamically override the active HDMI resolution and refresh rate per app without root. At the same time, keeping the app lightweight (no AndroidX/Jetpack bloat, fast local and Termux builds) avoids multi-hundred-megabyte Gradle caches.

## Decision

1. **`1x1` Overlay Window for HDMI Mode Switching**: Host a `1x1`, `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_NO_LIMITS` `TYPE_APPLICATION_OVERLAY` view inside `DisplayModeService` with `WindowManager.LayoutParams.preferredDisplayModeId` set to the chosen `Display.Mode`.
2. **Strict Resolution Matching**: `DisplayModeHelper.findBestMode()` matches `width`x`height` (and `fps` within ±2.0Hz) strictly whenever dimensions are provided, never falling back to a raw integer `modeId` on a resolution miss (since mode IDs are opaque and renumbered across TVs/AVRs/EDID changes). Integer `modeId` lookup only runs when `width`/`height` are omitted.
3. **Zero-Gradle Shell Build & JVM Test Harness**: Compile resources, Java 8 bytecode, DEX, 4-byte `zipalign`, and `apksigner` signatures via `app/build.sh` targeting SDK 30 (`--min-sdk-version 26 --target-sdk-version 30`), paired with a pure-JVM `javac` + `java -ea` unit test suite (`app/test.sh`).

## Consequences

- Switching display modes works without root, ADB persistence, or focus theft during gameplay/streaming.
- Targeting SDK 30 is an intentional choice for a sideloaded Shield TV utility; migrating to target SDK 31+/34+ later requires handling background FGS launch exemptions and `foregroundServiceType`.
- Unit tests run in under two seconds locally and in CI without Gradle or Robolectric.
