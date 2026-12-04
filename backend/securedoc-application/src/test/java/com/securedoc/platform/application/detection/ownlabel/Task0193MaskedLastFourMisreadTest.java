package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0193 item 4 (final benchmark, v6-26 paystub): OCR read the masked SSN "XXX-XX-1917" as "XXX-XX-LOL7". The vision
 * model read it right under its "SSN" label, but its box's words were no mask with four digits, so 0176 did not take it
 * as the labelled last four and it was dropped as masked: left readable. Word places from the 0181 page replay
 * (synthetic values).
 */
class Task0193MaskedLastFourMisreadTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    private record W(String text, double left, double top, double width, double height, double confidence) {
    }

    private static PageText page(List<W> words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (W w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), w.confidence()));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.83);
    }

    /** The paystub's SSN row; {@code value} is what OCR read for the masked SSN. */
    private static PageWords ssnRow(String label, String value) {
        return PageWords.fromPageText(page(List.of(
                new W(label, 0.0952, 0.1826, 0.0230, 0.0083, 0.954),
                new W(value, 0.2342, 0.1826, 0.0722, 0.0083, 0.579),
                new W("Pay", 0.5118, 0.1822, 0.0198, 0.0103, 0.969),
                new W("Date", 0.5364, 0.1826, 0.0241, 0.0083, 0.968),
                new W("08/07/2026", 0.6508, 0.1822, 0.0583, 0.0087, 0.897))));
    }

    /** The vision model's box for it, as the replay recorded it. */
    private static final ValuePlace VISION_BOX = ValuePlace.ofBox(0.229, 0.178, 0.083, 0.015);

    private static Outcome vision(PageWords page, OwnLabelRule.LastFour lastFour) {
        return OwnLabelRule.evaluateProposal(EntityType.SSN, page, VISION_BOX, TODAY, lastFour);
    }

    @Test
    void v626AMaskedLastFourWithItsDigitsMisreadIsStillTheLabelledLastFour() {
        Outcome ssn = vision(ssnRow("SSN", "XXX-XX-LOL7"), OwnLabelRule.LastFour.DETECT);
        assertTrue(ssn.covers(), String.valueOf(ssn));
        assertEquals("SSN", ssn.labelWords());
        // The final check finds it left readable too.
        assertTrue(vision(ssnRow("SSN", "XXX-XX-LOL7"), OwnLabelRule.LastFour.FINAL_CHECK).covers());
    }

    @Test
    void withTheSettingOffAMaskedSsnIsStillDropped() {
        assertTrue(vision(ssnRow("SSN", "XXX-XX-LOL7"), OwnLabelRule.LastFour.OFF).dropped());
    }

    @Test
    void underAnotherLabelOrNoneAPersonDecidesAsFor0176() {
        Outcome ref = vision(ssnRow("Ref:", "XXX-XX-LOL7"), OwnLabelRule.LastFour.DETECT);
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS, ref.reason(), String.valueOf(ref));
        Outcome unknown = vision(ssnRow("Memo:", "XXX-XX-LOL7"), OwnLabelRule.LastFour.DETECT);
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, unknown.reason(), String.valueOf(unknown));
    }

    @Test
    void onlyDigitsAndLettersOcrReadsForDigitsCount() {
        // A mask with a word after it is no last four, misread or not.
        assertTrue(vision(ssnRow("SSN", "XXX-XX-WAKE"), OwnLabelRule.LastFour.DETECT).dropped());
        // A masked card or account ("****1234") is no SSN mask: dropped as before.
        assertTrue(vision(ssnRow("SSN", "****LOL7"), OwnLabelRule.LastFour.DETECT).dropped());
        // Five characters after the mask are not a last four.
        assertTrue(vision(ssnRow("SSN", "XXX-XX-LOL77"), OwnLabelRule.LastFour.DETECT).dropped());
    }
}
