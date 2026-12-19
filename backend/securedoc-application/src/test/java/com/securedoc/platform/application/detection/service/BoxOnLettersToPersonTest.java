package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The vision model read a value with digits, the page's words hold those digits nowhere, and its box holds letters only:
 * the box is on a label or on words OCR read as letters, not on the value as read. The box stays, and the whole page
 * goes to a person as well. A box on signs (a value OCR read as "=") stays as before. Made-up page and values.
 */
class BoxOnLettersToPersonTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));

    @BeforeEach
    void startOff() {
        VisionFindings.boxOnLettersToPerson(false);
    }

    @AfterEach
    void backToDefault() {
        VisionFindings.boxOnLettersToPerson(Boolean.parseBoolean(DetectionSettings.BOX_ON_LETTERS_TO_PERSON_DEFAULT));
    }

    /**
     * A loan form's row: the score's label, which OCR read as two stray letters, and one digit of the score just right of
     * it. The model's box stands on the two letters.
     */
    private static PageText page(String first, String second) {
        return new Page().word("Applicant", 0.100, 0.150, 0.9).word("name", 0.170, 0.150, 0.9)
                .word(first, 0.100, 0.200, 0.4).word(second, 0.130, 0.200, 0.4).word("7", 0.200, 0.200, 0.4)
                .word("Monthly", 0.100, 0.240, 0.9).word("income", 0.160, 0.240, 0.9).build();
    }

    private static final BoundingBox ON_THE_LABEL = BoundingBox.of(0.098, 0.196, 0.045, 0.02);

    private static List<Candidate> read(PageText page, BoundingBox box) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(Kind.CREDIT_SCORE,
                box, false, "742", "Credit score (current)")), false), policy(), page, false, TODAY);
    }

    private static boolean pageCheck(List<Candidate> found) {
        return found.stream().anyMatch(c -> c.type() == EntityType.UNREAD_PAGE);
    }

    private static boolean pageCheckFor(List<Candidate> found, String cause) {
        return found.stream().anyMatch(c -> c.type() == EntityType.UNREAD_PAGE && cause.equals(c.placement().reason()));
    }

    @Test
    void aBoxOnLettersOnlySendsThePageToAPerson() {
        VisionFindings.boxOnLettersToPerson(true);
        List<Candidate> found = read(page("C", "H"), ON_THE_LABEL);
        assertTrue(pageCheckFor(found, VisionFindings.BOX_ON_LETTERS), "the page goes to a person, for its own cause: " + found);
        assertTrue(found.stream().filter(c -> c.type() == EntityType.UNREAD_PAGE).count() == 1, "one page check: " + found);
    }

    @Test
    void switchedOffABoxOnLettersOnlyGetsNoPageCheckAsBefore() {
        List<Candidate> found = read(page("C", "H"), ON_THE_LABEL);
        assertTrue(!pageCheck(found), "as before: " + found);
        assertTrue(found.size() == 1 && found.get(0).placement().reason() != null, "held on its box, as before: " + found);
    }

    @Test
    void aBoxOnSignsStaysAsBefore() {
        VisionFindings.boxOnLettersToPerson(true);
        List<Candidate> found = read(page("=", "="), ON_THE_LABEL);
        assertTrue(!pageCheck(found), "a value OCR read as signs: no page check: " + found);
    }

    @Test
    void aBoxOnTheValueAsReadStaysAsBefore() {
        VisionFindings.boxOnLettersToPerson(true);
        List<Candidate> found = read(page("74", "2"), ON_THE_LABEL);
        assertTrue(!pageCheck(found), "the model's digits stand on the page: no page check: " + found);
        assertTrue(!found.isEmpty(), "the value is found: " + found);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.CREDIT_SCORE),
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
