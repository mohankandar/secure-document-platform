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
 * Task 0387 part 2 (design chat 13 Dec 20:58; fs1w 175145, never-again NA-0047): running text wrapped before its value.
 * "...unless you tell us otherwise: account" ends a line of a payoff letter and the account number starts the next; a
 * customer letter's "...take the payment from my checking account" the same. The rule read the value's row, the row after
 * and straight above it, never the end of the line above, and dropped the account (NO_LABEL). Behind
 * {@code wrapped-label}, a value starting its line takes its own kind's label ending the line right above. Made-up values.
 */
class Task0387WrappedLabelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final double H = 0.0139;

    @AfterEach
    void reset() {
        OwnLabelRule.wrappedLabel(false);
    }

    /** A line of running text from {@code x}, word widths by length, as on a typed letter. */
    private static Page sentence(Page p, double x, double y, String text) {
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

    private static PageText payoff(double gap) {
        Page p = sentence(new Page().line(), 0.086, 0.318,
                "Any overpayment will be refunded by direct deposit to the account on file ending as shown below unless you tell us otherwise: account");
        return sentence(p.line(), 0.086, 0.318 + H + gap, "447100982 .").build();
    }

    @Test
    void anAccountWrappedAfterItsLabelWordIsCovered() {
        Outcome off = account(payoff(0.004), "447100982");
        assertTrue(off.dropped(), "switch off: dropped as on the payoff letter, " + off);
        assertEquals(DropReason.NO_LABEL, off.dropReason());
        OwnLabelRule.wrappedLabel(true);
        Outcome on = account(payoff(0.004), "447100982");
        assertTrue(on.covers(), "switch on: " + on);
        assertEquals("account", on.labelWords());
    }

    @Test
    void theCustomerLettersCheckingAccountWrappedIsCovered() {
        Page p = sentence(new Page().line(), 0.0777, 0.276,
                "202-92-3027 and I was born on 2/14/67. Please take the payment from my checking account");
        PageText page = sentence(p.line(), 0.0777, 0.2953, "960635440788 at routing number 021000021.").build();
        OwnLabelRule.wrappedLabel(true);
        Outcome on = account(page, "960635440788");
        assertTrue(on.covers(), on.toString());
    }

    @Test
    void anotherKindsLabelEndingTheLineAboveLabelsNothing() {
        Page p = sentence(new Page().line(), 0.086, 0.318, "Please send the refund to the following routing");
        PageText page = sentence(p.line(), 0.086, 0.318 + H + 0.004, "447100982 .").build();
        OwnLabelRule.wrappedLabel(true);
        assertTrue(account(page, "447100982").dropped());
    }

    @Test
    void aParagraphFurtherUpIsNoWrappedLabel() {
        OwnLabelRule.wrappedLabel(true);
        Outcome o = account(payoff(0.05), "447100982");
        assertTrue(o.dropped(), o.toString());
    }

    @Test
    void aValueThatDoesNotStartItsLineIsUnchanged() {
        Page p = sentence(new Page().line(), 0.086, 0.318, "We will refund the overpayment to your account");
        PageText page = sentence(p.line(), 0.086, 0.318 + H + 0.004, "Reference 447100982 .").build();
        for (boolean on : new boolean[] {false, true}) {
            OwnLabelRule.wrappedLabel(on);
            Outcome o = account(page, "447100982");
            assertTrue(!o.covers(), "switch " + on + ": " + o);
        }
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
