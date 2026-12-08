package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0283b (P1, owner 8 Dec 08:24): a profile with {@code placement=characters} places a vision item with characters on
 * every place they stand and never uses its box; {@code box} (every model before) is unchanged. Each case in both
 * positions. Made-up values.
 */
class Task0283bPlaceByCharactersTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-gemma-v1", "d".repeat(64));
    /** The model's box, on the signature row below the first SSN (no digit there). */
    private static final BoundingBox ROWS_AWAY = BoundingBox.of(0.100, 0.255, 0.14, 0.022);

    /** The same SSN printed twice, each under its own label. */
    private static PageText twice() {
        return new Page().word("Social", 0.100, 0.200, 0.9).word("Security", 0.150, 0.200, 0.9)
                .word("Number", 0.220, 0.200, 0.9).word("219-09-9999", 0.320, 0.200, 0.9)
                .word("Applicant", 0.100, 0.260, 0.9).word("signature", 0.170, 0.260, 0.9)
                .word("Social", 0.100, 0.500, 0.9).word("Security", 0.150, 0.500, 0.9)
                .word("Number", 0.220, 0.500, 0.9).word("219-09-9999", 0.320, 0.500, 0.9).build();
    }

    @Test
    @DisplayName("characters: every place of the value is covered; box: only the row nearest the box")
    void everyPlaceOfTheValue() {
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.SSN, ROWS_AWAY, false, "219-09-9999",
                "Social Security Number");
        List<Candidate> box = of(twice(), item, false);
        assertEquals(1, box.size(), box.toString());
        assertTrue(top(box.get(0)) < 0.25, "box: the row nearest the box " + box);

        List<Candidate> characters = of(twice(), item, true);
        assertEquals(2, characters.size(), characters.toString());
        assertTrue(characters.stream().allMatch(c -> c.type() == EntityType.SSN && c.placement().reason() == null),
                "both covered: " + characters);
        assertTrue(characters.stream().anyMatch(c -> top(c) < 0.25) && characters.stream().anyMatch(c -> top(c) > 0.45),
                "both rows: " + characters);
    }

    @Test
    @DisplayName("characters: a box far from the value is never used; the value is still placed on its characters")
    void theBoxIsNeverUsed() {
        VisionPageResult.Item farAway = new VisionPageResult.Item(Kind.SSN, BoundingBox.of(0.700, 0.900, 0.1, 0.02),
                false, "219-09-9999", "Social Security Number");
        List<Candidate> found = of(twice(), farAway, true);
        assertEquals(2, found.size(), found.toString());
        assertTrue(found.stream().allMatch(c -> c.location().boundingBox().left() > 0.30
                && c.location().boundingBox().left() < 0.40), "on the characters: " + found);
    }

    @Test
    @DisplayName("characters nowhere: characters holds the page and offers the box to a person; box as before")
    void charactersNowhere() {
        // OCR read the value's cell as "=": no digit in the box, so today's trusted box decides (no page check).
        PageText page = new Page().word("Social", 0.100, 0.200, 0.9).word("Security", 0.150, 0.200, 0.9)
                .word("Number", 0.220, 0.200, 0.9).word("=", 0.320, 0.200, 0.9).build();
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.SSN, BoundingBox.of(0.318, 0.196, 0.08, 0.02),
                false, "321-54-9876", "Social Security Number");
        assertTrue(of(page, item, false).stream().noneMatch(c -> c.type() == EntityType.UNREAD_PAGE), "box: as before");
        List<Candidate> characters = of(page, item, true);
        assertTrue(characters.stream().anyMatch(c -> c.type() == EntityType.UNREAD_PAGE), "characters: held " + characters);
        // Design chat 11:52 (b): the model's box is offered to the person, unsure; never covered without a person.
        assertTrue(characters.stream().anyMatch(c -> c.type() == EntityType.SSN), "offered at the box: " + characters);
        assertTrue(characters.stream().filter(c -> c.type() == EntityType.SSN)
                .allMatch(c -> c.placement().reason() != null), "for a person (its own reason, else CHARACTERS_UNSURE): "
                + characters);
    }

    @Test
    @DisplayName("(b) unsure: a value that would be covered without a person goes to one (CHARACTERS_UNSURE)")
    void unsureGoesToAPerson() {
        Candidate auto = of(twice(), new VisionPageResult.Item(Kind.SSN, ROWS_AWAY, false, "219-09-9999",
                "Social Security Number"), true).get(0);
        assertEquals(null, auto.placement().reason(), "covered without a person");
        assertEquals("CHARACTERS_UNSURE", VisionFindings.unsure(auto).placement().reason());
        assertEquals(auto.location(), VisionFindings.unsure(auto).location(), "at the same place");
    }

    @Test
    @DisplayName("an item without characters keeps the box rules in both positions")
    void withoutCharactersTheBoxRules() {
        for (String text : new String[]{null, "XXX-XX-XXXX", "12"}) {
            VisionPageResult.Item item = new VisionPageResult.Item(Kind.SSN, BoundingBox.of(0.318, 0.196, 0.08, 0.02),
                    false, text, "Social Security Number");
            assertFalse(VisionFindings.hasOwnCharacters(item), String.valueOf(text));
            assertEquals(of(twice(), item, false).toString(), of(twice(), item, true).toString(), String.valueOf(text));
        }
        VisionPageResult.Item checkLine = new VisionPageResult.Item(Kind.ROUTING_NUMBER, ROWS_AWAY, true, "021000021",
                null);
        assertFalse(VisionFindings.hasOwnCharacters(checkLine), "a check line's place is the line's shape");
    }

    @Test
    @DisplayName("characters found nowhere: both positions hold the page the same way")
    void nowhereBothHold() {
        VisionPageResult.Item card = new VisionPageResult.Item(Kind.CREDIT_CARD_NUMBER, ROWS_AWAY, false,
                "4111 1111 1111 1111", "Card");
        // Its characters stand nowhere on the page: both positions send the page to a person, the same way.
        assertEquals(of(twice(), card, false).stream().map(c -> c.type() + " " + c.placement().reason()).toList(),
                of(twice(), card, true).stream().map(c -> c.type() + " " + c.placement().reason()).toList());
    }

    @Test
    @DisplayName("the comparing form: case, look-alikes and marks folded; one character off is not the same")
    void equalCharacters() {
        assertTrue(VisionFindings.equalCharacters("219-09-9999", "219 09 9999"));
        assertTrue(VisionFindings.equalCharacters("D123-456", "dl23456"));
        assertFalse(VisionFindings.equalCharacters("219-09-9999", "219-09-9998"));
        assertFalse(VisionFindings.equalCharacters("219-09-9999", "219-09-99999"));
        assertFalse(VisionFindings.equalCharacters("12", "12"), "too few to compare");
        assertFalse(VisionFindings.equalCharacters(null, "219099999"));
    }

    private static double top(Candidate c) {
        return c.location().boundingBox().top();
    }

    private static List<Candidate> of(PageText page, VisionPageResult.Item item, boolean byCharacters) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy(), page, false, TODAY,
                byCharacters);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }

    /** A read page built word by word: text, left, top, confidence. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, 0.0075 * word.length(), 0.012, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
