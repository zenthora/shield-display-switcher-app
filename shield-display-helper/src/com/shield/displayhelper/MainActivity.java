package com.shield.displayhelper;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

/**
 * Translates launcher taps into {@link DisplayModeService#ACTION_MODE_TOGGLE} and forwards
 * supported explicit activity intents to {@link DisplayModeService}.
 */
public class MainActivity extends Activity {
    private static final String TAG = "DisplayModeHelper";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        handleIntent(getIntent());
        finish();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
        finish();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        Log.i(TAG, "MainActivity handleIntent action: " + action);

        Intent serviceIntent = new Intent(this, DisplayModeService.class);
        if (action == null || Intent.ACTION_MAIN.equals(action)) {
            serviceIntent.setAction(DisplayModeService.ACTION_MODE_TOGGLE);
        } else if (DisplayModeService.isSupportedAction(action)) {
            serviceIntent.setAction(action);
        } else {
            Log.w(TAG, "MainActivity ignoring unsupported action: " + action);
            return;
        }

        if (intent.getExtras() != null) {
            serviceIntent.putExtras(intent.getExtras());
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to start service from MainActivity", e);
        }
    }
}
