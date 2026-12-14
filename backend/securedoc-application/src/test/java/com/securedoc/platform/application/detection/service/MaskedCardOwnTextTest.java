package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * W10 (ts1w-48's WV disclosure, round 20261214-162642): the model read the already-masked card, but its box landed on a
 * date and a code; judged by those words, the item went to a person (SHAPE_NOT_VALID). With
 * {@code securedoc.detection.masked-card-own-text.enabled} on, it is the masked card: nothing to cover. Made-up values.
 */
class MaskedCardOwnTextTest {

    private static final double CW = 0.0075;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final BoundingBox BOX = BoundingBox.of(0.195, 0.296, 0.200, 0.018);
    private static final String MASKED = "XXXX-XXXX-XXXX-4471";

    @AfterEach
    void off() {
        VisionFindings.maskedCardOwnText(false);
    }

    /** "Card" then one word under the box. */
    private static PageText page(String inBox) {
        return new PageText(1, 612, 792, "Card " + inBox, List.of(
                new TextSpan(0, 4, 0.120, 0.300, 4 * CW, 0.012, 0.95),
                new TextSpan(5, 5 + inBox.length(), 0.200, 0.300, inBox.length() * CW, 0.012, 0.95)),
                ExtractionSource.OCR, 0.9);
    }

    private static VisionFindings.Decision decide(PageText page) {
        return VisionFindings.decide(EntityType.CREDIT_CARD_NUMBER, BOX, page, false, TODAY, OwnLabelRule.LastFour.OFF,
                new VisionPageResult.Item(Kind.CREDIT_CARD_NUMBER, BOX, false, MASKED, "Card"));
    }

    @Test
    void offTheWordsInTheBoxSendItToAPerson() {
        VisionFindings.Decision d = decide(page("07/14/2026.auth552019"));
        assertNotNull(d, "held as before");
        assertEquals("SHAPE_NOT_VALID", d.reason());
    }

    @Test
    void onAMaskedCardOverOtherWordsIsDropped() {
        VisionFindings.maskedCardOwnText(true);
        assertNull(decide(page("07/14/2026.auth552019")), "the masked card: nothing to cover");
    }

    @Test
    void onAValidCardInTheBoxIsStillCovered() {
        VisionFindings.maskedCardOwnText(true);
        VisionFindings.Decision d = decide(page("4111-1111-1111-1111"));
        assertNotNull(d, "a real card under the box keeps its cover");
    }

    @Test
    void onACardLengthRunFailingItsCheckStaysHeld() {
        VisionFindings.maskedCardOwnText(true);
        VisionFindings.Decision d = decide(page("4111-1111-1111-1112"));
        assertNotNull(d, "a card with one digit misread is never dropped");
    }
}
