package com.shield.displayswitcher;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Handler;
import android.util.Log;

/**
 * Non-Accessibility foreground-app watcher backed by {@link UsageStatsManager#queryEvents}. Owned
 * by {@link DisplayModeService} and paused whenever the display is non-interactive.
 */
public final class UsageAppWatcher {
    private static final String TAG = "DisplaySwitcher";
    private static final long POLL_INTERVAL_MS = 1000L;
    private static final long INITIAL_LOOKBACK_MS = 600000L;
    private static final long OVERLAP_LOOKBACK_MS = 2000L;

    /** Host service callbacks for interactive state, scaling locks, and permission revocation. */
    public interface Callbacks {
        boolean isInteractive();

        boolean isScalingFixBusy();

        void onWatcherRevoked();
    }

    private final Context mContext;
    private final RuleStore mRuleStore;
    private final UsageStatsManager mUsageStatsManager;
    private final Handler mHandler;
    private final Callbacks mCallbacks;
    private final ForegroundRuleController mController;

    private boolean mActive = false;
    private boolean mPolling = false;
    private long mLastEventTimestamp = 0L;
    private long mLastPollTimestamp = 0L;

    private final Runnable mPollRunnable =
            new Runnable() {
                @Override
                public void run() {
                    if (!mActive || !mPolling) {
                        return;
                    }
                    if (!isEligible()) {
                        mCallbacks.onWatcherRevoked();
                        return;
                    }
                    pollForegroundApp();
                    if (mActive && mPolling) {
                        mHandler.postDelayed(this, POLL_INTERVAL_MS);
                    }
                }
            };

    public UsageAppWatcher(
            Context context,
            RuleStore ruleStore,
            ForegroundRuleController.DisplayModeGateway gateway,
            final Handler handler,
            Callbacks callbacks) {
        mContext = context.getApplicationContext();
        mRuleStore = ruleStore;
        mUsageStatsManager =
                (UsageStatsManager) mContext.getSystemService(Context.USAGE_STATS_SERVICE);
        mHandler = handler;
        mCallbacks = callbacks;
        mController =
                new ForegroundRuleController(
                        ruleStore,
                        gateway,
                        new ForegroundRuleController.Scheduler() {
                            @Override
                            public void postDelayed(Runnable action, long delayMs) {
                                handler.postDelayed(action, delayMs);
                            }

                            @Override
                            public void removeCallbacks(Runnable action) {
                                handler.removeCallbacks(action);
                            }
                        });
    }

    public boolean isEligible() {
        return RuleStore.WATCHER_MODE_USAGE_STATS.equals(mRuleStore.getWatcherMode())
                && DisplayModeHelper.hasUsageStatsPermission(mContext)
                && mUsageStatsManager != null;
    }

    public boolean isActive() {
        return mActive;
    }

    public void start(boolean interactive) {
        if (!mActive) {
            mActive = true;
            mLastEventTimestamp = 0L;
            mLastPollTimestamp = 0L;
            Log.i(TAG, "UsageAppWatcher started");
        }
        if (interactive) {
            resumePolling();
        } else {
            pausePolling();
        }
    }

    public void pausePolling() {
        mPolling = false;
        mHandler.removeCallbacks(mPollRunnable);
    }

    public void resumePolling() {
        if (!mActive) {
            return;
        }
        if (!isEligible()) {
            mCallbacks.onWatcherRevoked();
            return;
        }
        if (!mPolling) {
            mPolling = true;
            mHandler.removeCallbacks(mPollRunnable);
            mHandler.post(mPollRunnable);
        }
    }

    public void stopAndResetRuleOverlay() {
        boolean wasActive = mActive;
        pausePolling();
        mActive = false;
        mLastEventTimestamp = 0L;
        mLastPollTimestamp = 0L;
        mController.clearStateAndResetRuleOverlay();
        if (wasActive) {
            Log.i(TAG, "UsageAppWatcher stopped");
        }
    }

    public void stopWithoutReset() {
        pausePolling();
        mActive = false;
        mLastEventTimestamp = 0L;
        mLastPollTimestamp = 0L;
        mController.clearState();
    }

    /** Aborts any pending exit-debounce restore when the user manually changes or resets modes. */
    public void onManualOverlayChange() {
        mController.cancelPendingRestore();
    }

    private void pollForegroundApp() {
        if (!mCallbacks.isInteractive()) {
            pausePolling();
            return;
        }
        if (mCallbacks.isScalingFixBusy()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < mLastEventTimestamp) {
            mLastEventTimestamp = 0L;
        }
        if (now < mLastPollTimestamp) {
            mLastPollTimestamp = 0L;
        }
        long start =
                computeQueryWindowStart(
                        now, mLastPollTimestamp, INITIAL_LOOKBACK_MS, OVERLAP_LOOKBACK_MS);

        UsageEvents events;
        try {
            events = mUsageStatsManager.queryEvents(start, now);
        } catch (Exception e) {
            Log.e(TAG, "Failed to query UsageEvents", e);
            return;
        }
        if (events == null) {
            return;
        }
        mLastPollTimestamp = now;

        UsageEvents.Event event = new UsageEvents.Event();
        String latestPkg = null;
        long latestTs = mLastEventTimestamp;

        while (events.hasNextEvent()) {
            if (!events.getNextEvent(event)) {
                break;
            }
            if (event.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                String pkg = event.getPackageName();
                long ts = event.getTimeStamp();
                if (!mRuleStore.isIgnoredPackage(pkg)
                        && ts > mLastEventTimestamp
                        && ts >= latestTs) {
                    latestTs = ts;
                    latestPkg = pkg;
                }
            }
        }

        if (latestPkg != null) {
            mLastEventTimestamp = latestTs;
            mController.onForegroundPackage(latestPkg);
        }
    }

    /** Computes a bounded UsageEvents lookback window start timestamp. */
    public static long computeQueryWindowStart(
            long now, long lastPollTimestamp, long initialLookbackMs, long overlapLookbackMs) {
        long safeNow = Math.max(0L, now);
        long minStart = Math.max(0L, safeNow - initialLookbackMs);
        if (lastPollTimestamp > 0L && lastPollTimestamp <= safeNow) {
            return Math.max(minStart, lastPollTimestamp - overlapLookbackMs);
        }
        return minStart;
    }
}
