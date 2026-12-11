package com.shield.displayswitcher;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;
import java.util.Objects;

/** Persisted per-app display mode override rule. */
public class DisplayModeRule {
    public final String packageName;
    public final String appLabel;
    public final int width;
    public final int height;
    public final float fps;
    public final int modeId;
    public final boolean enabled;

    public DisplayModeRule(
            String packageName,
            String appLabel,
            int width,
            int height,
            float fps,
            int modeId,
            boolean enabled) {
        this.packageName = packageName;
        this.appLabel = appLabel != null && !appLabel.isEmpty() ? appLabel : packageName;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.modeId = modeId;
        this.enabled = enabled;
    }

    /** Returns a copy of this rule with updated {@code enabled} flag. */
    public DisplayModeRule withEnabled(boolean nextEnabled) {
        return new DisplayModeRule(packageName, appLabel, width, height, fps, modeId, nextEnabled);
    }

    /** Formats the target resolution and refresh rate for display in the TV UI. */
    public String describeMode() {
        if (width > 0 && height > 0) {
            if (fps > 0f) {
                return String.format(Locale.US, "%dx%d @ %.2fHz", width, height, fps);
            }
            return width + "x" + height;
        }
        return "Mode " + modeId;
    }

    /** Serializes this rule to JSON for SharedPreferences persistence. */
    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("packageName", packageName);
        obj.put("appLabel", appLabel);
        obj.put("width", width);
        obj.put("height", height);
        obj.put("fps", (double) fps);
        obj.put("modeId", modeId);
        obj.put("enabled", enabled);
        return obj;
    }

    /** Deserializes a rule from JSON, returning null if required fields are invalid. */
    public static DisplayModeRule fromJson(JSONObject obj) {
        if (obj == null) {
            return null;
        }
        String pkg = obj.optString("packageName", "");
        if (pkg.isEmpty()) {
            return null;
        }
        String label = obj.optString("appLabel", pkg);
        int width = obj.optInt("width", 0);
        int height = obj.optInt("height", 0);
        float fps = (float) obj.optDouble("fps", 0.0);
        int modeId = obj.optInt("modeId", 0);
        boolean enabled = obj.optBoolean("enabled", true);
        if (modeId <= 0 && (width <= 0 || height <= 0)) {
            return null;
        }
        return new DisplayModeRule(pkg, label, width, height, fps, modeId, enabled);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DisplayModeRule)) {
            return false;
        }
        DisplayModeRule other = (DisplayModeRule) o;
        return width == other.width
                && height == other.height
                && Float.floatToIntBits(fps) == Float.floatToIntBits(other.fps)
                && modeId == other.modeId
                && enabled == other.enabled
                && Objects.equals(packageName, other.packageName)
                && Objects.equals(appLabel, other.appLabel);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                packageName, appLabel, width, height, Float.floatToIntBits(fps), modeId, enabled);
    }
}
