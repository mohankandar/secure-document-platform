package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (ts1w-39's faxed points contract, round 20261214-173538): the column header "Social-Security #" stands over the SSN
 * and "Mobile" (the next field's caption) under it. The OCR reads the header as one hyphened word, so no label phrase
 * matched it and "Mobile" claimed the SSN (OTHER_LABEL_CLAIMS). With {@code securedoc.detection.hyphen-label-words.enabled}
 * on, the word reads as "Social" and "Security". The boxes are the page's; the values are made up.
 */
class HyphenLabelWordsTest {

    @AfterEach
    void off() {
        PageWords.hyphenLabelWords(false);
    }

    /** {text, left, top, width, height} per word; rows end with "\n". */
    private static final Object[][] WORDS = {
            {"Member", .0930, .2752, .0508, .0128}, {"Social-Security", .5743, .2752, .1193, .0140}, {"#", .6872, .2764, .0160, .0107},
            {"\n"},
            {"Pat", .0930, .2959, .0300, .0136}, {"Sample", .1290, .2959, .0600, .0136}, {"987", .5743, .2959, .0300, .0136},
            {"65-4323.", .6075, .2959, .0668, .0136},
            {"\n"},
            {"Birthdate", .0930, .3194, .0695, .0095}, {"Mobile", .5743, .3174, .0497, .0136},
            {"\n"}};

    private static Evidence evidence() {
        StringBuilder text = new StringBuilder();
        List<PageWord> words = new ArrayList<>();
        for (Object[] w : WORDS) {
            String t = (String) w[0];
            if (t.equals("\n")) {
                text.setLength(text.length() - 1);
                text.append('\n');
                continue;
            }
            int start = text.length();
            text.append(t).append(' ');
            words.add(new PageWord(t, start, start + t.length(), (double) w[1], (double) w[2], (double) w[3], (double) w[4], 1.0));
        }
        String page = text.toString();
        int at = page.indexOf("987 65-4323");
        return OwnLabelRule.evidence(EntityType.SSN, ValueShape.STRONG, PageWords.placed(page, words),
                ValuePlace.ofText(at, at + 11), false);
    }

    @Test
    void offMobileClaimsItAsBefore() {
        Evidence e = evidence();
        assertNull(e.ownLabel(), e.toString());
        assertNotNull(e.otherLabel(), e.toString());
    }

    @Test
    void onTheHeaderIsTheSsnsOwnLabel() {
        PageWords.hyphenLabelWords(true);
        Evidence e = evidence();
        assertNotNull(e.ownLabel(), e.toString());
        assertEquals(EntityType.SSN, e.ownLabel().kind());
    }

    @Test
    void onAWordWithADigitIsNeverSplitNorOneThatHoldsNoLabel() {
        PageWords.hyphenLabelWords(true);
        assertEquals(List.of("Ref", "A-12-B", "and", "co-borrower", "Mary-Jane"),
                PageWords.fromText("Ref A-12-B and co-borrower Mary-Jane").words().stream().map(PageWord::text).toList());
    }

    /** C's look 12:55: the pack's own hyphened label words keep matching as written. */
    @Test
    void onThePacksHyphenedLabelsStillLabel() {
        PageWords.hyphenLabelWords(true);
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 14);
        String dob = "D-O-B 01/02/1980";
        assertTrue(OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromText(dob),
                ValuePlace.ofText(6, 16), today).covers(), "D-O-B");
        String score = "Pre-screen score 712";
        assertTrue(OwnLabelRule.evaluate(EntityType.CREDIT_SCORE, PageWords.fromText(score),
                ValuePlace.ofText(17, 20), today).covers(), "pre-screen score");
        assertEquals(List.of("D-O-B", "01/02/1980"),
                PageWords.fromText(dob).words().stream().map(PageWord::text).toList());
    }
}
