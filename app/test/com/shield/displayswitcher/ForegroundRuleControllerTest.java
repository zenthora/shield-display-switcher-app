package com.shield.displayswitcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Unit tests for {@link ForegroundRuleController}. */
public final class ForegroundRuleControllerTest {
    private static final String PKG_MOONLIGHT = "com.limelight.qiin";
    private static final String PKG_PROJECTIVY = "com.spocky.projengmenu";
    private static final String PKG_LAUNCHER = "com.google.android.tvlauncher";
    private static final String PKG_SETTINGS = "com.android.tv.settings";
    private static final String PKG_SELF = "com.shield.displayswitcher";

    private ForegroundRuleControllerTest() {}

    public static void runAll() {
        testExitDebounceNonStarvationIssue0001();
        testTransientDipAbortsRestore();
        testZeroDebounceImmediateRestore();
        testManualOverrideAfterManualRestoreNotClobberedBug1B();
        testManualRestoreOnlyDoesNotTriggerExtraResetBug1B();
        testManualOverrideDuringDebouncePreserved();
        testRuledToRuledSwitchIsImmediate();
        testWatcherDisabledResetsRuleOverlayOnly();
    }

    private static final class FakeRuleRepository
            implements ForegroundRuleController.RuleRepository {
        boolean watcherEnabled = true;
        long debounceMs = 3000L;
        boolean showToasts = false;
        final Map<String, DisplayModeRule> rules = new HashMap<>();
        final Set<String> ignored =
                new HashSet<>(Arrays.asList("com.android.systemui", "android", PKG_SELF));

        @Override
        public boolean isWatcherEnabled() {
            return watcherEnabled;
        }

        @Override
        public boolean isIgnoredPackage(String packageName) {
            return packageName == null || packageName.isEmpty() || ignored.contains(packageName);
        }

        @Override
        public DisplayModeRule getEnabledRule(String packageName) {
            DisplayModeRule rule = rules.get(packageName);
            return (rule != null && rule.enabled) ? rule : null;
        }

        @Override
        public long getDebounceMs() {
            return debounceMs;
        }

        @Override
        public boolean isShowToasts() {
            return showToasts;
        }
    }

    private static final class FakeGateway implements ForegroundRuleController.DisplayModeGateway {
        int activeModeId = 0;
        String activeRulePackage = "";
        int applyCount = 0;
        int resetCount = 0;

        @Override
        public int getActiveOverlayModeId() {
            return activeModeId;
        }

        @Override
        public String getActiveRulePackage() {
            return activeRulePackage;
        }

        @Override
        public void applyRule(DisplayModeRule rule, boolean silent) {
            applyCount++;
            activeModeId = rule.modeId > 0 ? rule.modeId : 100;
            activeRulePackage = rule.packageName;
        }

        @Override
        public void resetMode(boolean silent) {
            resetCount++;
            activeModeId = 0;
            activeRulePackage = "";
        }

        void applyManualOverride(int modeId) {
            activeModeId = modeId;
            activeRulePackage = "";
        }
    }

    private static final class ScheduledTask {
        final Runnable runnable;
        final long triggerAtMs;

        ScheduledTask(Runnable runnable, long triggerAtMs) {
            this.runnable = runnable;
            this.triggerAtMs = triggerAtMs;
        }
    }

    private static final class VirtualScheduler implements ForegroundRuleController.Scheduler {
        long nowMs = 0L;
        final List<ScheduledTask> tasks = new ArrayList<>();

        @Override
        public void postDelayed(Runnable action, long delayMs) {
            tasks.add(new ScheduledTask(action, nowMs + delayMs));
        }

        @Override
        public void removeCallbacks(Runnable action) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                if (tasks.get(i).runnable == action) {
                    tasks.remove(i);
                }
            }
        }

        void advanceBy(long deltaMs) {
            long target = nowMs + deltaMs;
            while (true) {
                ScheduledTask next = null;
                int nextIdx = -1;
                for (int i = 0; i < tasks.size(); i++) {
                    ScheduledTask candidate = tasks.get(i);
                    if (candidate.triggerAtMs <= target
                            && (next == null || candidate.triggerAtMs < next.triggerAtMs)) {
                        next = candidate;
                        nextIdx = i;
                    }
                }
                if (next == null) {
                    break;
                }
                tasks.remove(nextIdx);
                nowMs = next.triggerAtMs;
                next.runnable.run();
            }
            nowMs = target;
        }
    }

    private static DisplayModeRule moonlightRule() {
        return new DisplayModeRule(PKG_MOONLIGHT, "Artemis", 2560, 1440, 120.0f, 96, true);
    }

    private static DisplayModeRule projectivyRule() {
        return new DisplayModeRule(PKG_PROJECTIVY, "Projectivy", 3840, 2160, 59.94f, 97, true);
    }

    private static void testExitDebounceNonStarvationIssue0001() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        controller.onForegroundPackage(PKG_MOONLIGHT);
        assert gateway.activeModeId == 96 && PKG_MOONLIGHT.equals(gateway.activeRulePackage);

        // Exiting to unruled launcher schedules a 3000ms restore.
        controller.onForegroundPackage(PKG_LAUNCHER);
        assert gateway.resetCount == 0;

        // Switching to another unruled app at 1000ms must NOT starve or reset the 3000ms timer.
        scheduler.advanceBy(1000L);
        controller.onForegroundPackage(PKG_SETTINGS);
        assert gateway.resetCount == 0;

        // Timer should fire at original t=3000ms (2000ms later), not t=4000ms.
        scheduler.advanceBy(2000L);
        assert gateway.resetCount == 1 : "Expected debounce restore at original 3000ms deadline";
        assert gateway.activeModeId == 0;
    }

    private static void testTransientDipAbortsRestore() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        controller.onForegroundPackage(PKG_MOONLIGHT);
        controller.onForegroundPackage(PKG_SETTINGS);
        scheduler.advanceBy(1500L);
        controller.onForegroundPackage(PKG_MOONLIGHT);
        scheduler.advanceBy(5000L);

        assert gateway.resetCount == 0 : "Returning within debounce must abort restore";
        assert gateway.applyCount == 1 : "Must not needlessly reapply already active rule";
    }

    private static void testZeroDebounceImmediateRestore() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.debounceMs = 0L;
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        controller.onForegroundPackage(PKG_MOONLIGHT);
        controller.onForegroundPackage(PKG_LAUNCHER);
        assert gateway.resetCount == 1 && gateway.activeModeId == 0;
    }

    private static void testManualOverrideAfterManualRestoreNotClobberedBug1B() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        // 1. Enter Moonlight -> rule applied.
        controller.onForegroundPackage(PKG_MOONLIGHT);
        assert gateway.activeModeId == 96;

        // 2. Switch to Shield Display Switcher (ignored package).
        controller.onForegroundPackage(PKG_SELF);

        // 3. Tap Restore Default, then Toggle 120Hz (manual override: sourcePackage="").
        gateway.resetMode(true);
        gateway.applyManualOverride(96);

        // 4. Exit to unruled launcher and wait past debounce.
        controller.onForegroundPackage(PKG_LAUNCHER);
        scheduler.advanceBy(5000L);

        assert gateway.activeModeId == 96
                : "Manual override must survive exiting to unruled launcher";
        assert gateway.resetCount == 1
                : "Expected only the user's manual reset, not a watcher reset";
    }

    private static void testManualRestoreOnlyDoesNotTriggerExtraResetBug1B() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        controller.onForegroundPackage(PKG_MOONLIGHT);
        controller.onForegroundPackage(PKG_SELF);
        gateway.resetMode(true); // user manually restored default

        controller.onForegroundPackage(PKG_LAUNCHER);
        scheduler.advanceBy(5000L);

        assert gateway.resetCount == 1
                : "Expected no redundant ACTION_MODE_RESET after user already restored default";
    }

    private static void testManualOverrideDuringDebouncePreserved() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        controller.onForegroundPackage(PKG_MOONLIGHT);
        controller.onForegroundPackage(PKG_LAUNCHER);
        scheduler.advanceBy(1000L);
        gateway.applyManualOverride(99);
        scheduler.advanceBy(3000L);

        assert gateway.activeModeId == 99
                : "Manual override applied during debounce must not be reset when debounce expires";
        assert gateway.resetCount == 0;
    }

    private static void testRuledToRuledSwitchIsImmediate() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        repo.rules.put(PKG_PROJECTIVY, projectivyRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        controller.onForegroundPackage(PKG_MOONLIGHT);
        controller.onForegroundPackage(PKG_SETTINGS); // starts debounce
        scheduler.advanceBy(1000L);
        controller.onForegroundPackage(PKG_PROJECTIVY); // cancels debounce & switches immediately

        assert gateway.activeModeId == 97 && PKG_PROJECTIVY.equals(gateway.activeRulePackage);
        assert gateway.resetCount == 0;
        scheduler.advanceBy(5000L);
        assert gateway.activeModeId == 97 && gateway.resetCount == 0;
    }

    private static void testWatcherDisabledResetsRuleOverlayOnly() {
        FakeRuleRepository repo = new FakeRuleRepository();
        repo.rules.put(PKG_MOONLIGHT, moonlightRule());
        FakeGateway gateway = new FakeGateway();
        VirtualScheduler scheduler = new VirtualScheduler();
        ForegroundRuleController controller =
                new ForegroundRuleController(repo, gateway, scheduler);

        // Rule overlay active -> watcher disabled -> resets overlay.
        controller.onForegroundPackage(PKG_MOONLIGHT);
        repo.watcherEnabled = false;
        controller.clearStateAndResetRuleOverlay();
        assert gateway.resetCount == 1 && gateway.activeModeId == 0;

        // Manual override active -> watcher disabled -> leaves manual override intact.
        gateway.applyManualOverride(96);
        controller.clearStateAndResetRuleOverlay();
        assert gateway.resetCount == 1 && gateway.activeModeId == 96;
    }
}
