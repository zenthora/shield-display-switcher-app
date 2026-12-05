package com.shield.displayswitcher;

import android.app.AppOpsManager;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Pure display-mode lookup, formatting, and permission inspection utilities. */
public final class DisplayModeHelper {
    public static final float FPS_TOLERANCE_HZ = 2.0f;

    private DisplayModeHelper() {}

    /** Returns the default {@link Display} or null if unavailable. */
    @SuppressWarnings("deprecation")
    public static Display getDefaultDisplay(Context context) {
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        return wm != null ? wm.getDefaultDisplay() : null;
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
                new Comparator<Display.Mode>() {
                    @Override
                    public int compare(Display.Mode a, Display.Mode b) {
                        int cmpW = Integer.compare(b.getPhysicalWidth(), a.getPhysicalWidth());
                        if (cmpW != 0) {
                            return cmpW;
                        }
                        int cmpH = Integer.compare(b.getPhysicalHeight(), a.getPhysicalHeight());
                        if (cmpH != 0) {
                            return cmpH;
                        }
                        return Float.compare(b.getRefreshRate(), a.getRefreshRate());
                    }
                });
        return list;
    }

    /**
     * Resolves a mode by {@code width}x{@code height} and closest {@code fps} (within ±2.0Hz)
     * first, falling back to {@code modeId} so rules remain resilient across EDID renumbering.
     */
    public static Display.Mode findBestMode(
            Display.Mode[] modes, int modeId, int targetW, int targetH, float targetFps) {
        if (modes == null || modes.length == 0) {
            return null;
        }

        if (targetW > 0 && targetH > 0) {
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
                return bestMatch;
            }
        }

        if (modeId > 0) {
            for (Display.Mode mode : modes) {
                if (mode.getModeId() == modeId) {
                    return mode;
                }
            }
        }

        return null;
    }

    /** Picks the highest-Hz 2560x1440 (>100Hz) mode, falling back to 1920x1080 (>100Hz). */
    public static Display.Mode findBest120HzMode(Display.Mode[] modes) {
        if (modes == null) {
            return null;
        }
        Display.Mode best1440p = null;
        Display.Mode best1080p = null;
        for (Display.Mode mode : modes) {
            int w = mode.getPhysicalWidth();
            int h = mode.getPhysicalHeight();
            float fps = mode.getRefreshRate();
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
        return best1440p != null ? best1440p : best1080p;
    }

    /** Returns true if any supported mode exceeds 100Hz. */
    public static boolean hasHighRefreshMode(Display.Mode[] modes) {
        if (modes == null) {
            return false;
        }
        for (Display.Mode mode : modes) {
            if (mode.getRefreshRate() > 100f) {
                return true;
            }
        }
        return false;
    }

    /** Returns true if any supported mode is 2560x1440. */
    public static boolean has1440pMode(Display.Mode[] modes) {
        if (modes == null) {
            return false;
        }
        for (Display.Mode mode : modes) {
            if (mode.getPhysicalWidth() == 2560 && mode.getPhysicalHeight() == 1440) {
                return true;
            }
        }
        return false;
    }

    /** Formats a {@link Display.Mode} as {@code WxH @ XX.XXHz (id=N)}. */
    public static String formatMode(Display.Mode mode) {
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
                && active.getPhysicalWidth() >= 3840
                && active.getPhysicalHeight() >= 2160
                && metrics.widthPixels >= 3840
                && metrics.heightPixels >= 2160
                && metrics.densityDpi <= 320;
    }

    /**
     * Picks an alternate-resolution mode to force Android/Shield WindowManager to reinstate its
     * {@code 1920x1080} UI override size (prefers {@code 1920x1080} at closest fps, then {@code
     * 2560x1440}, then any other non-active resolution).
     */
    public static Display.Mode findScalingCycleMode(Display.Mode[] modes, Display.Mode active) {
        if (modes == null || modes.length == 0) {
            return null;
        }
        int activeW = active != null ? active.getPhysicalWidth() : 0;
        int activeH = active != null ? active.getPhysicalHeight() : 0;
        float activeFps = active != null ? active.getRefreshRate() : 59.94f;

        if (activeW != 1920 || activeH != 1080) {
            Display.Mode mode1080p = findClosestFpsForSize(modes, 1920, 1080, activeFps);
            if (mode1080p != null) {
                return mode1080p;
            }
        }
        if (activeW != 2560 || activeH != 1440) {
            Display.Mode mode1440p = findClosestFpsForSize(modes, 2560, 1440, activeFps);
            if (mode1440p != null) {
                return mode1440p;
            }
        }

        Display.Mode fallback = null;
        boolean fallbackBelow4k = false;
        long fallbackArea = -1L;
        float fallbackDiff = Float.MAX_VALUE;
        for (Display.Mode mode : modes) {
            int w = mode.getPhysicalWidth();
            int h = mode.getPhysicalHeight();
            if (w <= 0 || h <= 0 || (w == activeW && h == activeH)) {
                continue;
            }
            long area = (long) w * h;
            boolean below4k = area < 3840L * 2160L;
            float diff = Math.abs(mode.getRefreshRate() - activeFps);
            if (fallback == null
                    || (below4k && !fallbackBelow4k)
                    || (below4k == fallbackBelow4k
                            && (area > fallbackArea
                                    || (area == fallbackArea && diff < fallbackDiff)))) {
                fallback = mode;
                fallbackBelow4k = below4k;
                fallbackArea = area;
                fallbackDiff = diff;
            }
        }
        return fallback;
    }

    private static Display.Mode findClosestFpsForSize(
            Display.Mode[] modes, int targetW, int targetH, float targetFps) {
        Display.Mode best = null;
        float bestDiff = Float.MAX_VALUE;
        for (Display.Mode mode : modes) {
            if (mode.getPhysicalWidth() == targetW && mode.getPhysicalHeight() == targetH) {
                float diff = Math.abs(mode.getRefreshRate() - targetFps);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = mode;
                }
            }
        }
        return best;
    }

    /** Returns {@link Settings.Global#BOOT_COUNT}, or {@code -1} if unavailable. */
    public static int getBootCount(Context context) {
        try {
            return Settings.Global.getInt(
                    context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Exception e) {
            return -1;
        }
    }
}
