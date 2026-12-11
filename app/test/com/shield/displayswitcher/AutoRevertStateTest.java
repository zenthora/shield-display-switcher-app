package com.shield.displayswitcher;

import com.shield.displayswitcher.AutoRevertState.PendingRevert;

/** Unit tests for {@link AutoRevertState}. */
public final class AutoRevertStateTest {
    private AutoRevertStateTest() {}

    public static void runAll() {
        testRevertNowAndTimeoutConsumeSamePriorMode();
        testNestedUnconfirmedTestPreservesOriginalPriorState();
        testConfirmOrClearDisarmsPendingRevert();
    }

    private static void testRevertNowAndTimeoutConsumeSamePriorMode() {
        AutoRevertState state = new AutoRevertState();
        // Testing from an already-active confirmed mode (e.g., 1080p120 id=12).
        state.onTestModeApplied(12, "1920x1080 @ 120.00Hz (id=12)", "", false);
        assert state.hasPendingRevert();

        PendingRevert revert = state.consumePendingRevert();
        assert revert != null;
        assert revert.priorModeId == 12;
        assert "1920x1080 @ 120.00Hz (id=12)".equals(revert.priorDescription);
        assert "".equals(revert.priorSourcePkg);
        assert !revert.silent;
        assert !state.hasPendingRevert() : "Consuming pending revert must clear it";
        assert state.consumePendingRevert() == null : "Double revert must be a no-op";

        // Testing from system default (priorModeId == 0).
        state.onTestModeApplied(0, "", "", true);
        PendingRevert defaultRevert = state.consumePendingRevert();
        assert defaultRevert != null && defaultRevert.priorModeId == 0 && defaultRevert.silent;
    }

    private static void testNestedUnconfirmedTestPreservesOriginalPriorState() {
        AutoRevertState state = new AutoRevertState();
        // Confirmed prior mode was 4K60 (id=97).
        state.onTestModeApplied(97, "3840x2160 @ 59.94Hz (id=97)", "", false);
        // Before confirming or reverting, a second unconfirmed test runs (prior was unstable
        // mode=42).
        PendingRevert preserved =
                state.onTestModeApplied(42, "720x480 @ 59.94Hz (id=42)", "", true);

        assert preserved.priorModeId == 97
                : "Nested unconfirmed test must preserve original confirmed mode";
        assert "3840x2160 @ 59.94Hz (id=97)".equals(preserved.priorDescription);
    }

    private static void testConfirmOrClearDisarmsPendingRevert() {
        AutoRevertState state = new AutoRevertState();
        state.onTestModeApplied(97, "3840x2160 @ 59.94Hz (id=97)", "com.limelight.qiin", false);
        assert state.hasPendingRevert();

        state.clear();
        assert !state.hasPendingRevert();
        assert state.consumePendingRevert() == null;
    }
}
