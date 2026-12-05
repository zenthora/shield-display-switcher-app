package com.shield.displayswitcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * Foreground service holding a 1x1 non-focusable {@code TYPE_APPLICATION_OVERLAY} view with {@code
 * preferredDisplayModeId} to force the active HDMI display mode without stealing focus.
 */
public class DisplayModeService extends Service {
    private static final String TAG = "DisplaySwitcher";
    private static final String CHANNEL_ID = "display_switcher_channel";
    private static final int NOTIF_ID = 1001;

    public static final String ACTION_MODE_120HZ = "com.shield.MODE_120HZ";
    public static final String ACTION_MODE_SET = "com.shield.MODE_SET";
    public static final String ACTION_MODE_RESET = "com.shield.MODE_RESET";
    public static final String ACTION_MODE_TOGGLE = "com.shield.MODE_TOGGLE";
    public static final String ACTION_MODE_LIST = "com.shield.MODE_LIST";
    public static final String ACTION_MODE_FIX_SCALING = "com.shield.MODE_FIX_SCALING";
    public static final String ACTION_CONFIRM_MODE = "com.shield.displayswitcher.CONFIRM_MODE";
    public static final String ACTION_STATE_CHANGED = "com.shield.displayswitcher.STATE_CHANGED";

    public static final String EXTRA_MODE_ID = "mode_id";
    public static final String EXTRA_WIDTH = "width";
    public static final String EXTRA_HEIGHT = "height";
    public static final String EXTRA_FPS = "fps";
    public static final String EXTRA_SILENT = "silent";
    public static final String EXTRA_SOURCE_PACKAGE = "source_package";
    public static final String EXTRA_AUTO_REVERT_MS = "auto_revert_ms";
    public static final String EXTRA_ONLY_IF_BROKEN = "only_if_broken";
    public static final String EXTRA_BOOT_FIX = "boot_fix";

    private static final long SCALING_CYCLE_HOLD_MS = 1500L;
    private static final long BOOT_SCALING_DELAY_MS = 2000L;

    private static volatile int sActiveOverlayModeId = 0;
    private static volatile String sActiveOverlayDescription = "";
    private static volatile String sActiveSourcePackage = "";
    private static volatile boolean sScalingCycleInProgress = false;
    private static volatile boolean sBootCheckPending = false;

    private WindowManager mWindowManager;
    private PowerManager mPowerManager;
    private View mOverlayView;
    private int mCurrentModeId = 0;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Runnable mAutoRevertRunnable;
    private Runnable mScalingCycleRunnable;
    private Runnable mPendingBootCheckRunnable;

    /** Returns true when {@code action} is part of the public {@code com.shield.MODE_*} API. */
    public static boolean isSupportedPublicAction(String action) {
        return ACTION_MODE_120HZ.equals(action)
                || ACTION_MODE_SET.equals(action)
                || ACTION_MODE_RESET.equals(action)
                || ACTION_MODE_TOGGLE.equals(action)
                || ACTION_MODE_LIST.equals(action)
                || ACTION_MODE_FIX_SCALING.equals(action);
    }

    public static boolean isScalingFixBusy() {
        return sScalingCycleInProgress || sBootCheckPending;
    }

    /** Dispatches {@link #ACTION_MODE_FIX_SCALING} to {@link DisplayModeService}. */
    public static void dispatchFixScaling(
            Context context, boolean onlyIfBroken, boolean bootFix, boolean silent) {
        Context appContext = context.getApplicationContext();
        Intent intent = new Intent(appContext, DisplayModeService.class);
        intent.setAction(ACTION_MODE_FIX_SCALING);
        intent.putExtra(EXTRA_ONLY_IF_BROKEN, onlyIfBroken);
        intent.putExtra(EXTRA_BOOT_FIX, bootFix);
        intent.putExtra(EXTRA_SILENT, silent);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent);
            } else {
                appContext.startService(intent);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to dispatch ACTION_MODE_FIX_SCALING", e);
        }
    }

    public static int getActiveOverlayModeId() {
        return sActiveOverlayModeId;
    }

    public static String getActiveOverlayDescription() {
        return sActiveOverlayDescription;
    }

    public static String getActiveRulePackage() {
        return sActiveSourcePackage;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mWindowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        mPowerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        createNotificationChannel();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "Shield Display Switcher",
                            NotificationManager.IMPORTANCE_LOW);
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
        return builder.setContentTitle("Shield Display Switcher")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_slideshow)
                .setOngoing(true)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (mOverlayView == null) {
            startForeground(NOTIF_ID, buildNotification("Processing display mode..."));
        }

        String action = intent != null ? intent.getAction() : null;
        Bundle extras = intent != null ? intent.getExtras() : null;
        boolean silent = readBooleanExtra(extras, EXTRA_SILENT, false);
        Log.i(TAG, "DisplayModeService onStartCommand action: " + action);

        if (ACTION_CONFIRM_MODE.equals(action)) {
            cancelAutoRevert();
            showToast("Display Mode confirmed", silent);
            finishIfIdle();
            return START_NOT_STICKY;
        }

        cancelAutoRevert();

        if (ACTION_MODE_120HZ.equals(action)) {
            cancelScalingCycle();
            switchTo1440p120(silent, readStringExtra(extras, EXTRA_SOURCE_PACKAGE, ""));
        } else if (ACTION_MODE_RESET.equals(action)) {
            cancelScalingCycle();
            resetDisplayMode(silent);
        } else if (ACTION_MODE_SET.equals(action)) {
            cancelScalingCycle();
            if (extras != null) {
                int modeId = readIntExtra(extras, EXTRA_MODE_ID, 0);
                int width = readIntExtra(extras, EXTRA_WIDTH, 0);
                int height = readIntExtra(extras, EXTRA_HEIGHT, 0);
                float fps = readFloatExtra(extras, EXTRA_FPS, 0f);
                String sourcePkg = readStringExtra(extras, EXTRA_SOURCE_PACKAGE, "");
                long autoRevertMs = readIntExtra(extras, EXTRA_AUTO_REVERT_MS, 0);
                applyMode(modeId, width, height, fps, sourcePkg, autoRevertMs, silent);
            } else {
                Log.w(TAG, "MODE_SET called without extras");
                showToast("MODE_SET requires mode_id or width/height", silent);
            }
        } else if (ACTION_MODE_TOGGLE.equals(action)) {
            cancelScalingCycle();
            if (mOverlayView != null) {
                resetDisplayMode(silent);
            } else {
                int modeId = readIntExtra(extras, EXTRA_MODE_ID, 0);
                int width = readIntExtra(extras, EXTRA_WIDTH, 0);
                int height = readIntExtra(extras, EXTRA_HEIGHT, 0);
                float fps = readFloatExtra(extras, EXTRA_FPS, 0f);
                String sourcePkg = readStringExtra(extras, EXTRA_SOURCE_PACKAGE, "");
                if (modeId > 0 || (width > 0 && height > 0)) {
                    applyMode(modeId, width, height, fps, sourcePkg, 0L, silent);
                } else {
                    switchTo1440p120(silent, sourcePkg);
                }
            }
        } else if (ACTION_MODE_LIST.equals(action)) {
            listSupportedModes(silent);
        } else if (ACTION_MODE_FIX_SCALING.equals(action)) {
            boolean onlyIfBroken = readBooleanExtra(extras, EXTRA_ONLY_IF_BROKEN, false);
            boolean bootFix = readBooleanExtra(extras, EXTRA_BOOT_FIX, false);
            handleFixScaling(onlyIfBroken, bootFix, silent);
        } else {
            Log.w(TAG, "Ignoring unsupported action: " + action);
        }

        finishIfIdle();
        return START_NOT_STICKY;
    }

    private void finishIfIdle() {
        if (mOverlayView == null && mPendingBootCheckRunnable == null && !sScalingCycleInProgress) {
            stopForeground(true);
            stopSelf();
        }
    }

    private void handleFixScaling(
            final boolean onlyIfBroken, boolean bootFix, final boolean silent) {
        if (sScalingCycleInProgress) {
            Log.i(TAG, "Scaling cycle already in progress; ignoring duplicate request");
            return;
        }
        if (bootFix) {
            cancelPendingBootCheck();
            sBootCheckPending = true;
            if (mOverlayView == null) {
                startForeground(NOTIF_ID, buildNotification("Checking post-boot UI scaling..."));
            }
            mPendingBootCheckRunnable =
                    new Runnable() {
                        @Override
                        public void run() {
                            mPendingBootCheckRunnable = null;
                            sBootCheckPending = false;
                            RuleStore store = new RuleStore(DisplayModeService.this);
                            if (!store.isBootScalingFixEnabled()) {
                                finishIfIdle();
                                return;
                            }
                            if (mPowerManager != null && !mPowerManager.isInteractive()) {
                                Log.i(TAG, "Boot scaling check deferred until display wakes");
                                finishIfIdle();
                                return;
                            }
                            int bootCount = DisplayModeHelper.getBootCount(DisplayModeService.this);
                            if (bootCount > 0 && store.getLastBootFixCount() == bootCount) {
                                Log.i(TAG, "Boot scaling check already ran for boot " + bootCount);
                                finishIfIdle();
                                return;
                            }
                            if (bootCount > 0) {
                                store.setLastBootFixCount(bootCount);
                            }
                            runScalingCycle(onlyIfBroken, silent);
                            finishIfIdle();
                        }
                    };
            mHandler.postDelayed(mPendingBootCheckRunnable, BOOT_SCALING_DELAY_MS);
            return;
        }
        cancelPendingBootCheck();
        runScalingCycle(onlyIfBroken, silent);
    }

    private void runScalingCycle(boolean onlyIfBroken, final boolean silent) {
        if (onlyIfBroken && !DisplayModeHelper.isBroken4kUiScaling(this)) {
            Log.i(TAG, "Scaling check: UI scaling is healthy; skipping cycle");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Log.e(
                    TAG,
                    "SYSTEM_ALERT_WINDOW permission missing. Grant with: "
                            + "adb shell appops set "
                            + getPackageName()
                            + " SYSTEM_ALERT_WINDOW allow");
            showToast("Grant 'Display over other apps' permission first", silent);
            return;
        }
        Display.Mode active = DisplayModeHelper.getActiveMode(this);
        Display.Mode[] modes = DisplayModeHelper.getSupportedModes(this);
        Display.Mode cycleMode = DisplayModeHelper.findScalingCycleMode(modes, active);
        if (cycleMode == null) {
            Log.e(TAG, "No alternate-resolution mode available to cycle UI scaling");
            showToast("No alternate resolution available", silent);
            return;
        }

        final int priorModeId = mCurrentModeId;
        final String priorDescription = sActiveOverlayDescription;
        final String priorSourcePkg = sActiveSourcePackage;

        sScalingCycleInProgress = true;
        boolean applied =
                applyOverlayMode(
                        cycleMode.getModeId(),
                        "Fixing scaling via " + DisplayModeHelper.formatMode(cycleMode),
                        "",
                        0L,
                        true);
        if (!applied) {
            sScalingCycleInProgress = false;
            return;
        }
        Log.i(
                TAG,
                "Cycling display via "
                        + DisplayModeHelper.formatMode(cycleMode)
                        + " to restore UI scaling");

        cancelScalingCycleTimerOnly();
        mScalingCycleRunnable =
                new Runnable() {
                    @Override
                    public void run() {
                        mScalingCycleRunnable = null;
                        sScalingCycleInProgress = false;
                        if (priorModeId > 0) {
                            applyOverlayMode(
                                    priorModeId, priorDescription, priorSourcePkg, 0L, true);
                        } else {
                            resetDisplayMode(true);
                        }
                        Log.i(TAG, "UI scaling cycle complete");
                        showToast("UI scaling restored", silent);
                        notifyStateChanged();
                        finishIfIdle();
                    }
                };
        mHandler.postDelayed(mScalingCycleRunnable, SCALING_CYCLE_HOLD_MS);
    }

    private void cancelPendingBootCheck() {
        if (mPendingBootCheckRunnable != null) {
            mHandler.removeCallbacks(mPendingBootCheckRunnable);
            mPendingBootCheckRunnable = null;
        }
        sBootCheckPending = false;
    }

    private void cancelScalingCycleTimerOnly() {
        if (mScalingCycleRunnable != null) {
            mHandler.removeCallbacks(mScalingCycleRunnable);
            mScalingCycleRunnable = null;
        }
    }

    private void cancelScalingCycle() {
        cancelPendingBootCheck();
        cancelScalingCycleTimerOnly();
        sScalingCycleInProgress = false;
    }

    private void switchTo1440p120(boolean silent, String sourcePkg) {
        Display.Mode[] modes = DisplayModeHelper.getSupportedModes(this);
        Display.Mode chosen = DisplayModeHelper.findBest120HzMode(modes);
        if (chosen != null) {
            applyOverlayMode(
                    chosen.getModeId(),
                    DisplayModeHelper.formatMode(chosen),
                    sourcePkg,
                    0L,
                    silent);
        } else {
            Log.e(TAG, "No 120Hz mode found (checked 2560x1440 and 1920x1080 > 100Hz)");
            showToast("No 120Hz mode supported by display", silent);
        }
    }

    private void applyMode(
            int modeId,
            int targetW,
            int targetH,
            float targetFps,
            String sourcePkg,
            long autoRevertMs,
            boolean silent) {
        if (modeId <= 0 && (targetW <= 0 || targetH <= 0)) {
            Log.e(TAG, "Invalid mode request: modeId=" + modeId + " " + targetW + "x" + targetH);
            showToast("Invalid mode request", silent);
            return;
        }
        Display.Mode[] modes = DisplayModeHelper.getSupportedModes(this);
        Display.Mode match =
                DisplayModeHelper.findBestMode(modes, modeId, targetW, targetH, targetFps);
        if (match != null) {
            applyOverlayMode(
                    match.getModeId(),
                    DisplayModeHelper.formatMode(match),
                    sourcePkg,
                    autoRevertMs,
                    silent);
        } else {
            Log.e(TAG, "Requested mode not found: " + targetW + "x" + targetH + "@" + targetFps);
            showToast("Requested mode not supported", silent);
        }
    }

    private void listSupportedModes(boolean silent) {
        Display.Mode activeMode = DisplayModeHelper.getActiveMode(this);
        Display.Mode[] modes = DisplayModeHelper.getSupportedModes(this);
        Log.i(
                TAG,
                "Supported display modes ("
                        + modes.length
                        + "), active="
                        + DisplayModeHelper.formatMode(activeMode)
                        + ", overlayModeId="
                        + mCurrentModeId);
        for (Display.Mode mode : modes) {
            String marker =
                    (activeMode != null && mode.getModeId() == activeMode.getModeId())
                            ? " [ACTIVE]"
                            : "";
            Log.i(TAG, "  mode: " + DisplayModeHelper.formatMode(mode) + marker);
        }
        String summary =
                activeMode != null
                        ? ("Active: "
                                + DisplayModeHelper.formatMode(activeMode)
                                + " ("
                                + modes.length
                                + " modes)")
                        : (modes.length + " supported modes logged");
        showToast(summary, silent);
    }

    private boolean applyOverlayMode(
            int modeId, String description, String sourcePkg, long autoRevertMs, boolean silent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Log.e(
                    TAG,
                    "SYSTEM_ALERT_WINDOW permission missing. Grant with: "
                            + "adb shell appops set "
                            + getPackageName()
                            + " SYSTEM_ALERT_WINDOW allow");
            showToast("Grant 'Display over other apps' permission first", silent);
            return false;
        }
        if (mWindowManager == null) {
            Log.e(TAG, "WindowManager unavailable");
            return false;
        }

        final int priorModeId = mCurrentModeId;
        final String priorDescription = sActiveOverlayDescription;
        final String priorSourcePkg = sActiveSourcePackage;

        try {
            int layoutType =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE;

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
            sActiveOverlayModeId = modeId;
            sActiveOverlayDescription = description;
            sActiveSourcePackage = sourcePkg != null ? sourcePkg : "";

            startForeground(NOTIF_ID, buildNotification("Active: " + description));
            Log.i(TAG, "Switched display to: " + description);
            showToast("Display Mode: " + description, silent);
            notifyStateChanged();

            if (autoRevertMs > 0L) {
                scheduleAutoRevert(autoRevertMs, priorModeId, priorDescription, priorSourcePkg);
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to apply overlay window: " + e.getMessage(), e);
            if (!silent) {
                Toast.makeText(this, "Failed to change mode: " + e.getMessage(), Toast.LENGTH_LONG)
                        .show();
            }
            return false;
        }
    }

    private void scheduleAutoRevert(
            long delayMs,
            final int priorModeId,
            final String priorDescription,
            final String priorSourcePkg) {
        cancelAutoRevert();
        mAutoRevertRunnable =
                new Runnable() {
                    @Override
                    public void run() {
                        mAutoRevertRunnable = null;
                        Log.w(TAG, "Mode confirmation timed out; auto-reverting display mode.");
                        if (priorModeId > 0) {
                            applyOverlayMode(
                                    priorModeId, priorDescription, priorSourcePkg, 0L, false);
                        } else {
                            resetDisplayMode(false);
                            finishIfIdle();
                        }
                    }
                };
        mHandler.postDelayed(mAutoRevertRunnable, delayMs);
    }

    private void cancelAutoRevert() {
        if (mAutoRevertRunnable != null) {
            mHandler.removeCallbacks(mAutoRevertRunnable);
            mAutoRevertRunnable = null;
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
            sActiveOverlayModeId = 0;
            sActiveOverlayDescription = "";
            sActiveSourcePackage = "";
            notifyStateChanged();
        } else {
            Log.i(TAG, "No active overlay to reset.");
            showToast("Display Mode: Already Default", silent);
        }
    }

    private void notifyStateChanged() {
        Intent update = new Intent(ACTION_STATE_CHANGED);
        update.setPackage(getPackageName());
        sendBroadcast(update);
    }

    private void showToast(String message, boolean silent) {
        if (!silent) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        }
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

    @SuppressWarnings("deprecation")
    private static String readStringExtra(Bundle extras, String key, String defaultValue) {
        if (extras == null || !extras.containsKey(key)) {
            return defaultValue;
        }
        Object value = extras.get(key);
        return value instanceof String ? (String) value : defaultValue;
    }

    @Override
    public void onDestroy() {
        cancelAutoRevert();
        cancelScalingCycle();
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
