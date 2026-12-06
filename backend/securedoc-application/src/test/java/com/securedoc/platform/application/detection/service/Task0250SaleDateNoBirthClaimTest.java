package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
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
 * Task 0250 (design chat 6 Dec 04:42; B 04:21, v6e-09's timeshare purchase, seen twice): the final check's vision model
 * gave the contract's sale date the label "DOB" (the buyer table's header, another row). The page reads "Sales Date"
 * directly before the date on its own row (OTHER_LABEL), so 0229 (b) sent it to a person as TWO_LABELS_CLAIM; accepted,
 * the sale date was covered. 0235 (2) did not apply: the page's reading did not show "DOB" exactly on another row. Where
 * another date's label is read exactly, directly before the value on its own row, and no date-of-birth label word stands
 * on that row, a date of birth's claim is no claim. Places as on the page (row "Sales Date ... Sales Center ...");
 * synthetic values.
 */
class Task0250SaleDateNoBirthClaimTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);
    private static final String SALE = "03/14/2024";
    private static final double ROW = 0.400;
    private static final BoundingBox SALE_BOX = BoundingBox.of(0.198, 0.396, 0.082, 0.018);

    /** The sale row: its label words before the date at 0.20, then "Sales Center Destin Welcome Center". */
    private static PageText page(String... label) {
        return page(List.of("Sales", "Center", "Destin", "Welcome", "Center"), label);
    }

    private static PageText page(List<String> after, String... label) {
        List<Object[]> words = new ArrayList<>();
        words.add(new Object[] {"Buyer", 0.10, 0.250, 0.040});
        words.add(new Object[] {"Phone", 0.40, 0.250, 0.040});
        double left = 0.194 - java.util.Arrays.stream(label).mapToDouble(w -> 0.009 * w.length() + 0.004).sum();
        for (String w : label) {
            words.add(new Object[] {w, left, ROW, 0.009 * w.length()});
            left += 0.009 * w.length() + 0.004;
        }
        words.add(new Object[] {SALE, 0.200, ROW, 0.078});
        double x = 0.30;
        for (String w : after) {
            words.add(new Object[] {w, x, ROW, 0.009 * w.length()});
            x += 0.009 * w.length() + 0.006;
        }
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append((String) w[0]);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], (double) w[3], 0.012, 0.95));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static VisionFindings.Decision claim(PageText page) {
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.DATE_OF_BIRTH, SALE_BOX, false, SALE, "DOB");
        return VisionFindings.ownLabelOverAnother(EntityType.DATE_OF_BIRTH, SALE_BOX, page, false, TODAY,
                OwnLabelRule.LastFour.OFF, item);
    }

    @Test
    void v6e09TheSaleDateIsNoBirthClaim() {
        assertNull(claim(page("Sales", "Date")));
        assertNull(claim(page("Sales", "Date:")), "a colon after the label");
    }

    @Test
    void anythingElseStillGoesToAPerson() {
        assertTwoLabels(claim(page("Date")), "'Date' alone: not another date's label");
        assertTwoLabels(claim(page(List.of("Buyer", "DOB"), "Sales", "Date")), "a date-of-birth label word on the row");
    }

    @Test
    void theRowsWordsDecide() {
        PageWords words = PageWords.fromPageText(page("Sales", "Date"));
        var value = words.wordsAt(ValuePlace.ofBox(SALE_BOX.left(), SALE_BOX.top(), SALE_BOX.width(), SALE_BOX.height()));
        assertTrue(OwnLabelRule.namedOtherDateBefore(words, value));
        for (String[] label : List.of(new String[] {"Date", "of", "Sale"}, new String[] {"Purchase", "Date"},
                new String[] {"Contract", "Date"}, new String[] {"Closing", "Date"})) {
            PageWords w = PageWords.fromPageText(page(label));
            assertTrue(OwnLabelRule.namedOtherDateBefore(w, w.wordsAt(ValuePlace.ofBox(SALE_BOX.left(), SALE_BOX.top(),
                    SALE_BOX.width(), SALE_BOX.height()))), String.join(" ", label));
        }
        for (String[] label : List.of(new String[] {"Date", "of", "Birth"}, new String[] {"DOB", "Sales", "Date"},
                new String[] {"Birth", "Date"}, new String[] {"Sales", "Date", "Ref"}, new String[] {"Date"})) {
            PageWords w = PageWords.fromPageText(page(label));
            assertFalse(OwnLabelRule.namedOtherDateBefore(w, w.wordsAt(ValuePlace.ofBox(SALE_BOX.left(), SALE_BOX.top(),
                    SALE_BOX.width(), SALE_BOX.height()))), String.join(" ", label));
        }
    }

    private static void assertTwoLabels(VisionFindings.Decision d, String why) {
        assertNotNull(d, why);
        assertEquals(ReasonCode.TWO_LABELS_CLAIM.name(), d.reason(), why);
    }
}
