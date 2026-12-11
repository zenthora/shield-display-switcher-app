package com.shield.displayswitcher;

/** Unit tests for {@link UsageAppWatcher}. */
public final class UsageAppWatcherTest {
    private UsageAppWatcherTest() {}

    public static void runAll() {
        testComputeQueryWindowStart();
    }

    private static void testComputeQueryWindowStart() {
        long initialLookback = 600000L;
        long overlap = 2000L;

        // First poll uses initial lookback.
        long start1 =
                UsageAppWatcher.computeQueryWindowStart(1_000_000L, 0L, initialLookback, overlap);
        assert start1 == 400_000L : "Expected 600s initial lookback";

        // Subsequent poll uses 2s overlap from lastPollTimestamp.
        long start2 =
                UsageAppWatcher.computeQueryWindowStart(
                        1_001_000L, 1_000_000L, initialLookback, overlap);
        assert start2 == 998_000L : "Expected 2s overlap lookback";

        // Long idle gap is bounded by initialLookback so queryEvents never scans unbounded history.
        long startLongGap =
                UsageAppWatcher.computeQueryWindowStart(
                        2_000_000L, 1_000_000L, initialLookback, overlap);
        assert startLongGap == 1_400_000L : "Expected lookback bounded by initialLookbackMs";

        // Backward wall-clock jump (lastPollTimestamp > now) falls back to minStart.
        long startClockBack =
                UsageAppWatcher.computeQueryWindowStart(
                        900_000L, 1_000_000L, initialLookback, overlap);
        assert startClockBack == 300_000L : "Expected backward clock jump to reset window";

        // Small timestamps clamp cleanly at 0.
        long startSmall =
                UsageAppWatcher.computeQueryWindowStart(500L, 0L, initialLookback, overlap);
        assert startSmall == 0L : "Expected timestamp clamp >= 0";
    }
}
