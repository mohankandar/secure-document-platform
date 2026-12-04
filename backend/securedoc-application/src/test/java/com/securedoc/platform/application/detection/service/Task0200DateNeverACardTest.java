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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0200 (design chat 4 Dec 04:24; LV-280 (3), v6d-09's card authorisation): a date is never a card number, and a
 * date under its own rule-out label (EXP, ISS, DD: the page's or the model's label words) is no number of another kind,
 * whatever the reason code: in detection and in the final check. A card number beside "Exp." is still a card number.
 * Made-up values.
 */
class Task0200DateNeverACardTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    private static final BoundingBox EXP_BOX = BoundingBox.of(0.630, 0.197, 0.045, 0.013);
    private static final BoundingBox CARD_BOX = BoundingBox.of(0.246, 0.197, 0.146, 0.013);

    /** v6d-09's card form: "Card Number" with the number, "Exp." with the card's month and year. */
    private static PageText cardForm(String expiry) {
        return new Page()
                .row(0.173, "Card", 0.540, "Type", 0.565, "Discover", 0.630)
                .row(0.199, "Card", 0.150, "Number", 0.175, "6011", 0.246, "0009", 0.285, "9013", 0.324, "9424", 0.363,
                        "Exp.", 0.590, expiry, 0.632)
                .build();
    }

    @Test
    void theCardsExpiryIsNoCardNumberOnTheFinalCheck() {
        assertNull(VisionFindings.decideModelBox(EntityType.CREDIT_CARD_NUMBER, EXP_BOX, cardForm("08/29"), false, TODAY,
                false, item(Kind.CREDIT_CARD_NUMBER, EXP_BOX, "08/29", "Exp.")), "month and year under Exp.: no hit");
        assertNull(VisionFindings.decideModelBox(EntityType.CREDIT_CARD_NUMBER, EXP_BOX, cardForm("08/2029"), false,
                TODAY, false, item(Kind.CREDIT_CARD_NUMBER, EXP_BOX, "08/2029", null)), "without the model's words too");
    }

    @Test
    void theCardsExpiryIsNoCardNumberInDetection() {
        assertTrue(vision(cardForm("08/29"), item(Kind.CREDIT_CARD_NUMBER, EXP_BOX, "08/29", "Exp.")).isEmpty());
    }

    @Test
    void aDateIsNeverACardNumberWhateverItsLabel() {
        PageText page = new Page().row(0.199, "Card", 0.150, "Number:", 0.175, "11/20/2024", 0.246).build();
        BoundingBox box = BoundingBox.of(0.246, 0.197, 0.080, 0.013);
        assertNull(VisionFindings.decideModelBox(EntityType.CREDIT_CARD_NUMBER, box, page, false, TODAY, false,
                item(Kind.CREDIT_CARD_NUMBER, box, "11/20/2024", "Card Number")), "a date under a card's own label: no card");
    }

    @Test
    void aDateUnderTheModelsRuleOutLabelIsNoLicenceWhateverTheReason() {
        // The page shows a licence label left of the box (its own label), but the model reads the box as the issue date.
        PageText page = new Page().row(0.305, "DL", 0.290, "11/20/2024", 0.360).build();
        BoundingBox box = BoundingBox.of(0.356, 0.301, 0.090, 0.020);
        assertTrue(vision(page, item(Kind.GOVERNMENT_ID, box, "11/20/2024", "4a ISS")).isEmpty(),
                "a date under the model's ISS: no licence");
    }

    @Test
    void theCardNumberBesideExpIsStillACardNumber() {
        Candidate card = vision(cardForm("08/29"),
                item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "6011000990139424", "Card Number")).get(0);
        assertNull(card.placement().reason(), "covered under its own label");
        assertNotNull(VisionFindings.decideModelBox(EntityType.CREDIT_CARD_NUMBER, CARD_BOX, cardForm("08/29"), false,
                TODAY, false, item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "6011000990139424", "Card Number")),
                "the final check still holds a readable card number");
    }

    @Test
    void aDateOfBirthIsLeftToItsOwnRules() {
        PageText page = new Page().row(0.305, "DOB", 0.290, "08/10/1997", 0.360).build();
        BoundingBox box = BoundingBox.of(0.356, 0.301, 0.090, 0.020);
        List<Candidate> dob = vision(page, item(Kind.DATE_OF_BIRTH, box, "08/10/1997", "3 DOB"));
        assertEquals(1, dob.size());
        assertNull(dob.get(0).placement().reason(), "covered as before");
    }

    @Test
    void theExpiryTheFinishedPageReadsAsLettersIsNoCardWhenTheModelReadADateUnderExp() {
        // (b), v6d-09 (C's replay): OCR read the finished card form's expiry as "~Toaer"; the model read "MM/YY" under
        // "Exp.". No digit on the page there: nothing readable to hold.
        PageText page = new Page().row(0.173, "Card", 0.540, "Type", 0.565, "Discover", 0.630)
                .row(0.199, "~Toaer", 0.632).build();
        assertNull(VisionFindings.decideModelBox(EntityType.CREDIT_CARD_NUMBER, EXP_BOX, page, false, TODAY, false,
                item(Kind.CREDIT_CARD_NUMBER, EXP_BOX, "08/29", "Exp.")));
    }

    @Test
    void aReadableNumberUnderTheModelsDateIsStillHeld() {
        // The model calls it a date under "Exp.", but the page's words there hold digits: the last net still holds it.
        PageText page = new Page().row(0.199, "6011", 0.632).build();
        assertFalse(VisionFindings.dateNotOfThisKind(EntityType.CREDIT_CARD_NUMBER, EXP_BOX, page, false,
                item(Kind.CREDIT_CARD_NUMBER, EXP_BOX, "08/29", "Exp.")), "a digit on the page: not dropped by (b)");
        // Letters only, but the model's label is no rule-out: still held.
        PageText letters = new Page().row(0.173, "Card", 0.540, "Type", 0.565, "Discover", 0.630)
                .row(0.199, "~Toaer", 0.632).build();
        assertNotNull(VisionFindings.decideModelBox(EntityType.CREDIT_CARD_NUMBER, EXP_BOX, letters, false, TODAY,
                false, item(Kind.CREDIT_CARD_NUMBER, EXP_BOX, "08/29", "Card Number")));
    }

    @Test
    void onlyADateIsADate() {
        assertTrue(VisionFindings.onlyADate("08/29"));
        assertTrue(VisionFindings.onlyADate("08/2029"));
        assertTrue(VisionFindings.onlyADate("11/20/2024"));
        assertFalse(VisionFindings.onlyADate("13/29"), "no month 13");
        assertFalse(VisionFindings.onlyADate("6011 0009 9013 9424"));
        assertFalse(VisionFindings.onlyADate("08/29 9424"), "another number besides");
        assertFalse(VisionFindings.onlyADate("~Toaer"));
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static VisionPageResult.Item item(Kind kind, BoundingBox box, String text, String label) {
        return new VisionPageResult.Item(kind, box, false, text, label);
    }

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item) {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(),
                EnumSet.of(EntityType.CREDIT_CARD_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.DATE_OF_BIRTH),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy, page, false, TODAY);
    }

    /** A read page built row by row: word, left, word, left, … at the row's top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                double width = i + 3 < wordsAndLefts.length
                        ? Math.min(0.0075 * word.length(), (Double) wordsAndLefts[i + 3] - left - 0.004)
                        : 0.0075 * word.length();
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.010, 0.92));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        }
    }
}
