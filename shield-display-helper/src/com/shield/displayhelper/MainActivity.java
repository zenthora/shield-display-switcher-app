package com.shield.displayhelper;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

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
        if (intent == null) return;
        String action = intent.getAction();
        Log.i(TAG, "MainActivity handleIntent action: " + action);

        Intent serviceIntent = new Intent(this, DisplayModeService.class);
        if (action != null) {
            serviceIntent.setAction(action);
        } else {
            // Default action when clicked in launcher
            serviceIntent.setAction("com.shield.MODE_120HZ");
            Toast.makeText(this, "Shield Display Helper: Toggling 120Hz", Toast.LENGTH_SHORT)
                    .show();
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
