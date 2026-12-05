package com.shield.displayswitcher;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Foreground-package rule matcher and Exit-Task Debounce Guard used by {@link UsageWatcherService}.
 */
public class ForegroundRuleController {
    private static final String TAG = "DisplaySwitcher";

    private final Context mContext;
    private final RuleStore mRuleStore;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Runnable mPendingRestore;
    private String mLastObservedPackage = "";
    private String mActiveWatchedPackage = null;

    public ForegroundRuleController(Context context, RuleStore ruleStore) {
        mContext = context.getApplicationContext();
        mRuleStore = ruleStore;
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
            if (!packageName.equals(mActiveWatchedPackage)
                    || DisplayModeService.getActiveOverlayModeId() == 0) {
                mActiveWatchedPackage = packageName;
                Log.i(TAG, "Matched foreground app " + packageName + " -> " + rule.describeMode());
                dispatchApplyRule(rule);
            }
        } else if (hasActiveRuleOverlay()) {
            scheduleRestore();
        }
    }

    /** Cancels any pending debounce restore and clears the tracked active rule package. */
    public void clearState() {
        cancelPendingRestore();
        mActiveWatchedPackage = null;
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
            dispatchReset();
        }
    }

    private boolean hasActiveRuleOverlay() {
        String activeRulePkg = DisplayModeService.getActiveRulePackage();
        return mActiveWatchedPackage != null
                || (DisplayModeService.getActiveOverlayModeId() > 0
                        && activeRulePkg != null
                        && !activeRulePkg.isEmpty());
    }

    private String activePackageForLog() {
        return mActiveWatchedPackage != null
                ? mActiveWatchedPackage
                : DisplayModeService.getActiveRulePackage();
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
                mActiveWatchedPackage = null;
                dispatchReset();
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
                            mActiveWatchedPackage = null;
                            dispatchReset();
                        }
                    }
                };
        mHandler.postDelayed(mPendingRestore, debounceMs);
    }

    private void cancelPendingRestore() {
        if (mPendingRestore != null) {
            mHandler.removeCallbacks(mPendingRestore);
            mPendingRestore = null;
        }
    }

    private void dispatchApplyRule(DisplayModeRule rule) {
        Intent serviceIntent = new Intent(mContext, DisplayModeService.class);
        serviceIntent.setAction(DisplayModeService.ACTION_MODE_SET);
        serviceIntent.putExtra(DisplayModeService.EXTRA_WIDTH, rule.width);
        serviceIntent.putExtra(DisplayModeService.EXTRA_HEIGHT, rule.height);
        serviceIntent.putExtra(DisplayModeService.EXTRA_FPS, rule.fps);
        serviceIntent.putExtra(DisplayModeService.EXTRA_MODE_ID, rule.modeId);
        serviceIntent.putExtra(DisplayModeService.EXTRA_SOURCE_PACKAGE, rule.packageName);
        serviceIntent.putExtra(DisplayModeService.EXTRA_SILENT, !mRuleStore.isShowToasts());
        startModeService(serviceIntent);
    }

    private void dispatchReset() {
        Intent serviceIntent = new Intent(mContext, DisplayModeService.class);
        serviceIntent.setAction(DisplayModeService.ACTION_MODE_RESET);
        serviceIntent.putExtra(DisplayModeService.EXTRA_SILENT, !mRuleStore.isShowToasts());
        startModeService(serviceIntent);
    }

    private void startModeService(Intent serviceIntent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                mContext.startForegroundService(serviceIntent);
            } else {
                mContext.startService(serviceIntent);
            }
        } catch (Exception e) {
            Log.e(TAG, "ForegroundRuleController failed to start DisplayModeService", e);
        }
    }
}
