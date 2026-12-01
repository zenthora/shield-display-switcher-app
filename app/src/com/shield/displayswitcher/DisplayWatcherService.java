package com.shield.displayswitcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Watches foreground app transitions via {@link AccessibilityService} and applies or debounces
 * per-app display mode overrides configured in {@link RuleStore}.
 */
public class DisplayWatcherService extends AccessibilityService {
    private static final String TAG = "DisplaySwitcher";
    private static volatile boolean sRunning = false;

    private RuleStore mRuleStore;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Runnable mPendingRestore;
    private String mLastObservedPackage = "";
    private String mActiveWatchedPackage = null;

    public static boolean isRunning() {
        return sRunning;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        mRuleStore = new RuleStore(this);
        sRunning = true;
        Log.i(TAG, "DisplayWatcherService connected");
        notifyStateChanged();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        if (mRuleStore == null) {
            mRuleStore = new RuleStore(this);
        }
        if (!mRuleStore.isWatcherEnabled()) {
            cancelPendingRestore();
            mActiveWatchedPackage = null;
            return;
        }

        CharSequence pkgSeq = event.getPackageName();
        if (pkgSeq == null) {
            return;
        }
        String pkg = pkgSeq.toString();
        if (mRuleStore.isIgnoredPackage(pkg)) {
            return;
        }

        mLastObservedPackage = pkg;
        DisplayModeRule rule = mRuleStore.getEnabledRule(pkg);

        if (rule != null) {
            cancelPendingRestore();
            if (!pkg.equals(mActiveWatchedPackage)) {
                mActiveWatchedPackage = pkg;
                Log.i(TAG, "Matched foreground app " + pkg + " -> " + rule.describeMode());
                dispatchApplyRule(rule);
            }
        } else if (mActiveWatchedPackage != null) {
            scheduleRestore();
        }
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
        Intent serviceIntent = new Intent(this, DisplayModeService.class);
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
        Intent serviceIntent = new Intent(this, DisplayModeService.class);
        serviceIntent.setAction(DisplayModeService.ACTION_MODE_RESET);
        serviceIntent.putExtra(DisplayModeService.EXTRA_SILENT, !mRuleStore.isShowToasts());
        startModeService(serviceIntent);
    }

    private void startModeService(Intent serviceIntent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception e) {
            Log.e(TAG, "DisplayWatcherService failed to start DisplayModeService", e);
        }
    }

    private void notifyStateChanged() {
        Intent update = new Intent(DisplayModeService.ACTION_STATE_CHANGED);
        update.setPackage(getPackageName());
        sendBroadcast(update);
    }

    @Override
    public void onInterrupt() {
        cancelPendingRestore();
    }

    @Override
    public void onDestroy() {
        cancelPendingRestore();
        sRunning = false;
        mActiveWatchedPackage = null;
        notifyStateChanged();
        super.onDestroy();
    }
}
