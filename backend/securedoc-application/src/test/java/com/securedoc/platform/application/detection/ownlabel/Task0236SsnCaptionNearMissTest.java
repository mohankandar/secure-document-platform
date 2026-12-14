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
 * Task 0236 (design chat 6 Dec 00:17; v6e-21 p1, a W-2): OCR read box a's caption "a Employee's social security number"
 * as "a Employee'ssocials security number", a word glued and a letter added, so the strong SSN under it went to a person
 * (STRONG_SHAPE_NO_LABEL). A strong SSN shape (dashed 3-2-4, issuable) under a caption whose letters, joined, end with
 * "social security number" within one letter is covered. Anything weaker still goes to a person. Synthetic values; places
 * as on the W-2.
 */
class Task0236SsnCaptionNearMissTest {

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

    /** The W-2's box a: its caption on the row above, the value under it. */
    private static Outcome underCaption(String value, String... caption) {
        List<W> words = new ArrayList<>();
        double left = 0.10;
        for (String c : caption) {
            words.add(new W(c, left, 0.10, 0.008 * c.length()));
            left += 0.008 * c.length() + 0.003;
        }
        words.add(new W(value, 0.12, 0.125, 0.09));
        PageText page = page(words);
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluate(EntityType.SSN, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void theW2sGluedCaptionWithALetterAddedCoversAStrongSsn() {
        Outcome outcome = underCaption("512-34-8765", "a", "Employee'ssocials", "security", "number");
        assertTrue(outcome.covers(), String.valueOf(outcome));
        assertEquals("a Employee'ssocials security number", outcome.labelWords());
    }

    @Test
    void aLetterMissingOrChangedCoversToo() {
        assertTrue(underCaption("512-34-8765", "Social", "Securty", "Number").covers());
        assertTrue(underCaption("512-34-8765", "Socia1", "Security", "Number").covers());
    }

    @Test
    void anUnrelatedNearMissStaysWithAPerson() {
        Outcome outcome = underCaption("512-34-8765", "Social", "Security", "Office");
        assertFalse(outcome.covers(), String.valueOf(outcome));
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, outcome.reason());
    }

    @Test
    void twoLettersOffStaysWithAPerson() {
        Outcome outcome = underCaption("512-34-8765", "Employee'ssocials", "securlty", "number");
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, outcome.reason(), String.valueOf(outcome));
    }

    @Test
    void aWeakerShapeStaysAsToday() {
        // Undashed: a valid shape, not a strong one: never covered on a near miss.
        assertFalse(underCaption("512348765", "a", "Employee'ssocials", "security", "number").covers());
        // Dashed but not issuable (area 000): not a strong shape.
        assertFalse(underCaption("000-34-8765", "a", "Employee'ssocials", "security", "number").covers());
    }

    @Test
    void aCaptionElsewhereOnThePageDoesNotCount() {
        // The near-miss caption far above (more than three rows), the value alone: a person, as today.
        PageText page = page(List.of(new W("Employee'ssocials", 0.10, 0.10, 0.14), new W("security", 0.25, 0.10, 0.07),
                new W("number", 0.33, 0.10, 0.05), new W("512-34-8765", 0.12, 0.30, 0.09)));
        int at = page.text().indexOf("512-34-8765");
        Outcome outcome = OwnLabelRule.evaluate(EntityType.SSN, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + 11), TODAY);
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, outcome.reason(), String.valueOf(outcome));
    }
}
