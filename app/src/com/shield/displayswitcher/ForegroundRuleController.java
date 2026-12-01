package com.shield.displayswitcher;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Shared foreground-package rule matcher and Exit-Task Debounce Guard used by both {@link
 * UsageWatcherService} and {@link DisplayWatcherService}.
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
            clearState();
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
        } else if (mActiveWatchedPackage != null) {
            scheduleRestore();
        }
    }

    /** Cancels any pending debounce restore and clears the tracked active rule package. */
    public void clearState() {
        cancelPendingRestore();
        mActiveWatchedPackage = null;
    }

    private void scheduleRestore() {
        cancelPendingRestore();
        long debounceMs = mRuleStore.getDebounceMs();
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
                        if (mActiveWatchedPackage != null) {
                            Log.i(
                                    TAG,
                                    "Debounce expired after leaving "
                                            + mActiveWatchedPackage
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
