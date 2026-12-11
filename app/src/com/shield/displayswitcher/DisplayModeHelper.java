package com.shield.displayswitcher;

import android.app.AppOpsManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Pure display-mode lookup, formatting, and permission inspection utilities. */
public final class DisplayModeHelper {
    public static final float FPS_TOLERANCE_HZ = 2.0f;
    private static volatile int sCachedBootCount = Integer.MIN_VALUE;

    /** Lightweight immutable display-mode descriptor usable in pure-JVM unit tests. */
    public static final class ModeInfo {
        public final int modeId;
        public final int width;
        public final int height;
        public final float refreshRate;

        public ModeInfo(int modeId, int width, int height, float refreshRate) {
            this.modeId = modeId;
            this.width = width;
            this.height = height;
            this.refreshRate = refreshRate;
        }

        public static ModeInfo fromDisplayMode(Display.Mode mode) {
            if (mode == null) {
                return null;
            }
            return new ModeInfo(
                    mode.getModeId(),
                    mode.getPhysicalWidth(),
                    mode.getPhysicalHeight(),
                    mode.getRefreshRate());
        }
    }

    private DisplayModeHelper() {}

    /** Returns the default {@link Display} or null if unavailable. */
    public static Display getDefaultDisplay(Context context) {
        DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        return dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
    }

    /** Returns all physical modes reported by the default display (empty array if unavailable). */
    public static Display.Mode[] getSupportedModes(Context context) {
        Display display = getDefaultDisplay(context);
        if (display == null) {
            return new Display.Mode[0];
        }
        Display.Mode[] modes = display.getSupportedModes();
        return modes != null ? modes : new Display.Mode[0];
    }

    /** Returns the currently active {@link Display.Mode} or null if unavailable. */
    public static Display.Mode getActiveMode(Context context) {
        Display display = getDefaultDisplay(context);
        return display != null ? display.getMode() : null;
    }

    /** Returns supported modes sorted descending by width, height, and refresh rate. */
    public static List<Display.Mode> getSortedSupportedModes(Context context) {
        Display.Mode[] raw = getSupportedModes(context);
        List<Display.Mode> list = new ArrayList<>(raw.length);
        Collections.addAll(list, raw);
        Collections.sort(
                list,
                (a, b) -> {
                    int cmpW = Integer.compare(b.getPhysicalWidth(), a.getPhysicalWidth());
                    if (cmpW != 0) {
                        return cmpW;
                    }
                    int cmpH = Integer.compare(b.getPhysicalHeight(), a.getPhysicalHeight());
                    if (cmpH != 0) {
                        return cmpH;
                    }
                    return Float.compare(b.getRefreshRate(), a.getRefreshRate());
                });
        return list;
    }

    /**
     * Resolves a mode strictly by {@code width}x{@code height} and closest {@code fps} (within ±2.0
     * Hz) when resolution is specified, or by {@code modeId} only when {@code width}/{@code height}
     * are omitted. Never falls back to {@code modeId} on a resolution miss to avoid EDID mode-ID
     * mismatches across displays.
     */
    public static Display.Mode findBestMode(
            Display.Mode[] modes, int modeId, int targetW, int targetH, float targetFps) {
        int idx = findBestModeIndex(toModeInfoArray(modes), modeId, targetW, targetH, targetFps);
        return idx >= 0 ? modes[idx] : null;
    }

    /** Pure-Java overload of {@link #findBestMode(Display.Mode[], int, int, int, float)}. */
    public static ModeInfo findBestMode(
            ModeInfo[] modes, int modeId, int targetW, int targetH, float targetFps) {
        int idx = findBestModeIndex(modes, modeId, targetW, targetH, targetFps);
        return idx >= 0 ? modes[idx] : null;
    }

    /**
     * Returns the index in {@code modes} matching the requested resolution/fps or modeId, or -1.
     */
    public static int findBestModeIndex(
            ModeInfo[] modes, int modeId, int targetW, int targetH, float targetFps) {
        if (modes == null || modes.length == 0) {
            return -1;
        }

        if (targetW > 0 && targetH > 0) {
            int bestIdx = -1;
            float bestDiff = Float.MAX_VALUE;
            float bestFps = -1f;
            for (int i = 0; i < modes.length; i++) {
                ModeInfo mode = modes[i];
                if (mode != null && mode.width == targetW && mode.height == targetH) {
                    float fps = mode.refreshRate;
                    if (targetFps > 0f) {
                        float diff = Math.abs(fps - targetFps);
                        if (diff <= FPS_TOLERANCE_HZ
                                && (bestIdx < 0
                                        || diff < bestDiff
                                        || (Float.compare(diff, bestDiff) == 0
                                                && modeId > 0
                                                && mode.modeId == modeId))) {
                            bestDiff = diff;
                            bestIdx = i;
                        }
                    } else if (bestIdx < 0
                            || fps > bestFps
                            || (Float.compare(fps, bestFps) == 0
                                    && modeId > 0
                                    && mode.modeId == modeId)) {
                        bestFps = fps;
                        bestIdx = i;
                    }
                }
            }
            return bestIdx;
        }

        if (modeId > 0) {
            for (int i = 0; i < modes.length; i++) {
                ModeInfo mode = modes[i];
                if (mode != null && mode.modeId == modeId) {
                    return i;
                }
            }
        }

        return -1;
    }

    /**
     * Picks the highest-resolution and highest-Hz mode exceeding 100Hz (e.g. 4K120 or 1440p120).
     */
    public static Display.Mode findBest120HzMode(Display.Mode[] modes) {
        int idx = findBest120HzModeIndex(toModeInfoArray(modes));
        return idx >= 0 ? modes[idx] : null;
    }

    /** Pure-Java overload of {@link #findBest120HzMode(Display.Mode[])}. */
    public static ModeInfo findBest120HzMode(ModeInfo[] modes) {
        int idx = findBest120HzModeIndex(modes);
        return idx >= 0 ? modes[idx] : null;
    }

    /** Returns the index of the highest-resolution >100Hz mode in {@code modes}, or -1. */
    public static int findBest120HzModeIndex(ModeInfo[] modes) {
        if (modes == null) {
            return -1;
        }
        int bestIdx = -1;
        long bestArea = -1L;
        float bestFps = -1f;
        for (int i = 0; i < modes.length; i++) {
            ModeInfo mode = modes[i];
            if (mode == null || mode.width <= 0 || mode.height <= 0 || mode.refreshRate <= 100f) {
                continue;
            }
            long area = (long) mode.width * mode.height;
            if (bestIdx < 0
                    || area > bestArea
                    || (area == bestArea && mode.refreshRate > bestFps)) {
                bestIdx = i;
                bestArea = area;
                bestFps = mode.refreshRate;
            }
        }
        return bestIdx;
    }

    /** Returns true if any supported mode exceeds 100Hz. */
    public static boolean hasHighRefreshMode(Display.Mode[] modes) {
        return hasHighRefreshMode(toModeInfoArray(modes));
    }

    /** Pure-Java overload of {@link #hasHighRefreshMode(Display.Mode[])}. */
    public static boolean hasHighRefreshMode(ModeInfo[] modes) {
        if (modes == null) {
            return false;
        }
        for (ModeInfo mode : modes) {
            if (mode != null && mode.refreshRate > 100f) {
                return true;
            }
        }
        return false;
    }

    /** Returns true if any supported mode is 2560x1440. */
    public static boolean has1440pMode(Display.Mode[] modes) {
        return has1440pMode(toModeInfoArray(modes));
    }

    /** Pure-Java overload of {@link #has1440pMode(Display.Mode[])}. */
    public static boolean has1440pMode(ModeInfo[] modes) {
        if (modes == null) {
            return false;
        }
        for (ModeInfo mode : modes) {
            if (mode != null && mode.width == 2560 && mode.height == 1440) {
                return true;
            }
        }
        return false;
    }

    /** Formats a {@link Display.Mode} as {@code WxH @ XX.XXHz (id=N)}. */
    public static String formatMode(Display.Mode mode) {
        return formatMode(ModeInfo.fromDisplayMode(mode));
    }

    /** Pure-Java overload of {@link #formatMode(Display.Mode)}. */
    public static String formatMode(ModeInfo mode) {
        if (mode == null) {
            return "unknown";
        }
        return String.format(
                Locale.US,
                "%dx%d @ %.2fHz (id=%d)",
                mode.width,
                mode.height,
                mode.refreshRate,
                mode.modeId);
    }

    /** Checks whether {@code PACKAGE_USAGE_STATS} ({@code GET_USAGE_STATS}) is granted. */
    @SuppressWarnings("deprecation")
    public static boolean hasUsageStatsPermission(Context context) {
        AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) {
            return false;
        }
        int mode;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mode =
                    appOps.unsafeCheckOpNoThrow(
                            AppOpsManager.OPSTR_GET_USAGE_STATS,
                            android.os.Process.myUid(),
                            context.getPackageName());
        } else {
            mode =
                    appOps.checkOpNoThrow(
                            AppOpsManager.OPSTR_GET_USAGE_STATS,
                            android.os.Process.myUid(),
                            context.getPackageName());
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    /** Returns real display metrics for the default display, or null if unavailable. */
    @SuppressWarnings("deprecation")
    public static DisplayMetrics getRealDisplayMetrics(Context context) {
        Display display = getDefaultDisplay(context);
        if (display == null) {
            return null;
        }
        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        return metrics;
    }

    /**
     * Returns true when Shield TV booted into native 4K UI coordinates ({@code >=3840x2160} at
     * {@code <=320dpi}) without its standard {@code 1920x1080} WindowManager override size.
     */
    public static boolean isBroken4kUiScaling(Context context) {
        Display.Mode active = getActiveMode(context);
        DisplayMetrics metrics = getRealDisplayMetrics(context);
        return active != null
                && metrics != null
                && isBroken4kUiScaling(
                        active.getPhysicalWidth(),
                        active.getPhysicalHeight(),
                        metrics.widthPixels,
                        metrics.heightPixels,
                        metrics.densityDpi);
    }

    /** Pure-Java check for broken 4K UI scaling based on physical mode and real UI metrics. */
    public static boolean isBroken4kUiScaling(
            int physW, int physH, int uiW, int uiH, int densityDpi) {
        return physW >= 3840 && physH >= 2160 && uiW >= 3840 && uiH >= 2160 && densityDpi <= 320;
    }

    /**
     * Picks an alternate-resolution mode to force Android/Shield WindowManager to reinstate its
     * {@code 1920x1080} UI override size (prefers {@code 1920x1080} at closest fps, then {@code
     * 2560x1440}, then any other non-active resolution).
     */
    public static Display.Mode findScalingCycleMode(Display.Mode[] modes, Display.Mode active) {
        int idx =
                findScalingCycleModeIndex(toModeInfoArray(modes), ModeInfo.fromDisplayMode(active));
        return idx >= 0 ? modes[idx] : null;
    }

    /** Pure-Java overload of {@link #findScalingCycleMode(Display.Mode[], Display.Mode)}. */
    public static ModeInfo findScalingCycleMode(ModeInfo[] modes, ModeInfo active) {
        int idx = findScalingCycleModeIndex(modes, active);
        return idx >= 0 ? modes[idx] : null;
    }

    /** Returns the index of an alternate-resolution scaling-cycle mode in {@code modes}, or -1. */
    public static int findScalingCycleModeIndex(ModeInfo[] modes, ModeInfo active) {
        if (modes == null || modes.length == 0) {
            return -1;
        }
        int activeW = active != null ? active.width : 0;
        int activeH = active != null ? active.height : 0;
        float activeFps = active != null ? active.refreshRate : 59.94f;

        if (activeW != 1920 || activeH != 1080) {
            int idx1080p = findClosestFpsIndexForSize(modes, 1920, 1080, activeFps);
            if (idx1080p >= 0) {
                return idx1080p;
            }
        }
        if (activeW != 2560 || activeH != 1440) {
            int idx1440p = findClosestFpsIndexForSize(modes, 2560, 1440, activeFps);
            if (idx1440p >= 0) {
                return idx1440p;
            }
        }

        int fallbackIdx = -1;
        boolean fallbackBelow4k = false;
        long fallbackArea = -1L;
        float fallbackDiff = Float.MAX_VALUE;
        for (int i = 0; i < modes.length; i++) {
            ModeInfo mode = modes[i];
            if (mode == null) {
                continue;
            }
            int w = mode.width;
            int h = mode.height;
            if (w <= 0 || h <= 0 || (w == activeW && h == activeH)) {
                continue;
            }
            long area = (long) w * h;
            boolean below4k = area < 3840L * 2160L;
            float diff = Math.abs(mode.refreshRate - activeFps);
            if (fallbackIdx < 0
                    || (below4k && !fallbackBelow4k)
                    || (below4k == fallbackBelow4k
                            && (area > fallbackArea
                                    || (area == fallbackArea && diff < fallbackDiff)))) {
                fallbackIdx = i;
                fallbackBelow4k = below4k;
                fallbackArea = area;
                fallbackDiff = diff;
            }
        }
        return fallbackIdx;
    }

    private static int findClosestFpsIndexForSize(
            ModeInfo[] modes, int targetW, int targetH, float targetFps) {
        int bestIdx = -1;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < modes.length; i++) {
            ModeInfo mode = modes[i];
            if (mode != null && mode.width == targetW && mode.height == targetH) {
                float diff = Math.abs(mode.refreshRate - targetFps);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = i;
                }
            }
        }
        return bestIdx;
    }

    private static ModeInfo[] toModeInfoArray(Display.Mode[] modes) {
        if (modes == null) {
            return null;
        }
        ModeInfo[] infos = new ModeInfo[modes.length];
        for (int i = 0; i < modes.length; i++) {
            infos[i] = ModeInfo.fromDisplayMode(modes[i]);
        }
        return infos;
    }

    /**
     * Returns {@link Settings.Global#BOOT_COUNT}, cached per process when valid, or {@code -1} if
     * unavailable.
     */
    public static int getBootCount(Context context) {
        int cached = sCachedBootCount;
        if (cached != Integer.MIN_VALUE) {
            return cached;
        }
        try {
            int value =
                    Settings.Global.getInt(
                            context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            if (value >= 0) {
                sCachedBootCount = value;
            }
            return value;
        } catch (Exception e) {
            return -1;
        }
    }
}
