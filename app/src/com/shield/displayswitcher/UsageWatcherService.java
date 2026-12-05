package com.shield.displayswitcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

/**
 * Non-Accessibility foreground-app watcher backed by {@link UsageStatsManager#queryEvents}. Runs as
 * a lightweight polling foreground service so users can keep Android Accessibility completely off.
 */
public class UsageWatcherService extends Service {
    private static final String TAG = "DisplaySwitcher";
    private static final String CHANNEL_ID = "display_switcher_channel";
    private static final int NOTIF_ID = 1002;
    private static final long POLL_INTERVAL_MS = 1000L;
    private static final long INITIAL_LOOKBACK_MS = 600000L;
    private static final long OVERLAP_LOOKBACK_MS = 2000L;

    public static final String ACTION_START = "com.shield.displayswitcher.USAGE_WATCHER_START";
    public static final String ACTION_STOP = "com.shield.displayswitcher.USAGE_WATCHER_STOP";

    private static volatile boolean sRunning = false;

    private RuleStore mRuleStore;
    private ForegroundRuleController mController;
    private UsageStatsManager mUsageStatsManager;
    private PowerManager mPowerManager;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private boolean mPolling = false;
    private long mLastEventTimestamp = 0L;
    private long mLastPollTimestamp = 0L;

    private final Runnable mPollRunnable =
            new Runnable() {
                @Override
                public void run() {
                    if (!mPolling) {
                        return;
                    }
                    if (!shouldRun()) {
                        stopWatcherCleanly();
                        return;
                    }
                    pollForegroundApp();
                    if (mPolling) {
                        mHandler.postDelayed(this, POLL_INTERVAL_MS);
                    }
                }
            };

    public static boolean isRunning() {
        return sRunning;
    }

    /** Starts or stops {@link UsageWatcherService} to match current settings and permissions. */
    public static void syncState(Context context) {
        Context appContext = context.getApplicationContext();
        RuleStore store = new RuleStore(appContext);
        boolean shouldRun =
                RuleStore.WATCHER_MODE_USAGE_STATS.equals(store.getWatcherMode())
                        && DisplayModeHelper.hasUsageStatsPermission(appContext);

        if (shouldRun) {
            Intent intent = new Intent(appContext, UsageWatcherService.class);
            intent.setAction(ACTION_START);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent);
                } else {
                    appContext.startService(intent);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to start UsageWatcherService", e);
            }
        } else if (sRunning) {
            Intent intent = new Intent(appContext, UsageWatcherService.class);
            intent.setAction(ACTION_STOP);
            try {
                appContext.startService(intent);
            } catch (Exception e) {
                appContext.stopService(new Intent(appContext, UsageWatcherService.class));
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mRuleStore = new RuleStore(this);
        mController = new ForegroundRuleController(this, mRuleStore);
        mUsageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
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
        startForeground(NOTIF_ID, buildNotification("Watching foreground apps (Usage Access)"));

        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action) || !shouldRun()) {
            stopWatcherCleanly();
            return START_NOT_STICKY;
        }

        if (!mPolling) {
            mPolling = true;
            sRunning = true;
            mLastEventTimestamp = 0L;
            mLastPollTimestamp = 0L;
            Log.i(TAG, "UsageWatcherService started");
            notifyStateChanged();
            mHandler.post(mPollRunnable);
        }
        return START_STICKY;
    }

    private boolean shouldRun() {
        return RuleStore.WATCHER_MODE_USAGE_STATS.equals(mRuleStore.getWatcherMode())
                && DisplayModeHelper.hasUsageStatsPermission(this)
                && mUsageStatsManager != null;
    }

    private void stopWatcherCleanly() {
        mPolling = false;
        mHandler.removeCallbacks(mPollRunnable);
        mLastEventTimestamp = 0L;
        mLastPollTimestamp = 0L;
        if (mController != null) {
            mController.clearStateAndResetRuleOverlay();
        }
        if (sRunning) {
            sRunning = false;
            Log.i(TAG, "UsageWatcherService stopped");
            notifyStateChanged();
        }
        stopForeground(true);
        stopSelf();
    }

    @SuppressWarnings("deprecation")
    private void pollForegroundApp() {
        if (mPowerManager != null && !mPowerManager.isInteractive()) {
            return;
        }
        if (DisplayModeService.isScalingFixBusy()) {
            return;
        }
        if (mRuleStore.isBootScalingFixEnabled()) {
            int bootCount = DisplayModeHelper.getBootCount(this);
            if (bootCount > 0 && mRuleStore.getLastBootFixCount() != bootCount) {
                mRuleStore.setLastBootFixCount(bootCount);
                if (DisplayModeHelper.isBroken4kUiScaling(this)
                        && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                                || Settings.canDrawOverlays(this))) {
                    Log.i(
                            TAG,
                            "First interactive wake after boot: broken 4K UI scaling detected;"
                                    + " cycling mode");
                    DisplayModeService.dispatchFixScaling(
                            this, true, false, !mRuleStore.isShowToasts());
                    return;
                }
            }
        }
        long now = System.currentTimeMillis();
        if (now < mLastEventTimestamp) {
            mLastEventTimestamp = 0L;
        }
        if (now < mLastPollTimestamp) {
            mLastPollTimestamp = 0L;
        }
        long minStart = Math.max(0L, now - INITIAL_LOOKBACK_MS);
        long start =
                mLastPollTimestamp > 0L
                        ? Math.max(minStart, mLastPollTimestamp - OVERLAP_LOOKBACK_MS)
                        : minStart;

        UsageEvents events;
        try {
            events = mUsageStatsManager.queryEvents(start, now);
        } catch (Exception e) {
            Log.e(TAG, "Failed to query UsageEvents", e);
            return;
        }
        if (events == null) {
            return;
        }
        mLastPollTimestamp = now;

        UsageEvents.Event event = new UsageEvents.Event();
        String latestPkg = null;
        long latestTs = mLastEventTimestamp;

        while (events.hasNextEvent()) {
            if (!events.getNextEvent(event)) {
                break;
            }
            int type = event.getEventType();
            if (type == UsageEvents.Event.ACTIVITY_RESUMED
                    || type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                String pkg = event.getPackageName();
                long ts = event.getTimeStamp();
                if (!mRuleStore.isIgnoredPackage(pkg)
                        && ts > mLastEventTimestamp
                        && ts >= latestTs) {
                    latestTs = ts;
                    latestPkg = pkg;
                }
            }
        }

        if (latestPkg != null) {
            mLastEventTimestamp = latestTs;
            mController.onForegroundPackage(latestPkg);
        }
    }

    private void notifyStateChanged() {
        Intent update = new Intent(DisplayModeService.ACTION_STATE_CHANGED);
        update.setPackage(getPackageName());
        sendBroadcast(update);
    }

    @Override
    public void onDestroy() {
        mPolling = false;
        mHandler.removeCallbacks(mPollRunnable);
        if (mController != null) {
            mController.clearState();
        }
        if (sRunning) {
            sRunning = false;
            notifyStateChanged();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
