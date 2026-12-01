package com.shield.displayswitcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** SharedPreferences-backed store for per-app display rules and watcher settings. */
public class RuleStore {
    private static final String TAG = "DisplaySwitcher";
    private static final String PREFS_NAME = "display_switcher_prefs";
    private static final String KEY_RULES_JSON = "rules_json";
    private static final String KEY_WATCHER_ENABLED = "watcher_enabled";
    private static final String KEY_WATCHER_MODE = "watcher_mode";
    private static final String KEY_DEBOUNCE_MS = "debounce_ms";
    private static final String KEY_SHOW_TOASTS = "show_toasts";

    public static final String WATCHER_MODE_USAGE_STATS = "usage_stats";
    public static final String WATCHER_MODE_ACCESSIBILITY = "accessibility";
    public static final String WATCHER_MODE_OFF = "off";

    public static final long DEFAULT_DEBOUNCE_MS = 3000L;

    private static final Set<String> IGNORED_PACKAGES =
            Collections.unmodifiableSet(
                    new HashSet<>(
                            Arrays.asList(
                                    "com.android.systemui",
                                    "android",
                                    "com.google.android.inputmethod.latin",
                                    "com.google.android.katniss",
                                    "com.android.permissioncontroller",
                                    "com.google.android.permissioncontroller",
                                    "com.shield.displayswitcher",
                                    "com.shield.displayhelper")));

    private final SharedPreferences mPrefs;

    public RuleStore(Context context) {
        mPrefs =
                context.getApplicationContext()
                        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Returns the active watcher backend ({@code usage_stats}, {@code accessibility}, or {@code
     * off}).
     */
    public String getWatcherMode() {
        String mode = mPrefs.getString(KEY_WATCHER_MODE, null);
        if (WATCHER_MODE_USAGE_STATS.equals(mode)
                || WATCHER_MODE_ACCESSIBILITY.equals(mode)
                || WATCHER_MODE_OFF.equals(mode)) {
            return mode;
        }
        boolean legacyEnabled = mPrefs.getBoolean(KEY_WATCHER_ENABLED, true);
        return legacyEnabled ? WATCHER_MODE_USAGE_STATS : WATCHER_MODE_OFF;
    }

    /** Persists the selected watcher backend mode and mirrors the legacy boolean flag. */
    public void setWatcherMode(String mode) {
        String normalized;
        if (WATCHER_MODE_ACCESSIBILITY.equals(mode) || WATCHER_MODE_OFF.equals(mode)) {
            normalized = mode;
        } else {
            normalized = WATCHER_MODE_USAGE_STATS;
        }
        mPrefs.edit()
                .putString(KEY_WATCHER_MODE, normalized)
                .putBoolean(KEY_WATCHER_ENABLED, !WATCHER_MODE_OFF.equals(normalized))
                .apply();
    }

    public boolean isWatcherEnabled() {
        return !WATCHER_MODE_OFF.equals(getWatcherMode());
    }

    public long getDebounceMs() {
        return mPrefs.getLong(KEY_DEBOUNCE_MS, DEFAULT_DEBOUNCE_MS);
    }

    public void setDebounceMs(long debounceMs) {
        mPrefs.edit().putLong(KEY_DEBOUNCE_MS, Math.max(0L, debounceMs)).apply();
    }

    public boolean isShowToasts() {
        return mPrefs.getBoolean(KEY_SHOW_TOASTS, true);
    }

    public void setShowToasts(boolean showToasts) {
        mPrefs.edit().putBoolean(KEY_SHOW_TOASTS, showToasts).apply();
    }

    /** Returns true for transient system/IME/self packages that should not reset active rules. */
    public boolean isIgnoredPackage(String packageName) {
        return packageName == null
                || packageName.isEmpty()
                || IGNORED_PACKAGES.contains(packageName);
    }

    /** Returns all saved rules in insertion order. */
    public List<DisplayModeRule> getRules() {
        Map<String, DisplayModeRule> map = loadRuleMap();
        return new ArrayList<>(map.values());
    }

    /** Returns the rule for {@code packageName}, or null if none exists. */
    public DisplayModeRule getRule(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return null;
        }
        return loadRuleMap().get(packageName);
    }

    /** Returns an enabled rule for {@code packageName}, or null if absent/disabled. */
    public DisplayModeRule getEnabledRule(String packageName) {
        DisplayModeRule rule = getRule(packageName);
        return (rule != null && rule.enabled) ? rule : null;
    }

    /** Inserts or replaces the rule for {@code rule.packageName}. */
    public void saveRule(DisplayModeRule rule) {
        if (rule == null || rule.packageName == null || rule.packageName.isEmpty()) {
            return;
        }
        Map<String, DisplayModeRule> map = loadRuleMap();
        map.put(rule.packageName, rule);
        saveRuleMap(map);
    }

    /** Deletes the rule for {@code packageName} if present. */
    public void removeRule(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        Map<String, DisplayModeRule> map = loadRuleMap();
        if (map.remove(packageName) != null) {
            saveRuleMap(map);
        }
    }

    private Map<String, DisplayModeRule> loadRuleMap() {
        Map<String, DisplayModeRule> map = new LinkedHashMap<>();
        String raw = mPrefs.getString(KEY_RULES_JSON, "");
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                DisplayModeRule rule = DisplayModeRule.fromJson(array.optJSONObject(i));
                if (rule != null) {
                    map.put(rule.packageName, rule);
                }
            }
        } catch (JSONException e) {
            Log.e(TAG, "Failed to parse stored rules JSON", e);
        }
        return map;
    }

    private void saveRuleMap(Map<String, DisplayModeRule> map) {
        JSONArray array = new JSONArray();
        for (DisplayModeRule rule : map.values()) {
            try {
                array.put(rule.toJson());
            } catch (JSONException e) {
                Log.e(TAG, "Failed to serialize rule for " + rule.packageName, e);
            }
        }
        mPrefs.edit().putString(KEY_RULES_JSON, array.toString()).apply();
    }
}
