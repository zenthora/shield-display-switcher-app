package com.shield.displayswitcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

/**
 * Restarts {@link UsageWatcherService} after boot when Usage Access watcher mode is enabled and
 * permitted, and schedules the opt-in post-boot UI scaling check when enabled.
 */
public class WatcherBootReceiver extends BroadcastReceiver {
    private static final String TAG = "DisplaySwitcher";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            return;
        }
        RuleStore store = new RuleStore(context);
        if (store.isBootScalingFixEnabled()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                        || Settings.canDrawOverlays(context))) {
            Log.i(TAG, "BOOT_COMPLETED: scheduling post-boot UI scaling check");
            DisplayModeService.dispatchFixScaling(context, true, true, !store.isShowToasts());
        }
        if (RuleStore.WATCHER_MODE_USAGE_STATS.equals(store.getWatcherMode())
                && DisplayModeHelper.hasUsageStatsPermission(context)) {
            Log.i(TAG, "BOOT_COMPLETED: starting UsageWatcherService");
            UsageWatcherService.syncState(context);
        }
    }
}
