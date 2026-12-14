package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0243 (v6e-16 card authorisation, Review): OCR read a card number's "11" as one letter "H" ("6OH 5877 ..."), so
 * the page's words were no card (SHAPE_NOT_VALID); the vision model read all sixteen digits. 0190's misread (one letter
 * where the model read a digit) needed the same length. An "H" where the model read "11", everything else the same, is
 * that one misread too. A digit that disagrees is never a misread. Synthetic values.
 */
class Task0243TwoDigitsReadAsOneLetterTest {

    private static final String CARD = "6011 5555 4444 3333";

    @Test
    void anHWhereTheModelReadElevenIsAMisread() {
        assertTrue(VisionFindings.misreadOf("6OH 5555 4444 3333", CARD));
        assertTrue(VisionFindings.misreadOf("60H5555 4444 3333", CARD), "spacing aside");
    }

    @Test
    void anythingElseIsNoMisread() {
        assertFalse(VisionFindings.misreadOf("6OH 5555 4444 3334", CARD), "and a digit that disagrees");
        assertFalse(VisionFindings.misreadOf("6OH 5555 4444 333", CARD), "a digit missing besides");
        assertFalse(VisionFindings.misreadOf("6OK 5555 4444 3333", CARD), "another letter for two digits");
        assertFalse(VisionFindings.misreadOf("6OH 5555 4444 3333", "6012 5555 4444 3333"), "H for 12");
        assertFalse(VisionFindings.misreadOf("6OHH 5555 4444 3333", "6011 11 5555 4444 3333".replace(" ", "")),
                "two such places");
        assertTrue(VisionFindings.misreadOf("6011 5555 4444 333S", CARD), "0190's one-letter misread, as before");
    }

    @Test
    void theLiftCoversTheCardUnderItsOwnLabel() {
        BoundingBox box = BoundingBox.of(0.08, 0.22, 0.22, 0.02);
        PageText page = page(new Object[] {"6OH", 0.10, 0.225}, new Object[] {"5555", 0.13, 0.225},
                new Object[] {"4444", 0.16, 0.225}, new Object[] {"3333", 0.19, 0.225});
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.CREDIT_CARD_NUMBER, box, false, CARD, "Credit Card #");
        VisionFindings.Decision onPage = new VisionFindings.Decision("SHAPE_NOT_VALID", "Credit Card #");
        VisionFindings.Decision lifted = VisionFindings.lifted(EntityType.CREDIT_CARD_NUMBER, onPage, box, page, false,
                LocalDate.of(2026, 12, 6), OwnLabelRule.LastFour.OFF, item);
        assertNotNull(lifted, "covered");
        assertNull(lifted.reason());

        VisionFindings.Decision noLabel = new VisionFindings.Decision("SHAPE_NOT_VALID", null);
        assertNull(VisionFindings.lifted(EntityType.CREDIT_CARD_NUMBER, noLabel, box, page, false,
                LocalDate.of(2026, 12, 6), OwnLabelRule.LastFour.OFF, item), "no own label on the page: as before");
        assertEquals("SHAPE_NOT_VALID", onPage.reason());
    }

    private static PageText page(Object[]... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append((String) w[0]);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], 0.028, 0.014, 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }
}
