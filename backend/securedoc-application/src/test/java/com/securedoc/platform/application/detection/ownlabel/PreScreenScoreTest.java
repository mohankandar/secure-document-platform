package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.ownlabel.Outcome.Decision;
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
 * Owner 14 Dec 08:55 (5): fs1w's credit applications print the score under "Pre-screen score", as a column header over
 * the value (round 041043: 4 leaks, NO_LABEL). Word places as that round's reading recorded them; made-up values.
 */
class PreScreenScoreTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    private record W(String text, double left, double top, double width, double height) {
    }

    private static PageText page(List<W> words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double row = -1;
        for (W w : words) {
            if (!text.isEmpty()) text.append(Math.abs(w.top() - row) > 0.01 ? '\n' : ' ');
            row = w.top();
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    @Test
    void theScoreUnderItsPreScreenColumnHeaderIsCovered() {
        PageText page = page(List.of(
                new W("Store", 0.0941, 0.4364, 0.0342, 0.0107),
                new W("rewards", 0.1273, 0.4355, 0.0529, 0.0128),
                new W("no.", 0.1775, 0.4376, 0.0230, 0.0107),
                new W("Pre-screen", 0.5342, 0.4376, 0.0695, 0.0124),
                new W("score", 0.6011, 0.4393, 0.0369, 0.0099),
                new W("6011", 0.0930, 0.4550, 0.0406, 0.0136),
                new W("0009", 0.1321, 0.4550, 0.0396, 0.0136),
                new W("9013", 0.1717, 0.4570, 0.0374, 0.0107),
                new W("9424", 0.2118, 0.4570, 0.0369, 0.0107),
                new W("712", 0.5342, 0.4562, 0.0316, 0.0145)));
        int at = page.text().lastIndexOf("712");
        Outcome o = OwnLabelRule.evaluate(EntityType.CREDIT_SCORE, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + 3), TODAY);
        assertEquals(Decision.COVER, o.decision(), o.toString());
    }
}
