package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0393 (ts1w-25, Michigan "AUDIT"; design chat 14 Dec 00:00 (3a)): a Michigan licence prints its document
 * discriminator as "AUDIT ##########" under the title "DRIVER LICENSE". The final check took the title above as the
 * number's label and held it as a licence number in 5 of 5 rounds. With the switch on, "audit" and "document
 * discriminator" are another field's labels, so the number on their row is let go, also as the card's small caps are
 * read ("aupiT" in the finished file's text layer, "auolt" by OCR, 5 of 5 rounds). The licence number under its own
 * label is still covered. Boxes from the text layer (A's replay, 14 Dec); values synthetic.
 */
class Task0393AuditLabelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @AfterEach
    void reset() {
        OwnLabelRule.idDiscriminatorLabels(false);
    }

    private record W(String text, double left, double top, double width, double height) {
    }

    /**
     * The card as the finished file's text layer places it (ts1w-25, round 20261214-000103): the title row, then the
     * value's row ({@code label} then the value). The number is synthetic.
     */
    private static Outcome evaluate(String label, String value) {
        List<W> words = new ArrayList<>(List.of(new W("MICHIGAN", 0.1420, 0.1300, 0.0950, 0.0100),
                new W("DRIVER", 0.1420, 0.1647, 0.0632, 0.0056), new W("LICENSE", 0.2118, 0.1647, 0.0733, 0.0056)));
        double left = 0.1416;
        for (String w : label.split(" ")) {
            words.add(new W(w, left, 0.1880, 0.0069 * w.length(), 0.0039));
            left += 0.0069 * w.length() + 0.0040;
        }
        words.add(new W(value, Math.max(left + 0.0080, 0.1859), 0.1874, 0.0103 * value.length(), 0.0063));
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double lastTop = -1;
        for (W w : words) {
            if (!text.isEmpty()) text.append(Math.abs(w.top() - lastTop) < 0.003 ? ' ' : '\n');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 1.0));
            lastTop = w.top();
        }
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        int at = page.text().lastIndexOf(value);
        return OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void offTheTitleAboveIsTakenForTheNumbersLabel() {
        assertEquals(Outcome.Decision.COVER, evaluate("aupiT", "1234567890").decision(), "today's behaviour");
        assertEquals(Outcome.Decision.COVER, evaluate("AUDIT", "1234567890").decision(), "today's behaviour");
    }

    @Test
    void onTheAuditNumberIsAnotherFieldsValue() {
        OwnLabelRule.idDiscriminatorLabels(true);
        assertEquals(Outcome.Decision.DROP, evaluate("AUDIT", "1234567890").decision());
        assertEquals(Outcome.Decision.DROP, evaluate("aupiT", "1234567890").decision(), "the text layer's reading");
        assertEquals(Outcome.Decision.DROP, evaluate("auolt", "1234567890").decision(), "the OCR's reading");
        assertEquals(Outcome.Decision.DROP, evaluate("DOCUMENT DISCRIMINATOR", "1234567890").decision());
        assertEquals(Outcome.Decision.DROP, evaluate("Audit", "1234567890").decision(), "any case");
    }

    @Test
    void onTheLicenceNumberUnderItsOwnLabelIsStillCovered() {
        OwnLabelRule.idDiscriminatorLabels(true);
        assertEquals(Outcome.Decision.COVER, evaluate("DL", "123456789").decision());
        assertEquals(Outcome.Decision.COVER, evaluate("LIC NO", "123456789").decision());
    }
}
