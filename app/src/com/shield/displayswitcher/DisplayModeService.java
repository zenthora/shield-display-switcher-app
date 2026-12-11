package com.shield.displayswitcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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

import java.util.UUID;

/**
 * Unified foreground service managing the 1x1 non-focusable {@code TYPE_APPLICATION_OVERLAY}
 * display mode window, safety-revert countdown, post-boot/wake UI scaling repair, and {@link
 * UsageAppWatcher}.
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
    public static final String ACTION_REVERT_TEST = "com.shield.displayswitcher.REVERT_TEST";
    public static final String ACTION_SYNC_STATE = "com.shield.displayswitcher.SYNC_STATE";
    public static final String ACTION_BOOT_INIT = "com.shield.displayswitcher.BOOT_INIT";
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
    private static final String EXTRA_INTERNAL_TOKEN = "internal_token";

    private static final long SCALING_CYCLE_HOLD_MS = 1500L;
    private static final long BOOT_SCALING_DELAY_MS = 2000L;
    private static final String INTERNAL_TOKEN = UUID.randomUUID().toString();

    private static volatile int sActiveOverlayModeId = 0;
    private static volatile String sActiveOverlayDescription = "";
    private static volatile String sActiveSourcePackage = "";
    private static volatile boolean sWatcherRunning = false;
    private static volatile boolean sServiceRunning = false;

    private WindowManager mWindowManager;
    private PowerManager mPowerManager;
    private RuleStore mRuleStore;
    private UsageAppWatcher mWatcher;
    private final AutoRevertState mAutoRevertState = new AutoRevertState();
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private View mOverlayView;
    private int mCurrentModeId = 0;
    private int mLastStartId = 0;
    private boolean mScalingCycleInProgress = false;
    private boolean mScreenReceiverRegistered = false;
    private Runnable mAutoRevertRunnable;
    private Runnable mScalingCycleRunnable;
    private Runnable mPendingBootCheckRunnable;

    private final BroadcastReceiver mScreenReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String action = intent != null ? intent.getAction() : null;
                    if (Intent.ACTION_SCREEN_ON.equals(action)) {
                        onScreenOn();
                    } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                        onScreenOff();
                    }
                }
            };

    /** Returns true when {@code action} is part of the public {@code com.shield.MODE_*} API. */
    public static boolean isSupportedPublicAction(String action) {
        return ACTION_MODE_120HZ.equals(action)
                || ACTION_MODE_SET.equals(action)
                || ACTION_MODE_RESET.equals(action)
                || ACTION_MODE_TOGGLE.equals(action)
                || ACTION_MODE_LIST.equals(action)
                || ACTION_MODE_FIX_SCALING.equals(action);
    }

    /** Starts a service cleanly using {@code startForegroundService} on API 26+. */
    public static boolean startServiceCompat(Context context, Intent intent) {
        Context appContext = context.getApplicationContext();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent);
            } else {
                appContext.startService(intent);
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to start service: " + e.getMessage(), e);
            return false;
        }
    }

    /** Syncs foreground app watcher and deferred boot-fix state with persisted preferences. */
    public static void syncState(Context context) {
        Context appContext = context.getApplicationContext();
        RuleStore store = new RuleStore(appContext);
        if (!sServiceRunning
                && !isWatcherEligible(appContext, store)
                && !needsDeferredBootScalingFix(appContext, store)) {
            return;
        }
        startServiceCompat(appContext, createInternalIntent(appContext, ACTION_SYNC_STATE));
    }

    /** Initializes watcher and post-boot UI scaling detection after {@code BOOT_COMPLETED}. */
    public static void onBootCompleted(Context context) {
        Context appContext = context.getApplicationContext();
        RuleStore store = new RuleStore(appContext);
        if (!isWatcherEligible(appContext, store)
                && !needsDeferredBootScalingFix(appContext, store)) {
            return;
        }
        startServiceCompat(appContext, createInternalIntent(appContext, ACTION_BOOT_INIT));
    }

    /** Confirms an active 10-second safety test mode switch from the in-app dialog. */
    public static void confirmMode(Context context, boolean silent) {
        Context appContext = context.getApplicationContext();
        Intent intent = createInternalIntent(appContext, ACTION_CONFIRM_MODE);
        intent.putExtra(EXTRA_SILENT, silent);
        startServiceCompat(appContext, intent);
    }

    /** Immediately reverts an active 10-second safety test to its exact prior mode/default. */
    public static void revertPendingTest(Context context, boolean silent) {
        Context appContext = context.getApplicationContext();
        Intent intent = createInternalIntent(appContext, ACTION_REVERT_TEST);
        intent.putExtra(EXTRA_SILENT, silent);
        startServiceCompat(appContext, intent);
    }

    /** Dispatches {@link #ACTION_MODE_FIX_SCALING} to {@link DisplayModeService}. */
    public static void dispatchFixScaling(
            Context context, boolean onlyIfBroken, boolean bootFix, boolean silent) {
        Context appContext = context.getApplicationContext();
        Intent intent = createInternalIntent(appContext, ACTION_MODE_FIX_SCALING);
        intent.putExtra(EXTRA_ONLY_IF_BROKEN, onlyIfBroken);
        intent.putExtra(EXTRA_BOOT_FIX, bootFix);
        intent.putExtra(EXTRA_SILENT, silent);
        startServiceCompat(appContext, intent);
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

    public static boolean isWatcherRunning() {
        return sWatcherRunning;
    }

    private static Intent createInternalIntent(Context appContext, String action) {
        Intent intent = new Intent(appContext, DisplayModeService.class);
        intent.setAction(action);
        intent.putExtra(EXTRA_INTERNAL_TOKEN, INTERNAL_TOKEN);
        return intent;
    }

    private static boolean hasValidInternalToken(Intent intent) {
        return intent != null && INTERNAL_TOKEN.equals(intent.getStringExtra(EXTRA_INTERNAL_TOKEN));
    }

    private static boolean canDrawOverlays(Context context) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context);
    }

    private static boolean isWatcherEligible(Context context, RuleStore store) {
        return RuleStore.WATCHER_MODE_USAGE_STATS.equals(store.getWatcherMode())
                && DisplayModeHelper.hasUsageStatsPermission(context)
                && context.getSystemService(Context.USAGE_STATS_SERVICE) != null;
    }

    private static boolean needsDeferredBootScalingFix(Context context, RuleStore store) {
        if (!store.isBootScalingFixEnabled() || !canDrawOverlays(context)) {
            return false;
        }
        int bootCount = DisplayModeHelper.getBootCount(context);
        return bootCount > 0 && store.getLastBootFixCount() != bootCount;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sServiceRunning = true;
        mWindowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        mPowerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        mRuleStore = new RuleStore(this);
        mWatcher =
                new UsageAppWatcher(
                        this,
                        mRuleStore,
                        new ForegroundRuleController.DisplayModeGateway() {
                            @Override
                            public int getActiveOverlayModeId() {
                                return mCurrentModeId;
                            }

                            @Override
                            public String getActiveRulePackage() {
                                return sActiveSourcePackage;
                            }

                            @Override
                            public void applyRule(DisplayModeRule rule, boolean silent) {
                                applyMode(
                                        rule.modeId,
                                        rule.width,
                                        rule.height,
                                        rule.fps,
                                        rule.packageName,
                                        0L,
                                        silent);
                                finishIfIdle();
                            }

                            @Override
                            public void resetMode(boolean silent) {
                                cancelScalingCycle();
                                resetDisplayMode(silent);
                                finishIfIdle();
                            }
                        },
                        mHandler,
                        new UsageAppWatcher.Callbacks() {
                            @Override
                            public boolean isInteractive() {
                                return DisplayModeService.this.isInteractive();
                            }

                            @Override
                            public boolean isScalingFixBusy() {
                                return mScalingCycleInProgress || mPendingBootCheckRunnable != null;
                            }

                            @Override
                            public void onWatcherRevoked() {
                                syncWatcherState();
                                finishIfIdle();
                            }
                        });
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

    private String currentNotificationText() {
        if (mScalingCycleInProgress) {
            return "Fixing UI scaling...";
        }
        if (mOverlayView != null && !sActiveOverlayDescription.isEmpty()) {
            return "Active: " + sActiveOverlayDescription;
        }
        if (mPendingBootCheckRunnable != null) {
            return "Checking post-boot UI scaling...";
        }
        if (mWatcher != null && mWatcher.isActive()) {
            return "Watching foreground apps (Usage Access)";
        }
        if (needsDeferredBootScalingFix()) {
            return "Waiting for display wake to check UI scaling";
        }
        return "Processing display mode...";
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        mLastStartId = startId;
        startForeground(NOTIF_ID, buildNotification(currentNotificationText()));

        if (intent == null) {
            Log.i(TAG, "DisplayModeService restarted with null intent; syncing state");
            handleSyncState();
            return finishAndReturnStickyMode();
        }

        String action = intent.getAction();
        Bundle extras = intent.getExtras();
        boolean silent = readBooleanExtra(extras, EXTRA_SILENT, false);
        boolean trustedInternal = hasValidInternalToken(intent);
        Log.i(TAG, "DisplayModeService onStartCommand action: " + action);

        if (ACTION_CONFIRM_MODE.equals(action)) {
            if (!trustedInternal) {
                Log.w(TAG, "Ignoring untrusted external CONFIRM_MODE action");
            } else {
                cancelAutoRevert();
                showToast("Display Mode confirmed", silent);
            }
        } else if (ACTION_REVERT_TEST.equals(action)) {
            if (!trustedInternal) {
                Log.w(TAG, "Ignoring untrusted external REVERT_TEST action");
            } else {
                executePendingRevert(silent);
            }
        } else if (ACTION_SYNC_STATE.equals(action)) {
            if (!trustedInternal) {
                Log.w(TAG, "Ignoring untrusted external SYNC_STATE action");
            } else {
                handleSyncState();
            }
        } else if (ACTION_BOOT_INIT.equals(action)) {
            if (!trustedInternal) {
                Log.w(TAG, "Ignoring untrusted external BOOT_INIT action");
            } else {
                handleBootInit();
            }
        } else if (ACTION_MODE_120HZ.equals(action)) {
            switchTo120Hz(silent, readStringExtra(extras, EXTRA_SOURCE_PACKAGE, ""));
        } else if (ACTION_MODE_RESET.equals(action)) {
            cancelScalingCycle();
            resetDisplayMode(silent);
        } else if (ACTION_MODE_SET.equals(action)) {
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
            if (mOverlayView != null) {
                cancelScalingCycle();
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
                    switchTo120Hz(silent, sourcePkg);
                }
            }
        } else if (ACTION_MODE_LIST.equals(action)) {
            listSupportedModes(silent);
        } else if (ACTION_MODE_FIX_SCALING.equals(action)) {
            boolean onlyIfBroken = readBooleanExtra(extras, EXTRA_ONLY_IF_BROKEN, false);
            boolean bootFix = trustedInternal && readBooleanExtra(extras, EXTRA_BOOT_FIX, false);
            handleFixScaling(onlyIfBroken, bootFix, silent);
        } else {
            Log.w(TAG, "Ignoring unsupported action: " + action);
        }

        return finishAndReturnStickyMode();
    }

    private int finishAndReturnStickyMode() {
        finishIfIdle();
        return shouldStayAliveForBackgroundEvents() ? START_STICKY : START_NOT_STICKY;
    }

    private boolean shouldStayAliveForBackgroundEvents() {
        return (mWatcher != null && mWatcher.isActive()) || needsDeferredBootScalingFix();
    }

    private boolean isInteractive() {
        return mPowerManager == null || mPowerManager.isInteractive();
    }

    private boolean needsDeferredBootScalingFix() {
        return needsDeferredBootScalingFix(this, mRuleStore);
    }

    private void finishIfIdle() {
        if (mOverlayView != null
                || mPendingBootCheckRunnable != null
                || mScalingCycleInProgress
                || (mWatcher != null && mWatcher.isActive())
                || needsDeferredBootScalingFix()) {
            updateScreenReceiverRegistration();
            startForeground(NOTIF_ID, buildNotification(currentNotificationText()));
            return;
        }
        unregisterScreenReceiver();
        if (mLastStartId > 0) {
            if (stopSelfResult(mLastStartId)) {
                stopForeground(true);
            }
        } else {
            stopForeground(true);
            stopSelf();
        }
    }

    private void handleBootInit() {
        updateScreenReceiverRegistration();
        if (needsDeferredBootScalingFix()) {
            if (isInteractive()) {
                scheduleBootScalingCheck(true, !mRuleStore.isShowToasts());
            } else {
                Log.i(TAG, "Boot scaling check deferred until display wakes");
            }
        }
        syncWatcherState();
    }

    private void handleSyncState() {
        if (!mRuleStore.isBootScalingFixEnabled() && mPendingBootCheckRunnable != null) {
            cancelPendingBootCheck();
        }
        updateScreenReceiverRegistration();
        if (needsDeferredBootScalingFix()
                && isInteractive()
                && mPendingBootCheckRunnable == null
                && !mScalingCycleInProgress) {
            scheduleBootScalingCheck(true, !mRuleStore.isShowToasts());
        }
        syncWatcherState();
    }

    private void syncWatcherState() {
        if (mWatcher == null) {
            return;
        }
        boolean eligible = mWatcher.isEligible();
        if (eligible && !mWatcher.isActive()) {
            sWatcherRunning = true;
            mWatcher.start(isInteractive());
            notifyStateChanged();
        } else if (!eligible && mWatcher.isActive()) {
            sWatcherRunning = false;
            mWatcher.stopAndResetRuleOverlay();
            notifyStateChanged();
        } else {
            sWatcherRunning = mWatcher.isActive();
        }
    }

    private void updateScreenReceiverRegistration() {
        boolean needed =
                (mWatcher != null && mWatcher.isActive())
                        || mPendingBootCheckRunnable != null
                        || needsDeferredBootScalingFix();
        if (needed && !mScreenReceiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(mScreenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(mScreenReceiver, filter);
            }
            mScreenReceiverRegistered = true;
        } else if (!needed && mScreenReceiverRegistered) {
            unregisterScreenReceiver();
        }
    }

    private void unregisterScreenReceiver() {
        if (mScreenReceiverRegistered) {
            try {
                unregisterReceiver(mScreenReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            mScreenReceiverRegistered = false;
        }
    }

    private void onScreenOn() {
        if (needsDeferredBootScalingFix()
                && mPendingBootCheckRunnable == null
                && !mScalingCycleInProgress) {
            scheduleBootScalingCheck(true, !mRuleStore.isShowToasts());
        }
        if (mWatcher != null && mWatcher.isActive()) {
            mWatcher.resumePolling();
        }
        finishIfIdle();
    }

    private void onScreenOff() {
        if (mWatcher != null) {
            mWatcher.pausePolling();
        }
        if (mPendingBootCheckRunnable != null) {
            cancelPendingBootCheck();
        }
        finishIfIdle();
    }

    private void handleFixScaling(
            final boolean onlyIfBroken, boolean bootFix, final boolean silent) {
        if (mScalingCycleInProgress) {
            Log.i(TAG, "Scaling cycle already in progress; ignoring duplicate request");
            return;
        }
        if (onlyIfBroken && mAutoRevertState.hasPendingRevert()) {
            Log.i(TAG, "Skipping scaling check while display mode confirmation is pending");
            return;
        }
        if (bootFix) {
            scheduleBootScalingCheck(onlyIfBroken, silent);
            return;
        }
        cancelPendingBootCheck();
        runScalingCycle(onlyIfBroken, silent);
    }

    private void scheduleBootScalingCheck(final boolean onlyIfBroken, final boolean silent) {
        cancelPendingBootCheck();
        mPendingBootCheckRunnable =
                new Runnable() {
                    @Override
                    public void run() {
                        mPendingBootCheckRunnable = null;
                        if (!mRuleStore.isBootScalingFixEnabled()) {
                            finishIfIdle();
                            return;
                        }
                        if (!isInteractive()) {
                            Log.i(TAG, "Boot scaling check deferred until display wakes");
                            finishIfIdle();
                            return;
                        }
                        if (!canDrawOverlays(DisplayModeService.this)) {
                            Log.w(TAG, "Boot scaling check deferred: SYSTEM_ALERT_WINDOW missing");
                            finishIfIdle();
                            return;
                        }
                        if (onlyIfBroken && mAutoRevertState.hasPendingRevert()) {
                            Log.i(
                                    TAG,
                                    "Boot scaling check deferred while mode confirmation is"
                                            + " pending");
                            finishIfIdle();
                            return;
                        }
                        int bootCount = DisplayModeHelper.getBootCount(DisplayModeService.this);
                        if (bootCount > 0 && mRuleStore.getLastBootFixCount() == bootCount) {
                            Log.i(TAG, "Boot scaling check already ran for boot " + bootCount);
                            finishIfIdle();
                            return;
                        }
                        if (bootCount > 0) {
                            mRuleStore.setLastBootFixCount(bootCount);
                        }
                        runScalingCycle(onlyIfBroken, silent);
                        finishIfIdle();
                    }
                };
        mHandler.postDelayed(mPendingBootCheckRunnable, BOOT_SCALING_DELAY_MS);
    }

    private void runScalingCycle(boolean onlyIfBroken, final boolean silent) {
        if (onlyIfBroken && !DisplayModeHelper.isBroken4kUiScaling(this)) {
            Log.i(TAG, "Scaling check: UI scaling is healthy; skipping cycle");
            return;
        }
        if (!canDrawOverlays(this)) {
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

        mScalingCycleInProgress = true;
        boolean applied =
                applyOverlayMode(
                        cycleMode.getModeId(),
                        "Fixing scaling via " + DisplayModeHelper.formatMode(cycleMode),
                        "",
                        0L,
                        true);
        if (!applied) {
            mScalingCycleInProgress = false;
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
                        mScalingCycleInProgress = false;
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
        mScalingCycleInProgress = false;
    }

    private void switchTo120Hz(boolean silent, String sourcePkg) {
        Display.Mode[] modes = DisplayModeHelper.getSupportedModes(this);
        Display.Mode chosen = DisplayModeHelper.findBest120HzMode(modes);
        if (chosen != null) {
            cancelScalingCycle();
            applyOverlayMode(
                    chosen.getModeId(),
                    DisplayModeHelper.formatMode(chosen),
                    sourcePkg,
                    0L,
                    silent);
        } else {
            Log.e(TAG, "No >100Hz mode supported by display");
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
            cancelScalingCycle();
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
        if (!canDrawOverlays(this)) {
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

            if (!mScalingCycleInProgress && mWatcher != null && sActiveSourcePackage.isEmpty()) {
                mWatcher.onManualOverlayChange();
            }

            startForeground(NOTIF_ID, buildNotification("Active: " + description));
            Log.i(TAG, "Switched display to: " + description);
            showToast("Display Mode: " + description, silent);
            notifyStateChanged();

            if (autoRevertMs > 0L) {
                mAutoRevertState.onTestModeApplied(
                        priorModeId, priorDescription, priorSourcePkg, silent);
                scheduleAutoRevert(autoRevertMs);
            } else {
                cancelAutoRevert();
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

    private void scheduleAutoRevert(long delayMs) {
        cancelAutoRevertTimerOnly();
        mAutoRevertRunnable =
                new Runnable() {
                    @Override
                    public void run() {
                        mAutoRevertRunnable = null;
                        Log.w(TAG, "Mode confirmation timed out; auto-reverting display mode.");
                        executePendingRevert(false);
                        finishIfIdle();
                    }
                };
        mHandler.postDelayed(mAutoRevertRunnable, delayMs);
    }

    private void executePendingRevert(boolean silentOverride) {
        cancelAutoRevertTimerOnly();
        AutoRevertState.PendingRevert revert = mAutoRevertState.consumePendingRevert();
        if (revert == null) {
            Log.i(TAG, "No pending safety test to revert.");
            return;
        }
        boolean effectiveSilent = silentOverride || revert.silent;
        if (revert.priorModeId > 0) {
            applyOverlayMode(
                    revert.priorModeId,
                    revert.priorDescription,
                    revert.priorSourcePkg,
                    0L,
                    effectiveSilent);
        } else {
            resetDisplayMode(effectiveSilent);
        }
    }

    private void cancelAutoRevertTimerOnly() {
        if (mAutoRevertRunnable != null) {
            mHandler.removeCallbacks(mAutoRevertRunnable);
            mAutoRevertRunnable = null;
        }
    }

    private void cancelAutoRevert() {
        cancelAutoRevertTimerOnly();
        mAutoRevertState.clear();
    }

    private void resetDisplayMode(boolean silent) {
        cancelAutoRevert();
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
            if (!mScalingCycleInProgress && mWatcher != null) {
                mWatcher.onManualOverlayChange();
            }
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
        sServiceRunning = false;
        unregisterScreenReceiver();
        if (mWatcher != null) {
            mWatcher.stopWithoutReset();
        }
        if (sWatcherRunning) {
            sWatcherRunning = false;
            notifyStateChanged();
        }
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
