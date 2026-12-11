package com.shield.displayswitcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Initializes {@link DisplayModeService} after boot for Usage Access watching and the opt-in
 * post-boot UI scaling check.
 */
public class WatcherBootReceiver extends BroadcastReceiver {
    private static final String TAG = "DisplaySwitcher";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            return;
        }
        Log.i(TAG, "BOOT_COMPLETED: initializing DisplayModeService");
        DisplayModeService.onBootCompleted(context);
    }
}
