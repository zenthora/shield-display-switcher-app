package com.shield.displayswitcher;

import org.json.JSONException;
import org.json.JSONObject;

/** Unit tests for {@link DisplayModeRule}. */
public final class DisplayModeRuleTest {
    private DisplayModeRuleTest() {}

    public static void runAll() throws JSONException {
        testJsonRoundTripAndEquals();
        testFromJsonRejectsInvalidObjects();
        testDescribeModeAndWithEnabled();
    }

    private static void testJsonRoundTripAndEquals() throws JSONException {
        DisplayModeRule original =
                new DisplayModeRule("com.limelight.qiin", "Artemis", 2560, 1440, 120.0f, 96, true);
        JSONObject json = original.toJson();
        DisplayModeRule restored = DisplayModeRule.fromJson(json);

        assert original.equals(restored) : "Expected JSON round-trip to preserve rule equality";
        assert original.hashCode() == restored.hashCode()
                : "Expected equal rules to produce identical hashCodes";

        DisplayModeRule paused = original.withEnabled(false);
        assert !original.equals(paused) : "Expected enabled flag change to break equality";
        assert !paused.enabled : "Expected paused rule to have enabled=false";
    }

    private static void testFromJsonRejectsInvalidObjects() throws JSONException {
        assert DisplayModeRule.fromJson(null) == null : "Expected null input -> null rule";

        JSONObject noPkg = new JSONObject();
        noPkg.put("width", 1920);
        noPkg.put("height", 1080);
        assert DisplayModeRule.fromJson(noPkg) == null : "Expected missing packageName -> null";

        JSONObject noTarget = new JSONObject();
        noTarget.put("packageName", "org.xbmc.kodi");
        assert DisplayModeRule.fromJson(noTarget) == null
                : "Expected missing modeId and dimensions -> null";

        // Mode-ID-only rule should be accepted.
        JSONObject modeOnly = new JSONObject();
        modeOnly.put("packageName", "org.xbmc.kodi");
        modeOnly.put("modeId", 14);
        DisplayModeRule parsed = DisplayModeRule.fromJson(modeOnly);
        assert parsed != null && parsed.modeId == 14 && parsed.enabled
                : "Expected valid modeId-only rule with default enabled=true";
    }

    private static void testDescribeModeAndWithEnabled() {
        DisplayModeRule withFps =
                new DisplayModeRule("com.plexapp.android", "", 3840, 2160, 23.976f, 5, true);
        assert "com.plexapp.android".equals(withFps.appLabel)
                : "Expected empty label to fall back to packageName";
        assert "3840x2160 @ 23.98Hz".equals(withFps.describeMode());

        DisplayModeRule noFps =
                new DisplayModeRule("org.xbmc.kodi", "Kodi", 1920, 1080, 0f, 2, true);
        assert "1920x1080".equals(noFps.describeMode());

        DisplayModeRule idOnly = new DisplayModeRule("org.xbmc.kodi", "Kodi", 0, 0, 0f, 11, true);
        assert "Mode 11".equals(idOnly.describeMode());
    }
}
