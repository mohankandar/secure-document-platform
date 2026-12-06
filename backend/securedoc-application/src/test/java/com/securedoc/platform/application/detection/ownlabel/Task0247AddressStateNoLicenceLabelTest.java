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
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Task 0247 (P5, design chat 6 Dec 03:38; A's replay of v6e-05's ts-purchase, 03:11): OCR read a letterhead's
 * "Destin, FL 32541" as "Destin, “PL 32541", and "PL" is a misread-only licence label (0178: OCR's reading of a card's
 * small bold "DL"), which labels a value before it on its row. So the final check held the ZIP code as a licence number,
 * and Find would have covered it. A misread-only label right after a word ending in a comma, with a ZIP-shaped value
 * (5 digits, or 5-4), is an address's state, not a licence label. The card's "PL 123456789" is still covered. Synthetic.
 */
class Task0247AddressStateNoLicenceLabelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private static Outcome licence(String value, String... before) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double left = 0.10;
        List<String> words = new ArrayList<>(List.of(before));
        words.add(value);
        for (String w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(w);
            spans.add(new TextSpan(start, text.length(), left, 0.10, 0.008 * w.length(), 0.012, 0.9));
            left += 0.008 * w.length() + 0.004;
        }
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        int at = page.text().lastIndexOf(value);
        return OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void anAddressStateIsNoLicenceLabel() {
        assertNotEquals(Outcome.Decision.COVER, licence("32541", "4400", "Gulf", "Breeze", "Pkwy,", "Destin,", "“PL").decision());
        assertNotEquals(Outcome.Decision.COVER, licence("32541-1234", "Destin,", "PL").decision(), "ZIP+4");
    }

    @Test
    void theCardsMisreadLabelStillLabelsALicence() {
        assertEquals(Outcome.Decision.COVER, licence("123456789", "PL").decision(), "a card's 'PL' before a licence");
        assertEquals(Outcome.Decision.COVER, licence("123456789", "Destin,", "PL").decision(),
                "not a ZIP shape: still a licence");
        assertEquals(Outcome.Decision.COVER, licence("32541", "DL").decision(), "a real 'DL' label is never skipped");
    }
}
