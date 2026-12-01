package com.shield.displayhelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

public class DisplayModeService extends Service {
    private static final String TAG = "DisplayModeHelper";
    private static final String CHANNEL_ID = "display_helper_channel";
    private static final int NOTIF_ID = 1001;

    private WindowManager mWindowManager;
    private View mOverlayView;
    private int mCurrentModeId = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        mWindowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        createNotificationChannel();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID, "Display Mode Helper", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Background display mode manager");
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.setShowBadge(false);
            NotificationManager nm =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text) {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        return builder.setContentTitle("Shield Display Helper")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_slideshow)
                .setOngoing(true)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        Log.i(TAG, "DisplayModeService onStartCommand action: " + action);

        if ("com.shield.MODE_120HZ".equals(action)) {
            startForeground(NOTIF_ID, buildNotification("Display set to 1440p 120Hz"));
            switchTo1440p120();
        } else if ("com.shield.MODE_RESET".equals(action)) {
            startForeground(NOTIF_ID, buildNotification("Display restored to default"));
            resetDisplayMode();
            stopForeground(true);
            stopSelf();
        } else if ("com.shield.MODE_SET".equals(action) && intent.getExtras() != null) {
            int modeId = intent.getIntExtra("mode_id", 0);
            int width = intent.getIntExtra("width", 0);
            int height = intent.getIntExtra("height", 0);
            float fps = intent.getFloatExtra("fps", 0f);
            startForeground(NOTIF_ID, buildNotification("Custom mode requested"));
            applyMode(modeId, width, height, fps);
        }

        return START_NOT_STICKY;
    }

    private void switchTo1440p120() {
        Display display = mWindowManager.getDefaultDisplay();
        Display.Mode[] modes = display.getSupportedModes();

        int targetModeId = -1;
        float bestFps = 0f;

        // Find 2560x1440 mode near 120Hz
        for (Display.Mode mode : modes) {
            int w = mode.getPhysicalWidth();
            int h = mode.getPhysicalHeight();
            float fps = mode.getRefreshRate();
            Log.d(
                    TAG,
                    "Available mode: id="
                            + mode.getModeId()
                            + " "
                            + w
                            + "x"
                            + h
                            + " @ "
                            + fps
                            + "Hz");

            if (w == 2560 && h == 1440 && fps > 100f) {
                if (fps > bestFps) {
                    bestFps = fps;
                    targetModeId = mode.getModeId();
                }
            }
        }

        if (targetModeId == -1) {
            // Fallback: search for 1920x1080 @ 120Hz if 1440p is somehow not found
            for (Display.Mode mode : modes) {
                if (mode.getPhysicalWidth() == 1920
                        && mode.getPhysicalHeight() == 1080
                        && mode.getRefreshRate() > 100f) {
                    targetModeId = mode.getModeId();
                    bestFps = mode.getRefreshRate();
                    break;
                }
            }
        }

        if (targetModeId != -1) {
            applyOverlayMode(targetModeId, "1440p 120Hz (id=" + targetModeId + ")");
        } else {
            Log.e(TAG, "No 120Hz mode found!");
            Toast.makeText(
                            this,
                            "Display Helper: 1440p 120Hz mode not supported",
                            Toast.LENGTH_SHORT)
                    .show();
        }
    }

    private void applyMode(int modeId, int targetW, int targetH, float targetFps) {
        if (modeId > 0) {
            applyOverlayMode(modeId, "Mode " + modeId);
            return;
        }

        Display display = mWindowManager.getDefaultDisplay();
        Display.Mode[] modes = display.getSupportedModes();
        int foundId = -1;

        for (Display.Mode mode : modes) {
            if (mode.getPhysicalWidth() == targetW && mode.getPhysicalHeight() == targetH) {
                if (targetFps <= 0f || Math.abs(mode.getRefreshRate() - targetFps) < 2.0f) {
                    foundId = mode.getModeId();
                    break;
                }
            }
        }

        if (foundId != -1) {
            applyOverlayMode(foundId, targetW + "x" + targetH + "@" + targetFps + "Hz");
        } else {
            Log.e(TAG, "Requested mode not found: " + targetW + "x" + targetH + "@" + targetFps);
        }
    }

    private void applyOverlayMode(int modeId, String description) {
        try {
            int layoutType;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                layoutType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
            } else {
                layoutType = WindowManager.LayoutParams.TYPE_PHONE;
            }

            WindowManager.LayoutParams params =
                    new WindowManager.LayoutParams(
                            1,
                            1,
                            layoutType,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                            PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            params.preferredDisplayModeId = modeId;

            if (mOverlayView == null) {
                mOverlayView = new View(this);
                mWindowManager.addView(mOverlayView, params);
            } else {
                mWindowManager.updateViewLayout(mOverlayView, params);
            }

            mCurrentModeId = modeId;
            Log.i(TAG, "Switched display to: " + description + " (modeId=" + modeId + ")");
            Toast.makeText(this, "Display Mode: " + description, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Failed to apply overlay window: " + e.getMessage(), e);
            Toast.makeText(this, "Failed to change mode: " + e.getMessage(), Toast.LENGTH_LONG)
                    .show();
        }
    }

    private void resetDisplayMode() {
        if (mOverlayView != null) {
            try {
                mWindowManager.removeView(mOverlayView);
                Log.i(TAG, "Overlay removed. Reverted to system default display mode.");
                Toast.makeText(this, "Display Mode: Restored Default", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Log.e(TAG, "Error removing overlay view: " + e.getMessage(), e);
            }
            mOverlayView = null;
            mCurrentModeId = 0;
        }
    }

    @Override
    public void onDestroy() {
        resetDisplayMode();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
