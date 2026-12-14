package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (ts1w-13's NV disclosure, round 20261214-212528): the final check's fresh OCR of the delivered page put an
 * authorization code, printed turned in the left margin, at the start of a body row; the row above ends with "Pinnacle
 * Savings" at the far right, and wrapped-label covered the code as a savings account. With
 * {@code securedoc.detection.wrapped-label-upright-only.enabled} on, a turned value takes no wrapped label; an upright
 * value starting the same row still does. The boxes are the page's; the values are made up.
 */
class WrappedLabelUprightOnlyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @AfterEach
    void off() {
        OwnLabelRule.wrappedLabelUprightOnly(false);
        OwnLabelRule.wrappedLabel(false);
    }

    private static PageWords page(Object[][] words) {
        StringBuilder text = new StringBuilder();
        List<PageWord> placed = new ArrayList<>();
        for (Object[] w : words) {
            String t = (String) w[0];
            if (t.equals("\n")) {
                text.setLength(text.length() - 1);
                text.append('\n');
                continue;
            }
            int start = text.length();
            text.append(t).append(' ');
            placed.add(new PageWord(t, start, start + t.length(), (double) w[1], (double) w[2], (double) w[3], (double) w[4], 1.0));
        }
        return PageWords.placed(text.toString(), placed);
    }

    private static final Object[] LINE_ABOVE_ENDING_IN_SAVINGS = {
            new Object[]{"purchaser", .0893, .5149, .0818, .0116}, new Object[]{"may", .1818, .5161, .0267, .0099},
            new Object[]{"cancel", .2198, .5149, .0540, .0091}, new Object[]{"within", .2840, .5149, .0540, .0091},
            new Object[]{"10", .3497, .5157, .0166, .0083}, new Object[]{"days.", .3770, .5149, .0433, .0112},
            new Object[]{"Deposits", .4337, .5149, .0722, .0116}, new Object[]{"are", .5176, .5170, .0332, .0070},
            new Object[]{"held", .5551, .5149, .0348, .0091}, new Object[]{"in", .6000, .5149, .0198, .0124},
            new Object[]{"escrow", .6289, .5170, .0615, .0079}, new Object[]{"at", .6947, .5157, .0160, .0083},
            new Object[]{"Pinnacle", .7230, .5149, .0722, .0091}, new Object[]{"Savings", .8064, .5149, .0636, .0116},
            new Object[]{"\n"}};

    private static Object[][] withSecondLine(Object[]... second) {
        List<Object[]> all = new ArrayList<>();
        for (Object o : LINE_ABOVE_ENDING_IN_SAVINGS) all.add((Object[]) o);
        all.addAll(List.of(second));
        all.add(new Object[]{"\n"});
        return all.toArray(new Object[0][]);
    }

    /** The NV row: the turned authorization code (a tall narrow box), then the body row "Bank until the cancellation". */
    private static final Object[][] NV = withSecondLine(
            new Object[]{"583217", .0406, .5265, .0086, .0335}, new Object[]{"_", .0743, .5409, .0011, .0008},
            new Object[]{"Bank", .0893, .5318, .0348, .0087}, new Object[]{"until", .1358, .5314, .0444, .0091},
            new Object[]{"the", .1920, .5318, .0262, .0091}, new Object[]{"cancellation", .2289, .5281, .1091, .0124});

    /** The same row with an upright account number starting it: running text wrapped before its value. */
    private static final Object[][] UPRIGHT = withSecondLine(
            new Object[]{"583217", .0893, .5318, .0520, .0087}, new Object[]{"until", .1458, .5314, .0444, .0091},
            new Object[]{"the", .1920, .5318, .0262, .0091}, new Object[]{"cancellation", .2289, .5281, .1091, .0124});

    private static Outcome at(Object[][] words, String value) {
        PageWords page = page(words);
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluate(EntityType.BANK_ACCOUNT_NUMBER, page, ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void offTheTurnedCodeTakesSavingsAsBefore() {
        OwnLabelRule.wrappedLabel(true);
        Outcome o = at(NV, "583217");
        assertTrue(o.covers(), o.toString());
        assertEquals("Savings", o.labelWords());
    }

    @Test
    void onTheTurnedCodeTakesNoWrappedLabel() {
        OwnLabelRule.wrappedLabel(true);
        OwnLabelRule.wrappedLabelUprightOnly(true);
        assertFalse(at(NV, "583217").covers());
    }

    @Test
    void onAnUprightValueStartingTheRowStillTakesTheWrappedLabel() {
        OwnLabelRule.wrappedLabel(true);
        Outcome off = at(UPRIGHT, "583217");
        assertTrue(off.covers(), off.toString());
        OwnLabelRule.wrappedLabelUprightOnly(true);
        assertEquals(off, at(UPRIGHT, "583217"));
    }

    @Test
    void aTurnedWordHasThreeCharactersAndATallBox() {
        assertTrue(OwnLabelRule.turned(List.of(new PageWord("583217", 0, 6, .0406, .5265, .0086, .0335, 1.0))));
        assertFalse(OwnLabelRule.turned(List.of(new PageWord("ab", 0, 2, .04, .5, .005, .03, 1.0))), "two characters");
        assertFalse(OwnLabelRule.turned(List.of(new PageWord("583217", 0, 6, .0893, .5318, .0520, .0087, 1.0))), "upright");
        assertFalse(OwnLabelRule.turned(List.of(new PageWord("abc", 0, 3, .1, .5, .01, .012, 1.0))), "a short box");
    }
}
