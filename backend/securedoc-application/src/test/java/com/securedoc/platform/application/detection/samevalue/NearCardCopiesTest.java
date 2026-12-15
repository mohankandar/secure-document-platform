package com.securedoc.platform.application.detection.samevalue;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0380 (ts1w-13, task 0389): a card printed upright under its label and again sideways in the margin, the margin copy
 * read with one digit wrong and a colon. Made-up values (a public test card number).
 */
class NearCardCopiesTest {

    private static final String CARD = "3782 822463 10005";
    private static final String HEAD = "Card on file: credit card " + CARD + " on 05/16\n";

    private static DetectedEntity card(String text, String reason, String label) {
        int start = text.indexOf(CARD);
        return new DetectedEntity("CREDIT_CARD_NUMBER", 1, start, start + CARD.length(), 0.95, "own-label-rule", "1",
                reason, label);
    }

    private static List<DetectedEntity> copies(String text, DetectedEntity... found) {
        List<DetectedEntity> out = NearCardCopies.add(List.of(found), Map.of(1, text));
        return out.subList(found.length, out.size());
    }

    private static String at(String text, DetectedEntity e) {
        return text.substring(e.startOffset(), e.endOffset());
    }

    @Test
    void theMarginCopyReadWithOneDigitWrongAndAColonIsTheCard() {
        String text = HEAD + "card\n2782\n822463:\n10005\nSigned";
        List<DetectedEntity> added = copies(text, card(text, null, "card"));
        assertEquals(1, added.size(), added.toString());
        DetectedEntity copy = added.get(0);
        assertEquals("2782\n822463:\n10005", at(text, copy));
        assertEquals("CREDIT_CARD_NUMBER", copy.entityType());
        assertEquals(SensitiveDataDetectionPort.NEAR_CARD_COPY_DETECTOR, copy.detectorName());
        assertNull(copy.reasonCode());
        assertEquals("card", copy.labelWords());
    }

    @Test
    void aCopyOnOneLineWithDashesIsTheCardToo() {
        String text = HEAD + "ref 3782-822463-10095 kept";
        assertEquals(List.of("3782-822463-10095"),
                copies(text, card(text, null, "card")).stream().map(e -> at(text, e)).toList());
    }

    @Test
    void twoDigitsDifferentIsAnotherNumber() {
        String text = HEAD + "2782 822463 10006";
        assertEquals(List.of(), copies(text, card(text, null, "card")));
    }

    @Test
    void anotherDigitCountIsAnotherNumber() {
        String text = HEAD + "2782 822463 100051 and 782 822463 10005";
        assertEquals(List.of(), copies(text, card(text, null, "card")));
    }

    @Test
    void aCardAPersonDecidesOrWithNoLabelGivesNoCopy() {
        String text = HEAD + "2782 822463 10005";
        assertEquals(List.of(), copies(text, card(text, "LABEL_NOT_RECOGNISED", null)));
        assertEquals(List.of(), copies(text, card(text, null, null)));
        assertEquals(List.of(), copies(text, card(text, null, " ")));
    }

    @Test
    void anotherKindOneDigitOffGivesNoCopy() {
        String text = "Account 378282246310005\nmargin 278282246310005";
        int start = text.indexOf("378282246310005");
        DetectedEntity account = new DetectedEntity("BANK_ACCOUNT_NUMBER", 1, start, start + 15, 0.95, "own-label-rule",
                "1", null, "Account");
        assertEquals(List.of(), copies(text, account));
    }

    @Test
    void theExactCopyIsLeftToSameValueAndAPartOfALongerNumberIsNoCopy() {
        String text = HEAD + "copy " + CARD + "\nref 2782 822463 10005-77 and 9-2782 822463 10005 and 2782 822463 10005.4";
        assertEquals(List.of(), copies(text, card(text, null, "card")));
    }

    @Test
    void aCopyTouchingAValueAlreadyFoundIsNotAdded() {
        String text = HEAD + "2782 822463 10005";
        int start = text.lastIndexOf("822463");
        DetectedEntity other = new DetectedEntity("PHONE_NUMBER", 1, start, start + 6, 0.9, "x", "1");
        assertEquals(List.of(), copies(text, card(text, null, "card"), other));
    }

    @Test
    void aCopyOnAnotherPageIsNotLookedFor() {
        String text = HEAD;
        List<DetectedEntity> out = NearCardCopies.add(List.of(card(text, null, "card")),
                Map.of(1, text, 2, "2782 822463 10005"));
        assertEquals(1, out.size());
    }
}
