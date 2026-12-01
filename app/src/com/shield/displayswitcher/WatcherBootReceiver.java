package com.shield.displayswitcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Restarts {@link UsageWatcherService} after boot when Usage Access watcher mode is enabled and
 * permitted. Never starts {@link DisplayModeService} or alters HDMI mode on boot.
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
        if (RuleStore.WATCHER_MODE_USAGE_STATS.equals(store.getWatcherMode())
                && DisplayModeHelper.hasUsageStatsPermission(context)) {
            Log.i(TAG, "BOOT_COMPLETED: starting UsageWatcherService");
            UsageWatcherService.syncState(context);
        }
    }
}
