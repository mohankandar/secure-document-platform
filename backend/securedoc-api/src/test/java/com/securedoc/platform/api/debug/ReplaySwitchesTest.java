package com.securedoc.platform.api.debug;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The replay runs the search with the app's switches: every switch the app's search reads (its rules' setters and the
 * search's own settings in AssistantConfig) is in {@link ReplaySwitches}, so a new switch can't run off in replays only.
 */
class ReplaySwitchesTest {

    private static final Pattern SETTING = Pattern.compile("DetectionSettings\\.([A-Z_]+)_VALUE\\b");

    private static Set<String> read(String file) throws IOException {
        Path backend = Path.of("").toAbsolutePath().getParent();
        Set<String> names = new TreeSet<>();
        try (var files = Files.walk(backend)) {
            for (Path p : files.filter(f -> f.getFileName().toString().equals(file))
                    .filter(f -> f.toString().replace('\\', '/').contains("/src/main/java/")).toList()) {
                Matcher m = SETTING.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (m.find()) names.add(m.group(1));
            }
        }
        assertFalse(names.isEmpty(), file + " was not found or names no switch");
        return names;
    }

    @Test
    void everySwitchTheAppsSearchReadsIsSetInTheReplay() throws IOException {
        Set<String> app = new TreeSet<>(read("LocalRuleBasedDetectionAdapter.java"));
        app.addAll(searchSwitches());
        Set<String> missing = new TreeSet<>(app);
        missing.removeAll(ReplaySwitches.FIND.keySet());
        missing.removeAll(ReplaySwitches.SET_BY_THE_TOOL);
        assertEquals(Set.of(), missing, "switches the app's search reads that the replay leaves off");
    }

    /** The switches AssistantConfig gives the search (the parameters of its search's bean). */
    private static Set<String> searchSwitches() throws IOException {
        Path backend = Path.of("").toAbsolutePath().getParent();
        Path config = backend.resolve(
                "securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java");
        String text = Files.readString(config, StandardCharsets.UTF_8);
        int start = text.indexOf("new SensitiveDataDetectionService(");
        assertTrue(start > 0, "the search's bean in AssistantConfig");
        int from = text.lastIndexOf("@Bean", start);
        Set<String> names = new TreeSet<>();
        Matcher m = SETTING.matcher(text.substring(from, start));
        while (m.find()) names.add(m.group(1));
        assertFalse(names.isEmpty());
        return names;
    }

    @Test
    void eachSwitchIsAtTheAppsDefaultUnlessNamed() {
        Map<String, Boolean> named = ReplaySwitches.overrides("stray-mark=off, CARD_DIGITS_AGREE=on");
        assertEquals(Map.of("STRAY_MARK", false, "CARD_DIGITS_AGREE", true), named);
        assertTrue(ReplaySwitches.defaultOf("STRAY_MARK"), "on in the app");
        assertTrue(ReplaySwitches.defaultOf("ABOVE_CAPTION_ONLY"), "on in the app");
        assertFalse(ReplaySwitches.defaultOf("CARD_DIGITS_AGREE"), "off in the app");
        for (String name : ReplaySwitches.FIND.keySet()) ReplaySwitches.defaultOf(name);
    }

    @Test
    void aNameThatIsNoSwitchStopsTheReplay() {
        assertThrows(IllegalArgumentException.class, () -> ReplaySwitches.overrides("STRAY_MARKS=on"));
        assertThrows(IllegalArgumentException.class, () -> ReplaySwitches.overrides("STRAY_MARK=yes"));
    }
}
