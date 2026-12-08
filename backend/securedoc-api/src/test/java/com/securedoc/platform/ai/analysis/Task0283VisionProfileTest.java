package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.api.config.ApplicationServiceConfigVisionProfileAccess;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0283 (owner 22:06): one profile per vision model, selected by {@code securedoc.ai.vision.model}. */
class Task0283VisionProfileTest {

    private static final String[] TYPES = {"SSN", "DATE_OF_BIRTH", "CREDIT_CARD_NUMBER", "CREDIT_SCORE", "BANK_ACCOUNT",
            "ROUTING_NUMBER", "GOVERNMENT_ID", "FACE_PHOTO", "CVV"};

    @Test
    @DisplayName("the first profile is today's way of asking, unchanged, and qualified")
    void theFirstProfileIsTodays() {
        VisionProfile first = VisionProfile.named(VisionProfile.names().get(0));
        assertEquals(VisionModelAdapter.PROMPT_VERSION, first.findPrompt());
        assertEquals(VisionModelAdapter.SECOND_CHECK_VERSION, first.secondCheckPrompt());
        assertEquals(0, first.maxImageSide(), "the page as rendered");
        assertFalse(first.shapedFirst(), "the shape only on a second asking");
        assertEquals(VisionProfile.AS_SET, first.reasoningEffort(), "the install's reasoning setting");
        assertTrue(first.qualified(), first.qualification());
        assertEquals(VisionProfile.BOX, first.placement(), "task 0283b: today's profile places by the box");
        assertFalse(first.placesByCharacters());
    }

    @Test
    @DisplayName("task 0283b: placement is box or characters; Gemma 4's profile places by characters, the others by box")
    void placementPerProfile() {
        assertTrue(VisionProfile.named("gemma-4").placesByCharacters());
        assertEquals(3, VisionProfile.named("gemma-4").version(), "a changed profile gets a new version");
        assertEquals("second-check-vision-gemma-v2", VisionProfile.named("gemma-4").secondCheckPrompt());
        assertTrue(VisionModelAdapter.prompt("second-check-vision-gemma-v2").contains("black bar"), "(a): never a covered value");
        assertFalse(VisionProfile.named("granite-vision-4.1").placesByCharacters());
        for (String name : VisionProfile.names()) {
            String placement = VisionProfile.named(name).placement();
            assertTrue(placement.equals(VisionProfile.BOX) || placement.equals(VisionProfile.CHARACTERS), name);
        }
        Properties p = complete("x");
        p.setProperty("placement", "characters");
        assertTrue(VisionProfile.parse("x", p).placesByCharacters());
    }

    @Test
    @DisplayName("the model name selects its own profile (case and tag ignored); none of its own: the first, said so")
    void theModelSelectsItsProfile() {
        assertEquals("granite-vision-4.1", VisionProfile.forModel("Granite-Vision-4.1:4b-q8").profile().name());
        assertTrue(VisionProfile.forModel("granite-vision-4.1:4b-q8").own());
        assertEquals("gemma-4", VisionProfile.forModel("gemma4:12b-it-qat").profile().name());
        assertEquals("ministral-3/v2/not-qualified", VisionProfile.forModel("ministral-3:14b").word());
        assertEquals("vision-prompt-ministral-v2", VisionProfile.named("ministral-3").findPrompt());
        assertTrue(VisionModelAdapter.prompt("vision-prompt-ministral-v2").contains("never any other"),
                "v2 (design chat 16:30): only our type names");
        assertFalse(VisionProfile.named("ministral-3").placesByCharacters(), "screened first as today: by the box");
        assertEquals("qwen3-vl/v1/qualified", VisionProfile.forModel("qwen3-vl:8b").word());
        for (String other : new String[]{null, "", "some-vision:7b", "granite3.2-vision"}) {
            VisionProfile.Selected s = VisionProfile.forModel(other);
            assertFalse(s.own(), String.valueOf(other));
            assertSame(VisionProfile.named(VisionProfile.names().get(0)), s.profile());
            assertTrue(s.word().endsWith("/not-own"), s.word());
        }
        assertSame(VisionProfile.forModel("granite-vision-4.1:x").profile(),
                ApplicationServiceConfigVisionProfileAccess.visionProfile("granite-vision-4.1:x"));
    }

    @Test
    @DisplayName("every profile's prompts are its own, load, and ask the same item types in the same answer form")
    void everyProfileAsksTheSameItems() {
        Set<String> prompts = new HashSet<>();
        for (String name : VisionProfile.names()) {
            VisionProfile p = VisionProfile.named(name);
            assertTrue(p.version() >= 1 && !p.models().isEmpty() && !p.qualification().isBlank(), name);
            for (String version : new String[]{p.findPrompt(), p.secondCheckPrompt()}) {
                assertTrue(prompts.add(version), version + ": no prompt is shared by two profiles");
                String text = VisionModelAdapter.prompt(version);
                for (String type : TYPES) assertTrue(text.contains(type), name + " " + version + " lacks " + type);
                assertFalse(text.contains("{COORDINATES}"), version);
                assertTrue(text.contains("0 to 1000 scale"), version + ": the boxes' scale");
                assertTrue(text.contains("\"items\""), version + ": the answer form");
                assertTrue(text.contains("\"text\"") && text.contains("\"label\""), version + ": characters and label");
            }
        }
    }

    @Test
    @DisplayName("an incomplete or wrong profile file is refused (the start stops)")
    void anIncompleteProfileIsRefused() {
        Properties good = complete("x");
        assertEquals("x", VisionProfile.parse("x", good).name());
        for (String key : List.of("name", "version", "models", "find-prompt", "second-check-prompt", "max-image-side",
                "shaped-first", "reasoning-effort", "chat-template", "weights", "placement", "qualified", "qualification")) {
            Properties p = complete("x");
            p.remove(key);
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> VisionProfile.parse("x", p));
            assertTrue(e.getMessage().contains(key), e.getMessage());
        }
        for (String[] bad : new String[][]{{"name", "y"}, {"version", "0"}, {"max-image-side", "-1"},
                {"qualified", "maybe"}, {"shaped-first", "yes"}, {"models", " , "}, {"placement", "words"}}) {
            Properties p = complete("x");
            p.setProperty(bad[0], bad[1]);
            assertThrows(IllegalStateException.class, () -> VisionProfile.parse("x", p), bad[0]);
        }
        assertThrows(IllegalStateException.class, () -> VisionProfile.named("some-model"));
    }

    private static Properties complete(String name) {
        Properties p = new Properties();
        p.setProperty("name", name);
        p.setProperty("version", "1");
        p.setProperty("models", "x-model");
        p.setProperty("find-prompt", "a");
        p.setProperty("second-check-prompt", "b");
        p.setProperty("max-image-side", "0");
        p.setProperty("shaped-first", "false");
        p.setProperty("reasoning-effort", "as-set");
        p.setProperty("chat-template", "server");
        p.setProperty("weights", "as published");
        p.setProperty("placement", "box");
        p.setProperty("qualified", "no");
        p.setProperty("qualification", "not yet");
        return p;
    }
}
