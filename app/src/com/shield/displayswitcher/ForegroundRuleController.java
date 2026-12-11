package com.shield.displayswitcher;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Foreground-package rule matcher and Exit-Task Debounce Guard used by the foreground app watcher.
 */
public class ForegroundRuleController {
    private static final String TAG = "DisplaySwitcher";

    /** Read-only repository of watcher configuration and per-app rules. */
    public interface RuleRepository {
        boolean isWatcherEnabled();

        boolean isIgnoredPackage(String packageName);

        DisplayModeRule getEnabledRule(String packageName);

        long getDebounceMs();

        boolean isShowToasts();
    }

    /** Gateway to query and update the active display mode overlay. */
    public interface DisplayModeGateway {
        int getActiveOverlayModeId();

        String getActiveRulePackage();

        void applyRule(DisplayModeRule rule, boolean silent);

        void resetMode(boolean silent);
    }

    /** Scheduler abstraction enabling deterministic JVM unit testing without Android Looper. */
    public interface Scheduler {
        void postDelayed(Runnable action, long delayMs);

        void removeCallbacks(Runnable action);
    }

    private final RuleRepository mRuleStore;
    private final DisplayModeGateway mGateway;
    private final Scheduler mScheduler;
    private Runnable mPendingRestore;
    private String mLastObservedPackage = "";

    public ForegroundRuleController(Context context, RuleStore ruleStore) {
        this(ruleStore, createServiceGateway(context), createMainLooperScheduler());
    }

    public ForegroundRuleController(
            RuleRepository ruleRepository, DisplayModeGateway gateway, Scheduler scheduler) {
        mRuleStore = ruleRepository;
        mGateway = gateway;
        mScheduler = scheduler;
    }

    /** Evaluates a newly observed foreground package against enabled per-app rules. */
    public void onForegroundPackage(String packageName) {
        if (!mRuleStore.isWatcherEnabled()) {
            clearStateAndResetRuleOverlay();
            return;
        }
        if (mRuleStore.isIgnoredPackage(packageName)) {
            return;
        }

        mLastObservedPackage = packageName;
        DisplayModeRule rule = mRuleStore.getEnabledRule(packageName);

        if (rule != null) {
            cancelPendingRestore();
            if (mGateway.getActiveOverlayModeId() == 0
                    || !packageName.equals(mGateway.getActiveRulePackage())) {
                Log.i(TAG, "Matched foreground app " + packageName + " -> " + rule.describeMode());
                mGateway.applyRule(rule, !mRuleStore.isShowToasts());
            }
        } else if (hasActiveRuleOverlay()) {
            scheduleRestore();
        }
    }

    /** Cancels any pending debounce restore and clears observed foreground state. */
    public void clearState() {
        cancelPendingRestore();
        mLastObservedPackage = "";
    }

    /**
     * Clears watcher state and removes any active rule-driven overlay (leaves manual overrides
     * intact).
     */
    public void clearStateAndResetRuleOverlay() {
        boolean shouldReset = hasActiveRuleOverlay();
        clearState();
        if (shouldReset) {
            Log.i(TAG, "Watcher stopped; restoring default display mode");
            mGateway.resetMode(!mRuleStore.isShowToasts());
        }
    }

    /** Cancels a scheduled exit-debounce restore without altering overlay state. */
    public void cancelPendingRestore() {
        if (mPendingRestore != null) {
            mScheduler.removeCallbacks(mPendingRestore);
            mPendingRestore = null;
        }
    }

    private boolean hasActiveRuleOverlay() {
        String activeRulePkg = mGateway.getActiveRulePackage();
        return mGateway.getActiveOverlayModeId() > 0
                && activeRulePkg != null
                && !activeRulePkg.isEmpty();
    }

    private String activePackageForLog() {
        String pkg = mGateway.getActiveRulePackage();
        return (pkg != null && !pkg.isEmpty()) ? pkg : "ruled app";
    }

    private void scheduleRestore() {
        if (mPendingRestore != null) {
            return;
        }
        long debounceMs = mRuleStore.getDebounceMs();
        if (debounceMs <= 0L) {
            if (hasActiveRuleOverlay()) {
                Log.i(
                        TAG,
                        "Immediate restore after leaving "
                                + activePackageForLog()
                                + "; restoring default display mode");
                mGateway.resetMode(!mRuleStore.isShowToasts());
            }
            return;
        }
        mPendingRestore =
                new Runnable() {
                    @Override
                    public void run() {
                        mPendingRestore = null;
                        if (mRuleStore.isWatcherEnabled()
                                && mRuleStore.getEnabledRule(mLastObservedPackage) != null) {
                            Log.d(
                                    TAG,
                                    "Debounce guard aborted restore; foreground returned to "
                                            + mLastObservedPackage);
                            return;
                        }
                        if (hasActiveRuleOverlay()) {
                            Log.i(
                                    TAG,
                                    "Debounce expired after leaving "
                                            + activePackageForLog()
                                            + "; restoring default display mode");
                            mGateway.resetMode(!mRuleStore.isShowToasts());
                        }
                    }
                };
        mScheduler.postDelayed(mPendingRestore, debounceMs);
    }

    private static Scheduler createMainLooperScheduler() {
        final Handler handler = new Handler(Looper.getMainLooper());
        return new Scheduler() {
            @Override
            public void postDelayed(Runnable action, long delayMs) {
                handler.postDelayed(action, delayMs);
            }

            @Override
            public void removeCallbacks(Runnable action) {
                handler.removeCallbacks(action);
            }
        };
    }

    private static DisplayModeGateway createServiceGateway(final Context context) {
        final Context appContext = context.getApplicationContext();
        return new DisplayModeGateway() {
            @Override
            public int getActiveOverlayModeId() {
                return DisplayModeService.getActiveOverlayModeId();
            }

            @Override
            public String getActiveRulePackage() {
                return DisplayModeService.getActiveRulePackage();
            }

            @Override
            public void applyRule(DisplayModeRule rule, boolean silent) {
                Intent serviceIntent = new Intent(appContext, DisplayModeService.class);
                serviceIntent.setAction(DisplayModeService.ACTION_MODE_SET);
                serviceIntent.putExtra(DisplayModeService.EXTRA_WIDTH, rule.width);
                serviceIntent.putExtra(DisplayModeService.EXTRA_HEIGHT, rule.height);
                serviceIntent.putExtra(DisplayModeService.EXTRA_FPS, rule.fps);
                serviceIntent.putExtra(DisplayModeService.EXTRA_MODE_ID, rule.modeId);
                serviceIntent.putExtra(DisplayModeService.EXTRA_SOURCE_PACKAGE, rule.packageName);
                serviceIntent.putExtra(DisplayModeService.EXTRA_SILENT, silent);
                startModeService(appContext, serviceIntent);
            }

            @Override
            public void resetMode(boolean silent) {
                Intent serviceIntent = new Intent(appContext, DisplayModeService.class);
                serviceIntent.setAction(DisplayModeService.ACTION_MODE_RESET);
                serviceIntent.putExtra(DisplayModeService.EXTRA_SILENT, silent);
                startModeService(appContext, serviceIntent);
            }
        };
    }

    private static void startModeService(Context context, Intent serviceIntent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
        } catch (Exception e) {
            Log.e(TAG, "ForegroundRuleController failed to start DisplayModeService", e);
        }
    }
}
