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
 * W10 (ts1w-02's DE disclosure; design chat 13:58): "... driver Ticense DL" ends one line and "P <licence>" starts the
 * next. With {@code securedoc.detection.wrapped-label-stray-letter.enabled} on, the one stray letter no longer stops
 * wrapped-label. The three rows of the replay count are the tests: the licence (covered), and the routing number and the
 * company ID behind a "|" (unchanged). The boxes are the pages'; the values are made up.
 */
class WrappedLabelStrayLetterTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @AfterEach
    void off() {
        OwnLabelRule.wrappedLabelStrayLetter(false);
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

    private static final Object[][] DE = {
            {"Identity", .0882, .8058, .0770, .0145}, {"verified", .1701, .8058, .0786, .0136}, {"by", .2551, .8058, .0251, .0157},
            {"the", .2829, .8058, .0337, .0145}, {"closing", .3219, .8058, .0668, .0145}, {"officer", .3963, .8045, .0658, .0149},
            {"from", .4711, .8045, .0401, .0149}, {"the", .5150, .8058, .0332, .0136}, {"purchaser's", .5545, .8058, .1021, .0136},
            {"Missouri", .6631, .8058, .0781, .0136}, {"driver", .7492, .8058, .0594, .0136}, {"license", .8160, .8058, .0668, .0136},
            {"DL", .8866, .8045, .0241, .0157},
            {"\n"},
            {"P", .0866, .8244, .0155, .0107}, {"M123456789.", .1070, .8223, .1021, .0136},
            {"\n"}};

    private static Outcome at(Object[][] words, EntityType kind, String value) {
        PageWords page = page(words);
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluate(kind, page, ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void offTheStrayLetterStopsWrappedLabelAsBefore() {
        OwnLabelRule.wrappedLabel(true);
        assertFalse(at(DE, EntityType.DRIVERS_LICENSE_NUMBER, "M123456789").covers());
    }

    @Test
    void onTheLicenceTakesTheDlEndingTheLineAbove() {
        OwnLabelRule.wrappedLabel(true);
        OwnLabelRule.wrappedLabelStrayLetter(true);
        Outcome o = at(DE, EntityType.DRIVERS_LICENSE_NUMBER, "M123456789");
        assertTrue(o.covers(), o.toString());
        assertEquals("DL", o.labelWords());
    }

    private static final Object[][] ACH = {
            {"|", .1035, .2012, .0006, .0017}, {"Bank", .1077, .1889, .0371, .0152}, {"routing", .1467, .1910, .0553, .0158},
            {"#", .2040, .1929, .0151, .0124}, {"Account", .5480, .2040, .0595, .0151}, {"number", .6068, .2051, .0515, .0144},
            {"\n"},
            {"|", .1024, .2152, .0014, .0071}, {"021000021", .1077, .2100, .0830, .0167}, {"12345678901", .5480, .2243, .1001, .0164},
            {"\n"}};

    @Test
    void onTheRoutingNumberBehindABarIsUnchanged() {
        OwnLabelRule.wrappedLabel(true);
        Outcome off = at(ACH, EntityType.BANK_ROUTING_NUMBER, "021000021");
        OwnLabelRule.wrappedLabelStrayLetter(true);
        assertEquals(off, at(ACH, EntityType.BANK_ROUTING_NUMBER, "021000021"));
    }

    @Test
    void onACompanyIdBehindABarIsUnchanged() {
        OwnLabelRule.wrappedLabel(true);
        Object[][] words = {
                {"Company", .1077, .3000, .0650, .0150}, {"ID", .1767, .3000, .0200, .0150}, {"no.", .2007, .3000, .0250, .0150},
                {"\n"},
                {"|", .1024, .3200, .0014, .0071}, {"1234567890", .1077, .3200, .0900, .0160},
                {"\n"}};
        Outcome off = at(words, EntityType.BANK_ACCOUNT_NUMBER, "1234567890");
        OwnLabelRule.wrappedLabelStrayLetter(true);
        assertEquals(off, at(words, EntityType.BANK_ACCOUNT_NUMBER, "1234567890"));
    }

    @Test
    void onlyOneSingleLetterIsStray() {
        OwnLabelRule.wrappedLabelStrayLetter(true);
        PageWords p = PageWords.fromText("P 1 | AB");
        List<PageWord> w = p.words();
        assertTrue(OwnLabelRule.nothingOrAStrayLetter(List.of(w.get(0))));
        assertFalse(OwnLabelRule.nothingOrAStrayLetter(List.of(w.get(1))), "a digit");
        assertFalse(OwnLabelRule.nothingOrAStrayLetter(List.of(w.get(2))), "a mark");
        assertFalse(OwnLabelRule.nothingOrAStrayLetter(List.of(w.get(3))), "a word");
        assertFalse(OwnLabelRule.nothingOrAStrayLetter(List.of(w.get(0), w.get(0))), "two words");
        OwnLabelRule.wrappedLabelStrayLetter(false);
        assertFalse(OwnLabelRule.nothingOrAStrayLetter(List.of(w.get(0))), "off");
    }
}
