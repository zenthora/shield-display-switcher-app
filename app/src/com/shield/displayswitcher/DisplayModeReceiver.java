package com.shield.displayswitcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/**
 * Exported broadcast receiver preserving the {@code com.shield.MODE_*} automation API for ADB, Home
 * Assistant, and button mappers.
 */
public class DisplayModeReceiver extends BroadcastReceiver {
    private static final String TAG = "DisplaySwitcher";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (!DisplayModeService.isSupportedPublicAction(action)) {
            Log.w(TAG, "DisplayModeReceiver ignoring unsupported action: " + action);
            return;
        }
        Log.i(TAG, "DisplayModeReceiver received action: " + action);

        Intent serviceIntent = new Intent(context, DisplayModeService.class);
        serviceIntent.setAction(action);
        if (intent.getExtras() != null) {
            serviceIntent.putExtras(intent.getExtras());
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error starting DisplayModeService: " + e.getMessage(), e);
            try {
                context.startService(serviceIntent);
            } catch (Exception ignored) {
            }
        }
    }
}
