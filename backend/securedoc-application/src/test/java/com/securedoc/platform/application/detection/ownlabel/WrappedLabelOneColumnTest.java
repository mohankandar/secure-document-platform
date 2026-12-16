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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A label ending the line above wraps onto a value only along its own column's running text. Made-up values. */
class WrappedLabelOneColumnTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);
    private static final double H = 0.0139;

    @AfterEach
    void off() {
        OwnLabelRule.wrappedLabelOneColumn(false);
    }

    /** A line of words from {@code x}, word widths by length, as on a typed page. */
    private static Page words(Page p, double x, double y, String text) {
        for (String w : text.split(" ")) {
            double width = 0.0075 * w.length() + 0.004;
            p.word(w, x, y, width, H);
            x += width + 0.006;
        }
        return p;
    }

    private static Outcome account(PageText page, String value) {
        int start = page.text().indexOf(value);
        return OwnLabelRule.evaluate(EntityType.BANK_ACCOUNT_NUMBER, PageWords.fromPageText(page),
                ValuePlace.ofText(start, start + value.length()), TODAY);
    }

    /** A two-column form: the left column's line, then the right column's line ending in "checking account". */
    private static PageText twoColumns() {
        Page p = words(new Page().line(), 0.086, 0.318, "Member since 2019");
        words(p, 0.55, 0.318, "Draft from your checking account");
        return words(p.line(), 0.086, 0.318 + H + 0.004, "447100982 .").build();
    }

    @Test
    void aLabelEndingTheOtherColumnsLineDoesNotWrapOntoTheValue() {
        assertTrue(account(twoColumns(), "447100982").covers(), "switch off: the right column's label is taken");
        OwnLabelRule.wrappedLabelOneColumn(true);
        assertFalse(account(twoColumns(), "447100982").covers());
    }

    @Test
    void runningTextWrappedBeforeItsValueStillLabelsIt() {
        OwnLabelRule.wrappedLabelOneColumn(true);
        Page p = words(new Page().line(), 0.086, 0.318,
                "Any overpayment will be refunded by direct deposit to the account on file unless you tell us otherwise: account");
        Outcome o = account(words(p.line(), 0.086, 0.318 + H + 0.004, "447100982 .").build(), "447100982");
        assertTrue(o.covers(), o.toString());
        assertEquals("account", o.labelWords());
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
