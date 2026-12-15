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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * W10 (ts1w-25's faxed ID and payment page, round 20261214-170208): OCR read the card's digits right but glued them to
 * the words beside them, the model read one digit wrong, and the card went to a person. With
 * {@code securedoc.detection.card-digits-agree.enabled} on, the two readers agreeing (at most one digit apart) and the
 * box's digits passing the card's check cover it with no person. Made-up values (4111… is a test number).
 */
class CardDigitsAgreeTest {

    private static final double CW = 0.0075;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final BoundingBox BOX = BoundingBox.of(0.195, 0.296, 0.300, 0.018);

    @AfterEach
    void off() {
        VisionFindings.cardDigitsAgree(false);
    }

    /** "Card" and two glued words under the box: "411111111111Expiry 1111Name". */
    private static PageText page(String first, String second) {
        String text = "Card " + first + " " + second;
        List<TextSpan> spans = new ArrayList<>();
        spans.add(new TextSpan(0, 4, 0.120, 0.300, 4 * CW, 0.012, 0.95));
        spans.add(new TextSpan(5, 5 + first.length(), 0.200, 0.300, first.length() * CW, 0.012, 0.60));
        int at = 6 + first.length();
        spans.add(new TextSpan(at, at + second.length(), 0.200 + (first.length() + 1) * CW, 0.300,
                second.length() * CW, 0.012, 0.60));
        return new PageText(1, 612, 792, text, spans, ExtractionSource.OCR, 0.7);
    }

    private static VisionFindings.Decision decide(PageText page, String model) {
        return VisionFindings.decide(EntityType.CREDIT_CARD_NUMBER, BOX, page, false, TODAY, OwnLabelRule.LastFour.OFF,
                new VisionPageResult.Item(Kind.CREDIT_CARD_NUMBER, BOX, false, model, "Card"));
    }

    private static final PageText GLUED = page("411111111111Expiry", "1111Name");

    @Test
    void offTheGluedCardGoesToAPerson() {
        VisionFindings.Decision d = decide(GLUED, "4111 1111 1111 1112");
        assertNotNull(d);
        assertNotNull(d.reason(), "held, as before");
    }

    @Test
    void onTwoReadersOneDigitApartAndTheCheckPassingCoverItWithNoPerson() {
        VisionFindings.cardDigitsAgree(true);
        VisionFindings.Decision d = decide(GLUED, "4111 1111 1111 1112");
        assertNotNull(d);
        assertNull(d.reason(), "covered with no person");
    }

    @Test
    void onTwoDigitsApartStillGoesToAPerson() {
        VisionFindings.cardDigitsAgree(true);
        VisionFindings.Decision d = decide(GLUED, "4111 1111 1111 1122");
        assertNotNull(d);
        assertNotNull(d.reason());
    }

    @Test
    void onBoxDigitsFailingTheCheckStillGoToAPerson() {
        VisionFindings.cardDigitsAgree(true);
        VisionFindings.Decision d = decide(page("411111111111Expiry", "1112Name"), "4111 1111 1111 1112");
        assertNotNull(d);
        assertNotNull(d.reason());
    }
}
