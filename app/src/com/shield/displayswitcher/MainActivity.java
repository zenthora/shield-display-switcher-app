package com.shield.displayswitcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Display;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** D-pad-friendly Android TV dashboard for managing per-app display rules and testing modes. */
public class MainActivity extends Activity {
    private static final long AUTO_REVERT_MS = 10000L;
    private static final long[] DEBOUNCE_OPTIONS_MS = {0L, 1500L, 3000L, 5000L};

    private static final Set<String> PINNED_PACKAGES =
            Collections.unmodifiableSet(
                    new HashSet<>(
                            Arrays.asList(
                                    "com.limelight.qiin",
                                    "com.limelight",
                                    "com.nvidia.tegrazone3",
                                    "com.valvesoftware.steamlink",
                                    "com.retroarch",
                                    "org.xbmc.kodi",
                                    "com.plexapp.android",
                                    "org.jellyfin.androidtv",
                                    "com.teamsmart.videomanager.tv")));

    private RuleStore mRuleStore;
    private TextView mTvActiveMode;
    private TextView mTvOverlayState;
    private TextView mTvPermissionsStatus;
    private TextView mTvDevOptionsHint;
    private TextView mTvRulesEmpty;
    private Button mBtnToggle120Hz;
    private Button mBtnWatcherToggle;
    private Button mBtnDebounce;
    private Button mBtnToastsToggle;
    private LinearLayout mRulesContainer;
    private CountDownTimer mSafetyTimer;
    private AlertDialog mSafetyDialog;

    private final Handler mUiHandler = new Handler(Looper.getMainLooper());
    private final Runnable mDelayedRefreshRunnable =
            new Runnable() {
                @Override
                public void run() {
                    refreshUi();
                }
            };

    private final BroadcastReceiver mStateReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    refreshUi();
                    mUiHandler.removeCallbacks(mDelayedRefreshRunnable);
                    mUiHandler.postDelayed(mDelayedRefreshRunnable, 1000L);
                }
            };

    private static final class AppEntry {
        final String packageName;
        final String label;
        final boolean pinned;

        AppEntry(String packageName, String label, boolean pinned) {
            this.packageName = packageName;
            this.label = label;
            this.pinned = pinned;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        mRuleStore = new RuleStore(this);

        mTvActiveMode = findViewById(R.id.tv_active_mode);
        mTvOverlayState = findViewById(R.id.tv_overlay_state);
        mTvPermissionsStatus = findViewById(R.id.tv_permissions_status);
        mTvDevOptionsHint = findViewById(R.id.tv_dev_options_hint);
        mTvRulesEmpty = findViewById(R.id.tv_rules_empty);
        mBtnToggle120Hz = findViewById(R.id.btn_toggle_120hz);
        mBtnWatcherToggle = findViewById(R.id.btn_watcher_toggle);
        mBtnDebounce = findViewById(R.id.btn_debounce);
        mBtnToastsToggle = findViewById(R.id.btn_toasts_toggle);
        mRulesContainer = findViewById(R.id.rules_container);

        Button btnBrowseModes = findViewById(R.id.btn_browse_modes);
        Button btnPermissions = findViewById(R.id.btn_permissions);
        Button btnAddRule = findViewById(R.id.btn_add_rule);

        mBtnToggle120Hz.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startModeService(DisplayModeService.ACTION_MODE_TOGGLE, null);
                    }
                });
        btnBrowseModes.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showSupportedModesBrowser();
                    }
                });
        btnPermissions.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showPermissionsDialog();
                    }
                });
        mBtnWatcherToggle.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showWatcherModeDialog();
                    }
                });
        mBtnDebounce.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        cycleDebounce();
                    }
                });
        mBtnToastsToggle.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        mRuleStore.setShowToasts(!mRuleStore.isShowToasts());
                        refreshUi();
                    }
                });
        btnAddRule.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showAppPickerDialog();
                    }
                });

        mBtnToggle120Hz.requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(DisplayModeService.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(mStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mStateReceiver, filter);
        }
        UsageWatcherService.syncState(this);
        refreshUi();
    }

    @Override
    protected void onStop() {
        super.onStop();
        mUiHandler.removeCallbacks(mDelayedRefreshRunnable);
        try {
            unregisterReceiver(mStateReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        dismissSafetyDialog();
    }

    private void refreshUi() {
        Display.Mode activeMode = DisplayModeHelper.getActiveMode(this);
        Display.Mode[] supported = DisplayModeHelper.getSupportedModes(this);
        mTvActiveMode.setText(
                "Active HDMI Mode: "
                        + DisplayModeHelper.formatMode(activeMode)
                        + " ("
                        + supported.length
                        + " exposed)");

        int overlayModeId = DisplayModeService.getActiveOverlayModeId();
        if (overlayModeId > 0) {
            String src = DisplayModeService.getActiveRulePackage();
            String suffix = src != null && !src.isEmpty() ? (" [Rule: " + src + "]") : "";
            mTvOverlayState.setText(
                    "Overlay Override: "
                            + DisplayModeService.getActiveOverlayDescription()
                            + suffix);
            mTvOverlayState.setTextColor(Color.parseColor("#76B900"));
            mBtnToggle120Hz.setText("Restore Default Mode");
        } else {
            mTvOverlayState.setText("Overlay Override: Inactive (System Default)");
            mTvOverlayState.setTextColor(Color.parseColor("#9BB0C4"));
            mBtnToggle120Hz.setText("Toggle 120Hz");
        }

        boolean canOverlay =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        boolean hasUsage = DisplayModeHelper.hasUsageStatsPermission(this);
        boolean accessibilityReady = DisplayModeHelper.isAccessibilityServiceEnabled(this);
        String watcherMode = mRuleStore.getWatcherMode();

        String watcherStateLabel;
        boolean watcherHealthy;
        if (RuleStore.WATCHER_MODE_USAGE_STATS.equals(watcherMode)) {
            watcherHealthy = hasUsage;
            watcherStateLabel =
                    "Usage Access ("
                            + (UsageWatcherService.isRunning()
                                    ? "Running"
                                    : (hasUsage ? "Starting" : "Needs Permission"))
                            + ")";
        } else if (RuleStore.WATCHER_MODE_ACCESSIBILITY.equals(watcherMode)) {
            watcherHealthy = accessibilityReady;
            watcherStateLabel =
                    "Accessibility (" + (accessibilityReady ? "Enabled" : "Disabled") + ")";
        } else {
            watcherHealthy = true;
            watcherStateLabel = "Off (Manual / Intents Only)";
        }

        mTvPermissionsStatus.setText(
                "Overlay: "
                        + (canOverlay ? "Granted" : "Missing")
                        + " | Watcher: "
                        + watcherStateLabel
                        + (accessibilityReady
                                        && !RuleStore.WATCHER_MODE_ACCESSIBILITY.equals(watcherMode)
                                ? " | Accessibility: ON"
                                : ""));
        mTvPermissionsStatus.setTextColor(
                (canOverlay && watcherHealthy)
                        ? Color.parseColor("#A4E832")
                        : Color.parseColor("#FFD166"));

        boolean showDevHint =
                !DisplayModeHelper.has1440pMode(supported)
                        || !DisplayModeHelper.hasHighRefreshMode(supported);
        mTvDevOptionsHint.setVisibility(showDevHint ? View.VISIBLE : View.GONE);

        mBtnWatcherToggle.setText("Watcher: " + formatWatcherButtonLabel(watcherMode));
        mBtnDebounce.setText(
                String.format(
                        Locale.US, "Exit Debounce: %.1fs", mRuleStore.getDebounceMs() / 1000.0f));
        mBtnToastsToggle.setText("Switch Toasts: " + (mRuleStore.isShowToasts() ? "ON" : "OFF"));

        renderRules();
    }

    private static String formatWatcherButtonLabel(String watcherMode) {
        if (RuleStore.WATCHER_MODE_ACCESSIBILITY.equals(watcherMode)) {
            return "Accessibility";
        }
        if (RuleStore.WATCHER_MODE_OFF.equals(watcherMode)) {
            return "Off";
        }
        return "Usage Access";
    }

    private void showWatcherModeDialog() {
        String[] options = {
            "Usage Access (Recommended - No Accessibility / No D-Pad conflicts)",
            "Accessibility Service (Instant - May conflict with Shield D-Pad/remappers)",
            "Off (Manual / Intents Only)"
        };

        new AlertDialog.Builder(this)
                .setTitle("Foreground App Watcher Mode")
                .setItems(
                        options,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    selectUsageStatsWatcher();
                                } else if (which == 1) {
                                    selectAccessibilityWatcher();
                                } else {
                                    selectOffWatcher();
                                }
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void selectUsageStatsWatcher() {
        mRuleStore.setWatcherMode(RuleStore.WATCHER_MODE_USAGE_STATS);
        boolean disabledA11y = DisplayWatcherService.requestDisableSelf();
        UsageWatcherService.syncState(this);
        refreshUi();

        if (!DisplayModeHelper.hasUsageStatsPermission(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Grant Usage Access")
                    .setMessage(
                            "Usage Access lets Shield Display Switcher detect your selected apps "
                                    + "without turning on Android Accessibility.\n\n"
                                    + "Open Usage Access settings now, or grant via ADB:\n"
                                    + "adb shell appops set "
                                    + getPackageName()
                                    + " GET_USAGE_STATS allow")
                    .setPositiveButton(
                            "Usage Access Settings",
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    openUsageAccessSettings();
                                }
                            })
                    .setNegativeButton("Later", null)
                    .show();
        } else if (disabledA11y) {
            Toast.makeText(
                            this,
                            "Switched to Usage Access and disabled Accessibility service",
                            Toast.LENGTH_SHORT)
                    .show();
        }
    }

    private void selectAccessibilityWatcher() {
        mRuleStore.setWatcherMode(RuleStore.WATCHER_MODE_ACCESSIBILITY);
        UsageWatcherService.syncState(this);
        refreshUi();

        if (!DisplayModeHelper.isAccessibilityServiceEnabled(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Enable Accessibility Service")
                    .setMessage(
                            "Accessibility watcher is selected, but the Accessibility service is"
                                + " currently disabled. Open Accessibility settings to enable it?")
                    .setPositiveButton(
                            "Accessibility Settings",
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    openAccessibilitySettings();
                                }
                            })
                    .setNegativeButton("Later", null)
                    .show();
        }
    }

    private void selectOffWatcher() {
        mRuleStore.setWatcherMode(RuleStore.WATCHER_MODE_OFF);
        UsageWatcherService.syncState(this);
        boolean disabledA11y = DisplayWatcherService.requestDisableSelf();
        refreshUi();
        if (disabledA11y) {
            Toast.makeText(
                            this,
                            "Auto-switch off and Accessibility service disabled",
                            Toast.LENGTH_SHORT)
                    .show();
        }
    }

    private void renderRules() {
        mRulesContainer.removeAllViews();
        List<DisplayModeRule> rules = mRuleStore.getRules();
        mTvRulesEmpty.setVisibility(rules.isEmpty() ? View.VISIBLE : View.GONE);

        int padH = dp(16);
        int padV = dp(12);
        int marginBottom = dp(8);

        for (final DisplayModeRule rule : rules) {
            Button row = new Button(this);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = marginBottom;
            row.setLayoutParams(lp);
            row.setBackgroundResource(R.drawable.tv_button_bg);
            row.setFocusable(true);
            row.setAllCaps(false);
            row.setPadding(padH, padV, padH, padV);
            row.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            row.setTextColor(rule.enabled ? Color.WHITE : Color.parseColor("#7D8E9E"));
            row.setText(
                    rule.appLabel
                            + " ("
                            + rule.packageName
                            + ")  ->  "
                            + rule.describeMode()
                            + (rule.enabled ? "" : " [PAUSED]"));
            row.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showRuleActionsDialog(rule);
                        }
                    });
            mRulesContainer.addView(row);
        }
    }

    private void cycleDebounce() {
        long current = mRuleStore.getDebounceMs();
        long next = DEBOUNCE_OPTIONS_MS[0];
        for (int i = 0; i < DEBOUNCE_OPTIONS_MS.length; i++) {
            if (DEBOUNCE_OPTIONS_MS[i] == current) {
                next = DEBOUNCE_OPTIONS_MS[(i + 1) % DEBOUNCE_OPTIONS_MS.length];
                break;
            }
        }
        mRuleStore.setDebounceMs(next);
        refreshUi();
    }

    private void showSupportedModesBrowser() {
        final List<Display.Mode> modes = DisplayModeHelper.getSortedSupportedModes(this);
        if (modes.isEmpty()) {
            Toast.makeText(this, "No display modes reported", Toast.LENGTH_SHORT).show();
            return;
        }
        Display.Mode active = DisplayModeHelper.getActiveMode(this);
        String[] labels = new String[modes.size()];
        for (int i = 0; i < modes.size(); i++) {
            Display.Mode mode = modes.get(i);
            String marker =
                    (active != null && mode.getModeId() == active.getModeId()) ? "  [ACTIVE]" : "";
            labels[i] = DisplayModeHelper.formatMode(mode) + marker;
        }

        new AlertDialog.Builder(this)
                .setTitle("Supported Display Modes (Select to Test 10s)")
                .setItems(
                        labels,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                testModeWithSafetyRevert(modes.get(which));
                            }
                        })
                .setNegativeButton("Close", null)
                .show();
    }

    private void testModeWithSafetyRevert(Display.Mode mode) {
        testModeWithSafetyRevert(
                mode.getModeId(),
                mode.getPhysicalWidth(),
                mode.getPhysicalHeight(),
                mode.getRefreshRate(),
                DisplayModeHelper.formatMode(mode));
    }

    private void testModeWithSafetyRevert(
            int modeId, int width, int height, float fps, final String description) {
        Bundle extras = new Bundle();
        extras.putInt(DisplayModeService.EXTRA_MODE_ID, modeId);
        extras.putInt(DisplayModeService.EXTRA_WIDTH, width);
        extras.putInt(DisplayModeService.EXTRA_HEIGHT, height);
        extras.putFloat(DisplayModeService.EXTRA_FPS, fps);
        extras.putInt(DisplayModeService.EXTRA_AUTO_REVERT_MS, (int) AUTO_REVERT_MS);
        startModeService(DisplayModeService.ACTION_MODE_SET, extras);

        dismissSafetyDialog();
        mSafetyDialog =
                new AlertDialog.Builder(this)
                        .setTitle("Confirm Display Mode")
                        .setMessage("Switched to " + description + ". Reverting in 10s...")
                        .setCancelable(false)
                        .setPositiveButton(
                                "Keep Mode",
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        cancelSafetyTimer();
                                        startModeService(
                                                DisplayModeService.ACTION_CONFIRM_MODE, null);
                                    }
                                })
                        .setNegativeButton(
                                "Revert Now",
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        cancelSafetyTimer();
                                        startModeService(
                                                DisplayModeService.ACTION_MODE_RESET, null);
                                    }
                                })
                        .create();
        mSafetyDialog.show();

        mSafetyTimer =
                new CountDownTimer(AUTO_REVERT_MS, 1000L) {
                    @Override
                    public void onTick(long millisUntilFinished) {
                        if (mSafetyDialog != null && mSafetyDialog.isShowing()) {
                            long sec = (millisUntilFinished + 999L) / 1000L;
                            mSafetyDialog.setMessage(
                                    "Switched to "
                                            + description
                                            + ".\nPress 'Keep Mode' or reverting in "
                                            + sec
                                            + "s...");
                        }
                    }

                    @Override
                    public void onFinish() {
                        dismissSafetyDialog();
                    }
                }.start();
    }

    private void cancelSafetyTimer() {
        if (mSafetyTimer != null) {
            mSafetyTimer.cancel();
            mSafetyTimer = null;
        }
    }

    private void dismissSafetyDialog() {
        cancelSafetyTimer();
        if (mSafetyDialog != null && mSafetyDialog.isShowing()) {
            mSafetyDialog.dismiss();
        }
        mSafetyDialog = null;
    }

    private void showAppPickerDialog() {
        final List<AppEntry> apps = loadLaunchableApps();
        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps found", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            AppEntry app = apps.get(i);
            DisplayModeRule existing = mRuleStore.getRule(app.packageName);
            String prefix = app.pinned ? "[*] " : "";
            String suffix = existing != null ? ("  [" + existing.describeMode() + "]") : "";
            labels[i] = prefix + app.label + " (" + app.packageName + ")" + suffix;
        }

        new AlertDialog.Builder(this)
                .setTitle("Select App for Display Rule")
                .setItems(
                        labels,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                AppEntry chosen = apps.get(which);
                                showModeSelectionForApp(chosen.packageName, chosen.label);
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showModeSelectionForApp(final String packageName, final String appLabel) {
        final List<Display.Mode> modes = DisplayModeHelper.getSortedSupportedModes(this);
        if (modes.isEmpty()) {
            Toast.makeText(this, "No display modes reported", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = new String[modes.size() + 1];
        for (int i = 0; i < modes.size(); i++) {
            items[i] = DisplayModeHelper.formatMode(modes.get(i));
        }
        items[modes.size()] = "Remove Rule (Use System Default)";

        new AlertDialog.Builder(this)
                .setTitle("Target Mode for " + appLabel)
                .setItems(
                        items,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == modes.size()) {
                                    mRuleStore.removeRule(packageName);
                                } else {
                                    Display.Mode m = modes.get(which);
                                    mRuleStore.saveRule(
                                            new DisplayModeRule(
                                                    packageName,
                                                    appLabel,
                                                    m.getPhysicalWidth(),
                                                    m.getPhysicalHeight(),
                                                    m.getRefreshRate(),
                                                    m.getModeId(),
                                                    true));
                                }
                                refreshUi();
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showRuleActionsDialog(final DisplayModeRule rule) {
        String[] actions = {
            "Change Target Mode",
            "Test Mode Now (10s Safe Revert)",
            rule.enabled ? "Pause Rule" : "Enable Rule",
            "Remove Rule"
        };
        new AlertDialog.Builder(this)
                .setTitle(rule.appLabel + " -> " + rule.describeMode())
                .setItems(
                        actions,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    showModeSelectionForApp(rule.packageName, rule.appLabel);
                                } else if (which == 1) {
                                    testModeWithSafetyRevert(
                                            rule.modeId,
                                            rule.width,
                                            rule.height,
                                            rule.fps,
                                            rule.describeMode());
                                } else if (which == 2) {
                                    mRuleStore.saveRule(rule.withEnabled(!rule.enabled));
                                    refreshUi();
                                } else if (which == 3) {
                                    mRuleStore.removeRule(rule.packageName);
                                    refreshUi();
                                }
                            }
                        })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showPermissionsDialog() {
        boolean canOverlay =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        boolean hasUsage = DisplayModeHelper.hasUsageStatsPermission(this);
        boolean accessibilityReady = DisplayModeHelper.isAccessibilityServiceEnabled(this);

        String message =
                "1. Display over other apps: "
                        + (canOverlay ? "GRANTED" : "MISSING")
                        + "\n2. Usage Access (No Accessibility): "
                        + (hasUsage ? "GRANTED" : "MISSING")
                        + "\n3. Accessibility Service (Optional): "
                        + (accessibilityReady ? "ENABLED" : "DISABLED")
                        + "\n\nADB Commands:\n"
                        + "adb shell appops set "
                        + getPackageName()
                        + " SYSTEM_ALERT_WINDOW allow\n"
                        + "adb shell appops set "
                        + getPackageName()
                        + " GET_USAGE_STATS allow";

        new AlertDialog.Builder(this)
                .setTitle("Permissions & Setup")
                .setMessage(message)
                .setPositiveButton(
                        "Usage Access Settings",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                openUsageAccessSettings();
                            }
                        })
                .setNeutralButton(
                        "Overlay Settings",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                openOverlaySettings();
                            }
                        })
                .setNegativeButton(
                        "Accessibility Settings",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                openAccessibilitySettings();
                            }
                        })
                .show();
    }

    private void openOverlaySettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return;
        }
        try {
            Intent intent =
                    new Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception ignored) {
                Toast.makeText(
                                this,
                                "Overlay settings unavailable on this firmware; use ADB appops.",
                                Toast.LENGTH_LONG)
                        .show();
            }
        }
    }

    private void openUsageAccessSettings() {
        try {
            Intent intent =
                    new Intent(
                            Settings.ACTION_USAGE_ACCESS_SETTINGS,
                            Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Exception ignored) {
                Toast.makeText(
                                this,
                                "Usage Access settings unavailable; grant via ADB appops.",
                                Toast.LENGTH_LONG)
                        .show();
            }
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(
                            this,
                            "Accessibility settings unavailable; use Usage Access mode instead.",
                            Toast.LENGTH_LONG)
                    .show();
        }
    }

    private List<AppEntry> loadLaunchableApps() {
        PackageManager pm = getPackageManager();
        Map<String, AppEntry> dedup = new LinkedHashMap<>();
        String selfPkg = getPackageName();

        String[] categories = {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};
        for (String category : categories) {
            Intent query = new Intent(Intent.ACTION_MAIN);
            query.addCategory(category);
            List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
            for (ResolveInfo info : resolved) {
                if (info.activityInfo == null) {
                    continue;
                }
                String pkg = info.activityInfo.packageName;
                if (pkg == null || pkg.equals(selfPkg) || dedup.containsKey(pkg)) {
                    continue;
                }
                CharSequence labelSeq = info.loadLabel(pm);
                String label = labelSeq != null ? labelSeq.toString().trim() : pkg;
                dedup.put(pkg, new AppEntry(pkg, label, PINNED_PACKAGES.contains(pkg)));
            }
        }

        List<AppEntry> result = new ArrayList<>(dedup.values());
        Collections.sort(
                result,
                new Comparator<AppEntry>() {
                    @Override
                    public int compare(AppEntry a, AppEntry b) {
                        if (a.pinned != b.pinned) {
                            return a.pinned ? -1 : 1;
                        }
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
        return result;
    }

    private void startModeService(String action, Bundle extras) {
        Intent serviceIntent = new Intent(this, DisplayModeService.class);
        serviceIntent.setAction(action);
        if (extras != null) {
            serviceIntent.putExtras(extras);
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception e) {
            Toast.makeText(
                            this,
                            "Failed to update display mode: " + e.getMessage(),
                            Toast.LENGTH_SHORT)
                    .show();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
