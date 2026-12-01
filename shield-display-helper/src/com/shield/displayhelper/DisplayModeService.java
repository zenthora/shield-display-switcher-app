package com.shield.displayhelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.Locale;

/**
 * Foreground service that attaches a 1x1 non-focusable {@code TYPE_APPLICATION_OVERLAY} view with
 * {@code preferredDisplayModeId} to hold a requested HDMI display mode on Android TV.
 */
public class DisplayModeService extends Service {
    private static final String TAG = "DisplayModeHelper";
    private static final String CHANNEL_ID = "display_helper_channel";
    private static final int NOTIF_ID = 1001;
    private static final float FPS_TOLERANCE_HZ = 2.0f;

    public static final String ACTION_MODE_120HZ = "com.shield.MODE_120HZ";
    public static final String ACTION_MODE_SET = "com.shield.MODE_SET";
    public static final String ACTION_MODE_RESET = "com.shield.MODE_RESET";
    public static final String ACTION_MODE_TOGGLE = "com.shield.MODE_TOGGLE";
    public static final String ACTION_MODE_LIST = "com.shield.MODE_LIST";

    private WindowManager mWindowManager;
    private View mOverlayView;
    private int mCurrentModeId = 0;

    /** Returns true when {@code action} is one of the display-helper actions. */
    public static boolean isSupportedAction(String action) {
        return ACTION_MODE_120HZ.equals(action)
                || ACTION_MODE_SET.equals(action)
                || ACTION_MODE_RESET.equals(action)
                || ACTION_MODE_TOGGLE.equals(action)
                || ACTION_MODE_LIST.equals(action);
    }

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
        // Satisfy Android 8+ startForegroundService() contract immediately on every start.
        if (mOverlayView == null) {
            startForeground(NOTIF_ID, buildNotification("Processing display mode..."));
        }

        String action = intent != null ? intent.getAction() : null;
        Bundle extras = intent != null ? intent.getExtras() : null;
        boolean silent = readBooleanExtra(extras, "silent", false);
        Log.i(TAG, "DisplayModeService onStartCommand action: " + action);

        if (ACTION_MODE_120HZ.equals(action)) {
            switchTo1440p120(silent);
        } else if (ACTION_MODE_RESET.equals(action)) {
            resetDisplayMode(silent);
        } else if (ACTION_MODE_SET.equals(action)) {
            if (extras != null) {
                int modeId = readIntExtra(extras, "mode_id", 0);
                int width = readIntExtra(extras, "width", 0);
                int height = readIntExtra(extras, "height", 0);
                float fps = readFloatExtra(extras, "fps", 0f);
                applyMode(modeId, width, height, fps, silent);
            } else {
                Log.w(TAG, "MODE_SET called without extras");
                showToast("Display Helper: MODE_SET requires mode_id or width/height", silent);
            }
        } else if (ACTION_MODE_TOGGLE.equals(action)) {
            if (mOverlayView != null) {
                resetDisplayMode(silent);
            } else {
                int modeId = readIntExtra(extras, "mode_id", 0);
                int width = readIntExtra(extras, "width", 0);
                int height = readIntExtra(extras, "height", 0);
                float fps = readFloatExtra(extras, "fps", 0f);
                if (modeId > 0 || (width > 0 && height > 0)) {
                    applyMode(modeId, width, height, fps, silent);
                } else {
                    switchTo1440p120(silent);
                }
            }
        } else if (ACTION_MODE_LIST.equals(action)) {
            listSupportedModes(silent);
        } else {
            Log.w(TAG, "Ignoring unsupported action: " + action);
        }

        if (mOverlayView == null) {
            stopForeground(true);
            stopSelf();
        }

        return START_NOT_STICKY;
    }

    private void switchTo1440p120(boolean silent) {
        Display display = mWindowManager != null ? mWindowManager.getDefaultDisplay() : null;
        if (display == null) {
            Log.e(TAG, "Default display unavailable");
            showToast("Display Helper: Default display unavailable", silent);
            return;
        }
        Display.Mode[] modes = display.getSupportedModes();
        Display.Mode best1440p = null;
        Display.Mode best1080p = null;

        for (Display.Mode mode : modes) {
            int w = mode.getPhysicalWidth();
            int h = mode.getPhysicalHeight();
            float fps = mode.getRefreshRate();
            Log.d(TAG, "Available mode: " + formatMode(mode));

            if (fps > 100f) {
                if (w == 2560 && h == 1440) {
                    if (best1440p == null || fps > best1440p.getRefreshRate()) {
                        best1440p = mode;
                    }
                } else if (w == 1920 && h == 1080) {
                    if (best1080p == null || fps > best1080p.getRefreshRate()) {
                        best1080p = mode;
                    }
                }
            }
        }

        Display.Mode chosen = best1440p != null ? best1440p : best1080p;
        if (chosen != null) {
            applyOverlayMode(chosen.getModeId(), formatMode(chosen), silent);
        } else {
            Log.e(TAG, "No 120Hz mode found (checked 2560x1440 and 1920x1080 > 100Hz)");
            showToast("Display Helper: No 120Hz mode supported", silent);
        }
    }

    private void applyMode(int modeId, int targetW, int targetH, float targetFps, boolean silent) {
        Display display = mWindowManager != null ? mWindowManager.getDefaultDisplay() : null;
        if (display == null) {
            Log.e(TAG, "Default display unavailable");
            showToast("Display Helper: Default display unavailable", silent);
            return;
        }
        Display.Mode[] modes = display.getSupportedModes();

        if (modeId > 0) {
            for (Display.Mode mode : modes) {
                if (mode.getModeId() == modeId) {
                    applyOverlayMode(modeId, formatMode(mode), silent);
                    return;
                }
            }
            Log.e(TAG, "Requested mode_id not supported: " + modeId);
            showToast("Display Helper: mode_id " + modeId + " not supported", silent);
            return;
        }

        if (targetW <= 0 || targetH <= 0) {
            Log.e(TAG, "Invalid dimensions: " + targetW + "x" + targetH);
            showToast("Display Helper: Invalid width/height", silent);
            return;
        }

        Display.Mode bestMatch = null;
        float bestDiff = Float.MAX_VALUE;

        for (Display.Mode mode : modes) {
            if (mode.getPhysicalWidth() == targetW && mode.getPhysicalHeight() == targetH) {
                float fps = mode.getRefreshRate();
                if (targetFps > 0f) {
                    float diff = Math.abs(fps - targetFps);
                    if (diff <= FPS_TOLERANCE_HZ && diff < bestDiff) {
                        bestDiff = diff;
                        bestMatch = mode;
                    }
                } else if (bestMatch == null || fps > bestMatch.getRefreshRate()) {
                    bestMatch = mode;
                }
            }
        }

        if (bestMatch != null) {
            applyOverlayMode(bestMatch.getModeId(), formatMode(bestMatch), silent);
        } else {
            String requested =
                    targetFps > 0f
                            ? String.format(Locale.US, "%dx%d@%.2fHz", targetW, targetH, targetFps)
                            : (targetW + "x" + targetH);
            Log.e(TAG, "Requested mode not found: " + requested);
            showToast("Display Helper: Mode not supported: " + requested, silent);
        }
    }

    private void listSupportedModes(boolean silent) {
        Display display = mWindowManager != null ? mWindowManager.getDefaultDisplay() : null;
        if (display == null) {
            Log.e(TAG, "Default display unavailable");
            showToast("Display Helper: Default display unavailable", silent);
            return;
        }

        Display.Mode activeMode = display.getMode();
        Display.Mode[] modes = display.getSupportedModes();
        Log.i(
                TAG,
                "Supported display modes ("
                        + modes.length
                        + "), active="
                        + formatMode(activeMode)
                        + ", overlayModeId="
                        + mCurrentModeId);
        for (Display.Mode mode : modes) {
            String marker =
                    (activeMode != null && mode.getModeId() == activeMode.getModeId())
                            ? " [ACTIVE]"
                            : "";
            Log.i(TAG, "  mode: " + formatMode(mode) + marker);
        }

        String summary =
                activeMode != null
                        ? ("Active: " + formatMode(activeMode) + " (" + modes.length + " modes)")
                        : (modes.length + " supported modes logged");
        showToast(summary, silent);
    }

    private void applyOverlayMode(int modeId, String description, boolean silent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Log.e(
                    TAG,
                    "SYSTEM_ALERT_WINDOW permission missing. Grant with: "
                            + "adb shell appops set "
                            + getPackageName()
                            + " SYSTEM_ALERT_WINDOW allow");
            showToast("Display Helper: Grant 'Display over other apps' permission", silent);
            return;
        }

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
            startForeground(NOTIF_ID, buildNotification("Active: " + description));
            Log.i(TAG, "Switched display to: " + description);
            showToast("Display Mode: " + description, silent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to apply overlay window: " + e.getMessage(), e);
            if (!silent) {
                Toast.makeText(this, "Failed to change mode: " + e.getMessage(), Toast.LENGTH_LONG)
                        .show();
            }
        }
    }

    private void resetDisplayMode(boolean silent) {
        if (mOverlayView != null) {
            try {
                mWindowManager.removeView(mOverlayView);
                Log.i(TAG, "Overlay removed. Reverted to system default display mode.");
                showToast("Display Mode: Restored Default", silent);
            } catch (Exception e) {
                Log.e(TAG, "Error removing overlay view: " + e.getMessage(), e);
            }
            mOverlayView = null;
            mCurrentModeId = 0;
        } else {
            Log.i(TAG, "No active overlay to reset.");
            showToast("Display Mode: Already Default", silent);
        }
    }

    private void showToast(String message, boolean silent) {
        if (!silent) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        }
    }

    private static String formatMode(Display.Mode mode) {
        if (mode == null) {
            return "unknown";
        }
        return String.format(
                Locale.US,
                "%dx%d @ %.2fHz (id=%d)",
                mode.getPhysicalWidth(),
                mode.getPhysicalHeight(),
                mode.getRefreshRate(),
                mode.getModeId());
    }

    @SuppressWarnings("deprecation")
    private static int readIntExtra(Bundle extras, String key, int defaultValue) {
        if (extras == null || !extras.containsKey(key)) {
            return defaultValue;
        }
        Object value = extras.get(key);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    @SuppressWarnings("deprecation")
    private static float readFloatExtra(Bundle extras, String key, float defaultValue) {
        if (extras == null || !extras.containsKey(key)) {
            return defaultValue;
        }
        Object value = extras.get(key);
        if (value instanceof Number) {
            return ((Number) value).floatValue();
        }
        if (value instanceof String) {
            try {
                return Float.parseFloat(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    @SuppressWarnings("deprecation")
    private static boolean readBooleanExtra(Bundle extras, String key, boolean defaultValue) {
        if (extras == null || !extras.containsKey(key)) {
            return defaultValue;
        }
        Object value = extras.get(key);
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof String) {
            return Boolean.parseBoolean(((String) value).trim());
        }
        return defaultValue;
    }

    @Override
    public void onDestroy() {
        if (mOverlayView != null) {
            resetDisplayMode(true);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
