package com.shield.displayswitcher;

import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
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

    /** Checks whether {@link DisplayWatcherService} is enabled in secure Accessibility settings. */
    public static boolean isAccessibilityServiceEnabled(Context context) {
        if (DisplayWatcherService.isRunning()) {
            return true;
        }
        int enabled =
                Settings.Secure.getInt(
                        context.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0);
        if (enabled != 1) {
            return false;
        }
        String raw =
                Settings.Secure.getString(
                        context.getContentResolver(),
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        ComponentName expected = new ComponentName(context, DisplayWatcherService.class);
        String flat = expected.flattenToString();
        String shortFlat = expected.flattenToShortString();
        String[] parts = raw.split(":");
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.equalsIgnoreCase(flat) || trimmed.equalsIgnoreCase(shortFlat)) {
                return true;
            }
        }
        return false;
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
}
