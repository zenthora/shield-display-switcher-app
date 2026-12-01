# Shield TV & Tasker Display Automation

Canonical domain concepts and vocabulary for the `shield-tv-display-switcher` project.

## Language

**DisplayModeOverlay**:
A minimal `1x1` system overlay window (`TYPE_APPLICATION_OVERLAY`) whose `preferredDisplayModeId` forces the Android TV display pipeline to hold a target resolution and refresh rate while active.
_Avoid_: Resolution hack, fake window

**DisplayModeReceiver**:
The exported broadcast receiver component inside the display-helper app that accepts mode-switch and reset intents (`MODE_120HZ`, `MODE_SET`, `MODE_RESET`) without stealing foreground focus from the streaming client.
_Avoid_: Intent launcher, background activity

**Tasker Profile**:
A declarative trigger-to-task binding (such as foreground app state or system event) paired with optional entry and exit tasks.
_Avoid_: Automation rule, background script

**Tasker Project**:
An importable Tasker bundle (`.prj.xml`) grouping related profiles, tasks, and project-scoped configuration as a single deployable unit.
_Avoid_: Tasker backup, profile collection

**Exit-Task Debounce Guard**:
The wait-and-recheck gate at the start of an exit task (`Wait` followed by checking `%PACTIVE`) that aborts teardown if the triggering profile reactivated during a transient focus interruption.
_Avoid_: Sleep check, race workaround

**Action Error Continuation**:
The per-action XML setting (`<se>false</se>`) allowing a Tasker task to proceed past a failing non-critical step instead of halting on Tasker's default stop-on-error behavior.
_Avoid_: Ignore errors flag, try-catch

**Ghost Package**:
An Android package record still registered in PackageManager (`pkg=null`) whose `/data/app/` code directory is missing from disk, causing installs or component lookups to fail until uninstalled and reinstalled.
_Avoid_: Corrupt app, phantom APK
