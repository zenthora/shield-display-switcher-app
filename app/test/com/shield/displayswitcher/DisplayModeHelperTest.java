package com.shield.displayswitcher;

import com.shield.displayswitcher.DisplayModeHelper.ModeInfo;

/** Unit tests for {@link DisplayModeHelper}. */
public final class DisplayModeHelperTest {
    private DisplayModeHelperTest() {}

    public static void runAll() {
        testFindBestModeStrictResolutionNoEdidRoulette();
        testFindBestModeToleranceAndTieBreaker();
        testFindBestModeByIdOnlyWhenResolutionOmitted();
        testFindBest120HzModePrefersHighestResolution();
        testFindScalingCycleMode();
        testIsBroken4kUiScaling();
        testFormatAndCapabilities();
    }

    private static void testFindBestModeStrictResolutionNoEdidRoulette() {
        ModeInfo[] tv60HzModes = {
            new ModeInfo(12, 720, 480, 59.94f),
            new ModeInfo(13, 1920, 1080, 59.94f),
            new ModeInfo(14, 3840, 2160, 59.94f)
        };
        // Saved rule targeted 2560x1440 @ 120Hz with old modeId=12 on Shield+Monitor,
        // now attached to a 60Hz TV where modeId=12 belongs to 720x480. Must return null.
        ModeInfo match = DisplayModeHelper.findBestMode(tv60HzModes, 12, 2560, 1440, 120.0f);
        assert match == null
                : "Expected null when target resolution is absent, got "
                        + DisplayModeHelper.formatMode(match);

        // Even with fps omitted (0), a missing resolution must NOT fall back to modeId=12.
        ModeInfo matchNoFps = DisplayModeHelper.findBestMode(tv60HzModes, 12, 2560, 1440, 0f);
        assert matchNoFps == null : "Expected null when resolution is missing and fps=0";
    }

    private static void testFindBestModeToleranceAndTieBreaker() {
        ModeInfo[] modes = {
            new ModeInfo(1, 3840, 2160, 23.976f),
            new ModeInfo(2, 3840, 2160, 24.0f),
            new ModeInfo(3, 3840, 2160, 59.94f),
            new ModeInfo(4, 2560, 1440, 119.88f),
            new ModeInfo(5, 2560, 1440, 120.0f)
        };

        // 60Hz matches 59.94Hz within +/-2Hz tolerance.
        ModeInfo m60 = DisplayModeHelper.findBestMode(modes, 99, 3840, 2160, 60.0f);
        assert m60 != null && m60.modeId == 3 : "Expected mode 3 for 4K60 tolerance match";

        // Out of +/-2Hz tolerance for 4K120 -> null.
        ModeInfo m4k120 = DisplayModeHelper.findBestMode(modes, 3, 3840, 2160, 120.0f);
        assert m4k120 == null : "Expected null when fps differs by more than 2Hz";

        // Tie-breaker: 119.88 vs 120.0 against target 119.94 -> exact midpoint (diff 0.06 each),
        // prefers matching modeId=4 when provided.
        ModeInfo[] symmetricModes = {
            new ModeInfo(4, 2560, 1440, 120.0f), new ModeInfo(5, 2560, 1440, 120.0f)
        };
        ModeInfo tie = DisplayModeHelper.findBestMode(symmetricModes, 5, 2560, 1440, 120.0f);
        assert tie != null && tie.modeId == 5 : "Expected tie-breaker to prefer matching modeId";

        // targetFps == 0 picks highest refresh rate for requested resolution.
        ModeInfo highest1440 = DisplayModeHelper.findBestMode(modes, 0, 2560, 1440, 0f);
        assert highest1440 != null && highest1440.modeId == 5
                : "Expected highest refresh rate when targetFps=0";
    }

    private static void testFindBestModeByIdOnlyWhenResolutionOmitted() {
        ModeInfo[] modes = {
            new ModeInfo(7, 1920, 1080, 59.94f), new ModeInfo(8, 3840, 2160, 59.94f)
        };
        ModeInfo match = DisplayModeHelper.findBestMode(modes, 7, 0, 0, 0f);
        assert match != null && match.modeId == 7 : "Expected modeId=7 lookup when width/height=0";

        ModeInfo missing = DisplayModeHelper.findBestMode(modes, 99, 0, 0, 0f);
        assert missing == null : "Expected null when modeId does not exist";
    }

    private static void testFindBest120HzModePrefersHighestResolution() {
        // HDMI 2.1 TV exposing 4K120, 1440p120, 1080p120 -> picks 4K120.
        ModeInfo[] hdmi21 = {
            new ModeInfo(1, 1920, 1080, 120.0f),
            new ModeInfo(2, 2560, 1440, 120.0f),
            new ModeInfo(3, 3840, 2160, 59.94f),
            new ModeInfo(4, 3840, 2160, 120.0f)
        };
        ModeInfo best21 = DisplayModeHelper.findBest120HzMode(hdmi21);
        assert best21 != null && best21.modeId == 4 : "Expected 4K120 on HDMI 2.1 display";

        // Shield TV (HDMI 2.0b) exposing 4K60, 1440p120, 1080p120 -> picks 1440p120.
        ModeInfo[] shieldModes = {
            new ModeInfo(1, 1920, 1080, 119.88f),
            new ModeInfo(2, 2560, 1440, 120.0f),
            new ModeInfo(3, 3840, 2160, 59.94f)
        };
        ModeInfo bestShield = DisplayModeHelper.findBest120HzMode(shieldModes);
        assert bestShield != null && bestShield.modeId == 2
                : "Expected 1440p120 on Shield HDMI 2.0b";

        // 1080p120-only TV -> picks 1080p120.
        ModeInfo[] fhd120 = {
            new ModeInfo(1, 1920, 1080, 120.0f), new ModeInfo(2, 3840, 2160, 60.0f)
        };
        ModeInfo best1080 = DisplayModeHelper.findBest120HzMode(fhd120);
        assert best1080 != null && best1080.modeId == 1 : "Expected 1080p120 fallback";

        // 60Hz-only TV -> null.
        ModeInfo[] sixtyOnly = {
            new ModeInfo(1, 1920, 1080, 60.0f), new ModeInfo(2, 3840, 2160, 59.94f)
        };
        assert DisplayModeHelper.findBest120HzMode(sixtyOnly) == null
                : "Expected null when no >100Hz mode exists";
    }

    private static void testFindScalingCycleMode() {
        ModeInfo active4k = new ModeInfo(10, 3840, 2160, 59.94f);
        ModeInfo[] modes = {
            active4k,
            new ModeInfo(11, 2560, 1440, 60.0f),
            new ModeInfo(12, 1920, 1080, 120.0f),
            new ModeInfo(13, 1920, 1080, 59.94f)
        };
        ModeInfo cycle = DisplayModeHelper.findScalingCycleMode(modes, active4k);
        assert cycle != null && cycle.modeId == 13 : "Expected 1920x1080 at closest fps to 59.94Hz";

        // If 1080p is absent, falls back to 1440p.
        ModeInfo[] no1080 = {active4k, new ModeInfo(11, 2560, 1440, 60.0f)};
        ModeInfo cycle1440 = DisplayModeHelper.findScalingCycleMode(no1080, active4k);
        assert cycle1440 != null && cycle1440.modeId == 11 : "Expected 1440p fallback";
    }

    private static void testIsBroken4kUiScaling() {
        // Broken Shield boot: 4K physical, 4K UI metrics, <=320dpi.
        assert DisplayModeHelper.isBroken4kUiScaling(3840, 2160, 3840, 2160, 320);
        // Healthy Shield boot: 4K physical, 1080p WindowManager UI override.
        assert !DisplayModeHelper.isBroken4kUiScaling(3840, 2160, 1920, 1080, 320);
        // Healthy Android TV 12+ native 4K UI at 640dpi.
        assert !DisplayModeHelper.isBroken4kUiScaling(3840, 2160, 3840, 2160, 640);
        // Healthy 1080p TV.
        assert !DisplayModeHelper.isBroken4kUiScaling(1920, 1080, 1920, 1080, 320);
    }

    private static void testFormatAndCapabilities() {
        ModeInfo mode = new ModeInfo(42, 2560, 1440, 120.0f);
        assert "2560x1440 @ 120.00Hz (id=42)".equals(DisplayModeHelper.formatMode(mode));
        assert "unknown".equals(DisplayModeHelper.formatMode((ModeInfo) null));
        assert DisplayModeHelper.hasHighRefreshMode(new ModeInfo[] {mode});
        assert DisplayModeHelper.has1440pMode(new ModeInfo[] {mode});
        assert !DisplayModeHelper.hasHighRefreshMode(
                new ModeInfo[] {new ModeInfo(1, 3840, 2160, 60f)});
        assert !DisplayModeHelper.has1440pMode(new ModeInfo[] {new ModeInfo(1, 1920, 1080, 120f)});
    }
}
