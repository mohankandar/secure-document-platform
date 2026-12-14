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
 * Task 0251 (design chat P-C2; v6e-05 p1, a timeshare purchase, A's replay 6 Dec 03:11 and B's round 093016): OCR read the
 * row "Owner ... Social Security # | 512-34-8765" as "Social Socurity # |", one letter off, and the strong SSN after it went
 * to a person (STRONG_SHAPE_NO_LABEL). 0236's near miss knew only "social security number"; "social security" now counts
 * too, as the end of the words before the value or of the caption above. A strong shape is still needed, and a near miss
 * alone never covers (0229). Synthetic values.
 */
class Task0251SsnCaptionNearMissTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);
    private static final String SSN = "512-34-8765";

    private record W(String text, double left, double top, double width) {
    }

    private static Outcome evaluate(EntityType kind, String value, List<W> words) {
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
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromPageText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    /** The row as read: the owner's name, then the label, then the value. */
    private static Outcome onRow(String value, String... label) {
        List<W> words = new ArrayList<>(List.of(new W("Owner", 0.08, 0.30, 0.05), new W("Trevor", 0.14, 0.30, 0.05),
                new W("Cordova", 0.20, 0.30, 0.06)));
        double left = 0.28;
        for (String l : label) {
            words.add(new W(l, left, 0.30, 0.008 * l.length()));
            left += 0.008 * l.length() + 0.004;
        }
        words.add(new W(value, left + 0.01, 0.30, 0.09));
        return evaluate(EntityType.SSN, value, words);
    }

    @Test
    void v6e05SocialSocurityBeforeAStrongSsnIsCovered() {
        Outcome outcome = onRow(SSN, "Social", "Socurity", "#", "|");
        assertTrue(outcome.covers(), String.valueOf(outcome));
        assertTrue(outcome.labelWords().endsWith("Social Socurity # |"), outcome.labelWords());
        assertTrue(onRow(SSN, "Social", "Securty", "#").covers(), "a letter missing");
        assertTrue(onRow(SSN, "Socia1", "Security:").covers(), "a letter changed");
    }

    @Test
    void theCaptionAboveCountsToo() {
        Outcome outcome = evaluate(EntityType.SSN, SSN, List.of(new W("Social", 0.10, 0.10, 0.05),
                new W("Socurity", 0.16, 0.10, 0.07), new W(SSN, 0.10, 0.125, 0.09)));
        assertTrue(outcome.covers(), String.valueOf(outcome));
    }

    @Test
    void aWeakerShapeStaysAsToday() {
        assertFalse(onRow("512348765", "Social", "Socurity", "#").covers(), "undashed: valid, not strong");
        assertFalse(onRow("000-34-8765", "Social", "Socurity", "#").covers(), "not issuable");
        assertFalse(onRow("912-74-8765", "Social", "Socurity", "#").covers(), "a 9xx value is an ITIN, never an SSN");
    }

    @Test
    void anotherWordAfterThePhraseOrTwoLettersOffStayWithAPerson() {
        Outcome office = onRow(SSN, "Social", "Socurity", "Office");
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, office.reason(), String.valueOf(office));
        Outcome two = onRow(SSN, "Sociel", "Socurity", "#");
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, two.reason(), String.valueOf(two));
    }

    @Test
    void anotherKindIsNotTouched() {
        // The SSN near miss is the SSN's alone: a strong-shaped value evaluated as a bank account is not covered by it.
        assertFalse(evaluate(EntityType.BANK_ACCOUNT_NUMBER, SSN, List.of(new W("Social", 0.10, 0.30, 0.05),
                new W("Socurity", 0.16, 0.30, 0.07), new W(SSN, 0.25, 0.30, 0.09))).covers());
    }
}
