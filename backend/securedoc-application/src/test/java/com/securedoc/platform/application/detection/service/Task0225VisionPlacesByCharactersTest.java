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
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0225 (design chat 5 Dec 11:05, fail closed), in detection: an item boxed rows away from its own characters is
 * placed on them; characters found nowhere, with no value in the box, are a page check, never dropped. Made-up values.
 */
class Task0225VisionPlacesByCharactersTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    /** The model's box, on the signature row below the SSN (no digit there). */
    private static final BoundingBox ROWS_AWAY = BoundingBox.of(0.100, 0.255, 0.14, 0.022);

    @Test
    void anItemBoxedRowsAwayIsDecidedOnItsOwnCharacters() {
        List<Candidate> found = vision(new VisionPageResult.Item(Kind.SSN, ROWS_AWAY, false, "219-09-9999",
                "Social Security Number"));
        assertEquals(1, found.size(), found.toString());
        assertEquals(EntityType.SSN, found.get(0).type());
        BoundingBox at = found.get(0).location().boundingBox();
        assertTrue(at.top() < 0.21 && at.left() > 0.30, "on the SSN's row and place: " + at);
    }

    @Test
    void charactersFoundNowhereAreNeverDropped() {
        List<Candidate> found = vision(new VisionPageResult.Item(Kind.SSN, ROWS_AWAY, false, "321-54-9876",
                "Social Security Number"));
        // Held either way: at its box for a person, or, where the box's words decide no value, a page check.
        assertTrue(found.stream().anyMatch(c -> c.placement().reason() != null), "never dropped: " + found);
    }

    @Test
    void aBoxOnAnotherReadableValueHoldsThePage() {
        // Design chat 12:20: characters nowhere, the box on another number (no shared run of 3): the box is not trusted,
        // the page is held (one page check, its cause named) whatever the box's own words make of it.
        PageText page = new Page().word("Social", 0.100, 0.200, 0.9).word("Security", 0.150, 0.200, 0.9)
                .word("Number", 0.220, 0.200, 0.9).word("Account", 0.100, 0.260, 0.9).word("4417", 0.170, 0.260, 0.9)
                .build();
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(
                Kind.SSN, BoundingBox.of(0.165, 0.255, 0.04, 0.022), false, "321-54-9876", "Social Security Number")),
                false), policy(), page, false, TODAY);
        assertTrue(found.stream().anyMatch(c -> c.type() == EntityType.UNREAD_PAGE), "the page is held: " + found);
    }

    @Test
    void aCellOcrReadAsSignsIsNoOtherValue() {
        // The box's words hold no digit (OCR read the value as "="): no other value there, so the box is trusted and
        // today's rules decide (0195 c4): no extra page check.
        PageText page = new Page().word("Social", 0.100, 0.200, 0.9).word("Security", 0.150, 0.200, 0.9)
                .word("Number", 0.220, 0.200, 0.9).word("=", 0.320, 0.200, 0.9).build();
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(
                Kind.SSN, BoundingBox.of(0.318, 0.196, 0.08, 0.02), false, "321-54-9876", "Social Security Number")),
                false), policy(), page, false, TODAY);
        assertTrue(found.stream().noneMatch(c -> c.type() == EntityType.UNREAD_PAGE), "no page check: " + found);
    }

    private static List<Candidate> vision(VisionPageResult.Item item) {
        PageText page = new Page().word("Social", 0.100, 0.200, 0.9).word("Security", 0.150, 0.200, 0.9)
                .word("Number", 0.220, 0.200, 0.9).word("219-09-9999", 0.320, 0.200, 0.9)
                .word("Applicant", 0.100, 0.260, 0.9).word("signature", 0.170, 0.260, 0.9).build();
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy(), page, false, TODAY);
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
