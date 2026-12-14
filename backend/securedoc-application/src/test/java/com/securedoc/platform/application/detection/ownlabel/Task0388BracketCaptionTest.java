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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0388 (design chat 13 Dec 21:20; ts1w-13, the PoC in {@code queue/docs/bracket-poc}): a credit application lists
 * each value with its caption in brackets after it, "H46925725 (DL #)", "HI (DL State)", "(597) 555-0100 (Home Phone)".
 * The rule looked for a label only starting at the first word after the value; in "(Home Phone)" the label word is the
 * second, so it read the row above, "(DL State)", and covered the phone as a driver's licence. Behind
 * {@code bracket-caption-after}, a label phrase ending at the word that closes the bracket is the label after the value.
 * Made-up values.
 */
class Task0388BracketCaptionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final double H = 0.0139;
    private static final double ROW = 0.024;

    @AfterEach
    void reset() {
        OwnLabelRule.bracketCaption(false);
    }

    /** One row of words from {@code x}, widths by length, as on a typed form. */
    private static Page row(Page p, double x, double y, String text) {
        p.line();
        for (String w : text.split(" ")) {
            double width = 0.0075 * w.length() + 0.004;
            p.word(w, x, y, width, H);
            x += width + 0.006;
        }
        return p;
    }

    private static Outcome evaluate(EntityType kind, PageText page, String value) {
        int start = page.text().indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromPageText(page), ValuePlace.ofText(start, start + value.length()),
                TODAY);
    }

    private static PageText creditApplication() {
        Page p = row(new Page(), 0.10, 0.30, "H46925725 (DL #)");
        row(p, 0.10, 0.30 + ROW, "HI (DL State)");
        return row(p, 0.10, 0.30 + 2 * ROW, "(597) 555-0100 (Home Phone)").build();
    }

    @Test
    void aPhoneWhoseCaptionEndsInPhoneIsNoLicence() {
        Outcome off = evaluate(EntityType.DRIVERS_LICENSE_NUMBER, creditApplication(), "555-0100");
        assertTrue(off.covers(), "switch off: the row above's caption claims it, as on ts1w-13, " + off);
        OwnLabelRule.bracketCaption(true);
        Outcome on = evaluate(EntityType.DRIVERS_LICENSE_NUMBER, creditApplication(), "555-0100");
        assertTrue(on.dropped(), "switch on: " + on);
        assertEquals(DropReason.OTHER_LABEL, on.dropReason());
    }

    @Test
    void theLicenceWithItsCaptionStartingTheBracketIsStillCovered() {
        OwnLabelRule.bracketCaption(true);
        Outcome on = evaluate(EntityType.DRIVERS_LICENSE_NUMBER, creditApplication(), "H46925725");
        assertTrue(on.covers(), on.toString());
    }

    @Test
    void aCaptionOfTheValuesOwnKindEndingTheBracketCovers() {
        PageText page = row(new Page(), 0.10, 0.30, "123-45-6789 (Your SSN)").build();
        Outcome off = evaluate(EntityType.SSN, page, "123-45-6789");
        OwnLabelRule.bracketCaption(true);
        Outcome on = evaluate(EntityType.SSN, page, "123-45-6789");
        assertTrue(on.covers(), "switch on: " + on);
        assertEquals("SSN", on.labelWords(), on.toString());
        assertTrue(off.dropped(), "switch off: no label found, " + off);
        assertEquals(DropReason.NO_LABEL, off.dropReason());
    }

    @Test
    void aBracketClosingTooFarAfterTheValueIsNoCaption() {
        PageText page = row(new Page(), 0.10, 0.30, "(597) 555-0100 (call after six on weekdays Phone)").build();
        Outcome off = evaluate(EntityType.DRIVERS_LICENSE_NUMBER, page, "555-0100");
        OwnLabelRule.bracketCaption(true);
        Outcome on = evaluate(EntityType.DRIVERS_LICENSE_NUMBER, page, "555-0100");
        assertEquals(off, on);
    }

    @Test
    void aBracketWithNoLabelWordsAndAValueEndingItsRowChangeNothing() {
        PageText note = row(new Page(), 0.10, 0.30, "H46925725 (see note)").build();
        PageText end = row(new Page(), 0.10, 0.30, "DL # H46925725").build();
        Outcome noteOff = evaluate(EntityType.DRIVERS_LICENSE_NUMBER, note, "H46925725");
        Outcome endOff = evaluate(EntityType.DRIVERS_LICENSE_NUMBER, end, "H46925725");
        OwnLabelRule.bracketCaption(true);
        assertEquals(noteOff, evaluate(EntityType.DRIVERS_LICENSE_NUMBER, note, "H46925725"));
        assertEquals(endOff, evaluate(EntityType.DRIVERS_LICENSE_NUMBER, end, "H46925725"));
        assertTrue(endOff.covers(), endOff.toString());
    }

    /**
     * C's second look (21:59): the new rule only drops weak shapes. A strong shape under a caption of another kind still
     * goes to a person (OTHER_LABEL_CLAIMS), never dropped; this pins it for the locked kinds if {@code decide} changes.
     */
    @Test
    void anSsnShapedValueWithAnotherKindsCaptionIsAPersonNeverDropped() {
        PageText page = row(new Page(), 0.10, 0.30, "412-56-7890 (Employer Phone)").build();
        OwnLabelRule.bracketCaption(true);
        Outcome on = evaluate(EntityType.SSN, page, "412-56-7890");
        assertTrue(!on.dropped() && !on.covers(), "a person: " + on);
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS, on.reason());
    }

    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page line() {
            if (!text.isEmpty()) text.append('\n');
            return this;
        }

        Page word(String word, double left, double top, double width, double height) {
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, height, 0.95));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
        }
    }
}
