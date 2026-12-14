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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0236 (overnight Review aim; v6e-10 p1, a timeshare purchase that labels each value after it in brackets): the SSN
 * stood as "123-45-6789 (SS.N.)" and went to a person (STRONG_SHAPE_NO_LABEL): "SS.N." is "SSN" with its full stops
 * placed differently from "S.S.N.", and the rule knew only those two spellings. An abbreviation's full stops do not
 * change it. Synthetic values; places as the page has them.
 */
class Task0236LabelFullStopsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private record W(String text, double left, double top, double width) {
    }

    private static PageText page(List<W> words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double top = -1;
        for (W w : words) {
            if (!text.isEmpty()) text.append(w.top() == top ? " " : "\n");
            top = w.top();
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), 0.012, 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static Outcome ssn(String label) {
        PageText page = page(List.of(
                new W("Owner:", 0.10, 0.30, 0.05), new W("Dana", 0.16, 0.30, 0.04), new W("Sample", 0.21, 0.30, 0.06),
                new W("123-45-6789", 0.10, 0.33, 0.09), new W(label, 0.20, 0.33, 0.06)));
        int at = page.text().indexOf("123-45-6789");
        return OwnLabelRule.evaluate(EntityType.SSN, PageWords.fromPageText(page), ValuePlace.ofText(at, at + 11), TODAY);
    }

    @Test
    void anSsnWithItsFullStopsElsewhereIsItsOwnLabel() {
        Outcome outcome = ssn("(SS.N.)");
        assertTrue(outcome.covers(), String.valueOf(outcome));
        assertEquals("SS.N.", outcome.labelWords());
    }

    @Test
    void theKnownSpellingsStillHold() {
        assertTrue(ssn("(S.S.N.)").covers());
        assertTrue(ssn("(SSN)").covers());
    }

    @Test
    void otherLettersWithFullStopsAreNoLabel() {
        Outcome outcome = ssn("(S.N.)");
        assertFalse(outcome.covers(), String.valueOf(outcome));
    }
}
