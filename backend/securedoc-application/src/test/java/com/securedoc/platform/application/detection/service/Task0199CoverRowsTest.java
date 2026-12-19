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
import com.securedoc.platform.domain.vision.VisionPageResult.Item;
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
 * Task 0199 (design chat 4 Dec 04:24; benchmark v6b-29, the only over-redaction before review): on a skewed W-2 OCR read
 * the SSN only as "aa"; the vision model read it under its label and 0184's lift covered it at its widened box, whose
 * bottom margin reached the top of the EIN on the next row (off: must-not). Word places from the replay (synthetic values).
 */
class Task0199CoverRowsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    /** The model's box for the SSN, as it gave it. */
    private static final BoundingBox MODEL = BoundingBox.of(0.1, 0.167, 0.5, 0.025);
    private static final double EIN_TOP = 0.1916;

    private record W(String text, double left, double top, double width, double height, double confidence) {
    }

    private static PageText page(String einRow) {
        List<W> words = List.of(
                new W("a", 0.0994, 0.1917, 0.0087, 0.0069, 0.96),
                new W("Employee's", 0.1158, 0.1857, 0.0808, 0.0141, 0.66),
                new W("social", 0.2053, 0.1834, 0.0477, 0.0108, 0.97),
                new W("security", 0.2612, 0.1804, 0.0643, 0.0129, 0.96),
                new W("number", 0.3342, 0.178, 0.0471, 0.0103, 0.96),
                new W("aa", 0.4468, 0.1637, 0.1241, 0.0382, 0.40),
                new W("b", 0.1012, 0.2104, 0.0076, 0.0087, 0.93),
                new W("Employer", 0.1171, 0.2074, 0.0643, 0.0134, 0.97),
                new W("identification", 0.1901, 0.2019, 0.1125, 0.0135, 0.96),
                new W("number", 0.3108, 0.1996, 0.0483, 0.0109, 0.96),
                new W("(EIN)", 0.3691, 0.1976, 0.0372, 0.0123, 0.97),
                new W(einRow, 0.4834, EIN_TOP, 0.0794, 0.0112, 0.89));
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (W w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), w.confidence()));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static double bottom(BoundingBox b) {
        return b.top() + b.height();
    }

    @Test
    void theMarginStopsAtTheNextRowsNumber() {
        BoundingBox cover = VisionFindings.widenedOffOtherRows(MODEL, page("88-1340917"), "254-35-8206");
        assertEquals(bottom(MODEL), bottom(cover), 1e-9, "the bottom stays at the model's own box, not 0.196");
        assertEquals(MODEL.top() - 0.004, cover.top(), 1e-9, "no number above: the margin stays");
    }

    @Test
    void v6b29TheCoveredSsnNoLongerReachesTheEin() {
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION,
                List.of(new Item(Kind.SSN, MODEL, false, "254-35-8206", "a Employee's social security number")), false),
                policy(), page("88-1340917"), false, TODAY);
        // M1 batch 5: the box is on label words only and its digits stand nowhere on the page, so with
        // box-on-letters-to-person on (the default) the page also gets its own page check, BOX_ON_LETTERS.
        assertEquals(VisionFindings.boxOnLettersToPerson() ? 2 : 1, found.size(), found::toString);
        assertEquals(VisionFindings.boxOnLettersToPerson(), found.stream().anyMatch(c -> c.type() == EntityType.UNREAD_PAGE
                && VisionFindings.BOX_ON_LETTERS.equals(c.placement().reason())), found::toString);
        Candidate ssn = found.get(0);
        assertEquals(EntityType.SSN, ssn.type());
        assertEquals("CHARACTERS_UNSURE", ssn.placement().reason(), "OCR read no value in the box: a person, never the model's word alone");
        BoundingBox box = ssn.location().boundingBox();
        assertTrue(bottom(box) <= bottom(MODEL) + 1e-9, "was 0.196; the EIN starts at 0.1916: " + bottom(box));
        assertTrue(box.top() <= MODEL.top() && box.left() <= MODEL.left(), "the model's own box is kept");
    }

    @Test
    void theModelsOwnCharactersOnTheNextRowAreNeverCut() {
        // The value itself on the next row (the box a row off): the margin reaches it as before.
        BoundingBox cover = VisionFindings.widenedOffOtherRows(MODEL, page("254-35-8206"), "254-35-8206");
        assertEquals(bottom(MODEL) + 0.004, bottom(cover), 1e-9);
    }

    @Test
    void aWordOnTheModelsOwnRowsIsNeverCutAndWordsWithoutDigitsDontCount() {
        // "aa" (the SSN as OCR read it) lies across the box's rows; label words have no digit: nothing stops the margin
        // but the EIN; without the page's words the margin is as before.
        BoundingBox cover = VisionFindings.widenedOffOtherRows(MODEL, page("Bluewater"), "254-35-8206");
        assertEquals(bottom(MODEL) + 0.004, bottom(cover), 1e-9);
        BoundingBox none = VisionFindings.widenedOffOtherRows(MODEL, null, "254-35-8206");
        assertEquals(bottom(MODEL) + 0.004, bottom(none), 1e-9);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.DRIVERS_LICENSE_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }
}
