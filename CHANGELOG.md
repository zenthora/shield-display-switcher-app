## [1.1.1] - 2026-12-11

### 🐛 Bug Fixes

- *(core)* Harden mode resolution, fix rule shadow state, and add unit tests
- *(service)* Unify foreground service, fix safety revert, boot/wake race, and FGS lifecycle
- *(ui)* Preserve safety dialog and D-pad focus, load apps async, and modernize lambdas

### 📚 Documentation

- Rewrite CONTEXT.md, replace Tasker ADR with app ADRs, and update README/ROADMAP

### 💼 Other

- *(ci)* Add zipalign, enforce release signing on tags, and harden CI/deploy
## [1.1.0] - 2026-12-05

### 🚀 Features

- *(scaling)* Add opt-in boot scaling fix, dashboard repair button, and MODE_FIX_SCALING

### 📚 Documentation

- Document Fix UI Scaling, Boot Scale Fix, and MODE_FIX_SCALING
## [1.0.1] - 2026-12-05

### 🐛 Bug Fixes

- *(watcher)* Prevent exit debounce starvation blocking auto-revert

### 📚 Documentation

- Document Shield TV DPI workaround and issue 0001 verification
## [1.0.0] - 2026-12-01

### 🚀 Features

- Add Shield TV display mode helper and Tasker profile
- *(app)* Implement M1 AccessibilityService watcher and M2 Android TV UI
- *(app)* Add UsageStats watcher mode so Accessibility can be turned off

### 🐛 Bug Fixes

- *(helper)* Fix FGS lifecycle crashes, add MODE_TOGGLE and MODE_LIST
- *(ci)* Update workflow for app layout and shell keystore check

### 📚 Documentation

- Rewrite README with ADB, Home Assistant, remote and Tasker recipes
- Initialize standalone Android TV app README and roadmap
- Update README and ROADMAP for M1/M2 implementation
- Document Shield Experience 9.2.4 target firmware version in README
- Document Usage Access watcher mode in README and ROADMAP
- Finalize v1.0.0 README and ROADMAP for public release

### 🚜 Refactor

- *(app)* Drop Accessibility watcher in favor of Usage Access only

### ⚙️ Miscellaneous Tasks

- Add prek hooks and git-cliff configuration
- Configure full prek hooks and cross-platform build scripts
- Remove prebuilt APK, generalize deploy script, add MIT license and CI
