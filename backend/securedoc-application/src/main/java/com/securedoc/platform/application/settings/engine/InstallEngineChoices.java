package com.securedoc.platform.application.settings.engine;

import com.securedoc.platform.application.settings.DetectionSettings;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Task 0351 (design note (e)): the first engine profile, read once from the install's settings at the first start after
 * the upgrade, so nothing changes on the day of the upgrade. After that the profile decides; the two switches read here
 * ({@code securedoc.detection.clerk.enabled}, {@code securedoc.test.final-check-vision.enabled}) are deleted in the cleanup
 * round. Pure: the caller gives the settings.
 */
public final class InstallEngineChoices {

    /** The clerk's switch (task 0336), read only to write the first profile. */
    public static final String CLERK_SWITCH = "securedoc.detection.clerk.enabled";

    private InstallEngineChoices() {
    }

    /** The choices as the install runs today; {@code setting} gives a setting's value, or null when it is not set. */
    public static Map<EngineChoice, String> of(Function<String, String> setting) {
        Map<EngineChoice, String> out = new EnumMap<>(EngineChoice.class);
        out.put(EngineChoice.SCAN_READER, EngineChoice.DOCTR);
        out.put(EngineChoice.SIDEWAYS_READER, EngineChoice.TESSERACT);
        out.put(EngineChoice.PICTURE_AI_MODEL, text(setting.apply("securedoc.ai.vision.model")));
        out.put(EngineChoice.TEXT_AI_MODEL, text(setting.apply("securedoc.ai.model")));
        String regions = text(setting.apply(DetectionSettings.CONTEXT_REGIONS)).toLowerCase(Locale.ROOT);
        out.put(EngineChoice.DOCLING, regions.equals("docling") ? EngineChoice.ON : EngineChoice.OFF);
        out.put(EngineChoice.CLERK, isTrue(setting.apply(CLERK_SWITCH)) ? EngineChoice.ON : EngineChoice.OFF);
        // Task 0338: the manager's picture re-read is off only where the test setting says so (honoured only under a
        // licence for tests, as today); otherwise the full read, the product's default.
        String finalCheckVision = setting.apply(DetectionSettings.FINAL_CHECK_VISION);
        out.put(EngineChoice.MANAGER_REREAD, finalCheckVision != null && !isTrue(finalCheckVision)
                ? EngineChoice.OFF : EngineChoice.FULL_READ);
        return out;
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static boolean isTrue(String value) {
        return value != null && value.strip().equalsIgnoreCase("true");
    }
}
