package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0235 (3) (owner 5 Dec 23:16; B's overnight benchmark, v6e-30 p1): a passport number that happens to be a valid
 * routing number (1 in 10), under "Passport No." on the line above, passports off: the final check held it as a routing
 * number for a person, who confirmed it. A strong shape alone on its line under the caption of another sensitive kind,
 * a value of that kind, is that kind's. Guards: a rule-out caption, a label on the value's row, no label at all and an
 * SSN are as before. Places as Tesseract read the page (1275 x 1650); made-up values (a routing-valid number).
 */
class Task0235OtherLabelAboveTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    private static final String NUMBER = "011000015";

    private record W(String text, int left, int top, int width, int height) {
    }

    /** The passport's fields: {@code caption} on the line above the number ("Passport No."), or none. */
    private static PageText passport(String... caption) {
        List<W> words = new ArrayList<>(List.of(new W("P", 451, 253, 15, 19), new W("USA", 486, 253, 50, 19)));
        int left = 451;
        for (String word : caption) {
            words.add(new W(word, left, 284, 10 * word.length(), 17));
            left += 10 * word.length() + 6;
        }
        words.addAll(List.of(new W(NUMBER, 451, 305, 120, 21), new W("Surname", 451, 337, 70, 16),
                new W("RASMUSSEN", 450, 357, 153, 19)));
        return page(words);
    }

    private static PageText page(List<W> words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        int top = -1;
        for (W w : words) {
            if (!text.isEmpty()) text.append(w.top() == top ? " " : "\n");
            top = w.top();
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left() / 1275.0, w.top() / 1650.0, w.width() / 1275.0,
                    w.height() / 1650.0, 0.95));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static Outcome evaluate(EntityType kind, PageText page) {
        int start = page.text().indexOf(NUMBER);
        return OwnLabelRule.evaluate(kind, PageWords.fromPageText(page), ValuePlace.ofText(start, start + NUMBER.length()),
                TODAY);
    }

    @Test
    void aRoutingShapeUnderAPassportCaptionIsThePassportsNumber() {
        // The red side: before 0235, a person (OTHER_LABEL_CLAIMS "Passport No").
        assertEquals(Outcome.drop(com.securedoc.platform.application.detection.ownlabel.DropReason.OTHER_KINDS_CAPTION), evaluate(EntityType.BANK_ROUTING_NUMBER, passport("Passport", "No.")));
    }

    @Test
    void theOtherKindStillCoversItWhenItIsOn() {
        Outcome passportRule = evaluate(EntityType.PASSPORT_NUMBER, passport("Passport", "No."));
        assertEquals(Outcome.Decision.COVER, passportRule.decision());
    }

    @Test
    void aStrongShapeWithNoLabelAnywhereStillGoesToAPerson() {
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL,
                evaluate(EntityType.BANK_ROUTING_NUMBER, passport()).reason());
    }

    @Test
    void aRuleOutCaptionAboveIsAsBefore() {
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS,
                evaluate(EntityType.BANK_ROUTING_NUMBER, passport("Reference", "Number")).reason());
    }

    @Test
    void aPassportCaptionOnTheValuesRowIsAsBefore() {
        PageText row = page(List.of(new W("Passport", 300, 305, 80, 17), new W("No.", 386, 305, 30, 17),
                new W(NUMBER, 451, 305, 120, 21)));
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS, evaluate(EntityType.BANK_ROUTING_NUMBER, row).reason());
    }
}
