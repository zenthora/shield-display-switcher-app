package com.shield.displayswitcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Build;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Optional Accessibility-based foreground watcher. Kept disabled by default in favor of {@link
 * UsageWatcherService} so users can avoid Android TV Accessibility / D-pad conflicts.
 */
public class DisplayWatcherService extends AccessibilityService {
    private static final String TAG = "DisplaySwitcher";
    private static volatile boolean sRunning = false;
    private static volatile DisplayWatcherService sInstance = null;

    private RuleStore mRuleStore;
    private ForegroundRuleController mController;

    public static boolean isRunning() {
        return sRunning;
    }

    /** Disables this AccessibilityService programmatically on Android 7.0+ if currently bound. */
    public static boolean requestDisableSelf() {
        DisplayWatcherService instance = sInstance;
        if (instance != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                instance.disableSelf();
                Log.i(TAG, "DisplayWatcherService disableSelf() requested");
                return true;
            } catch (Exception e) {
                Log.w(TAG, "Failed to call disableSelf()", e);
            }
        }
        return false;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        mRuleStore = new RuleStore(this);
        mController = new ForegroundRuleController(this, mRuleStore);
        sInstance = this;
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
        if (mController == null) {
            mController = new ForegroundRuleController(this, mRuleStore);
        }
        if (!RuleStore.WATCHER_MODE_ACCESSIBILITY.equals(mRuleStore.getWatcherMode())) {
            mController.clearState();
            return;
        }

        CharSequence pkgSeq = event.getPackageName();
        if (pkgSeq == null) {
            return;
        }
        mController.onForegroundPackage(pkgSeq.toString());
    }

    private void notifyStateChanged() {
        Intent update = new Intent(DisplayModeService.ACTION_STATE_CHANGED);
        update.setPackage(getPackageName());
        sendBroadcast(update);
    }

    @Override
    public void onInterrupt() {
        if (mController != null) {
            mController.clearState();
        }
    }

    @Override
    public void onDestroy() {
        if (mController != null) {
            mController.clearState();
        }
        sInstance = null;
        sRunning = false;
        notifyStateChanged();
        super.onDestroy();
    }
}
