package com.securedoc.platform.application.review;

import com.securedoc.platform.domain.finding.FindingPlacement;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0303: the shared Review reasons (moved from CaseFinishedLine, whose tests still run through it) and their words. */
class ReviewReasonsTest {

    private static ReviewReasons.Waiting waiting(String kind, String detector, String version, String reason, String reader) {
        return new ReviewReasons.Waiting(kind, detector, version, reason, reader);
    }

    @Test
    void oneItemGivesTheSameCodesAsTheCaseLine() {
        assertEquals(List.of("FINAL_CHECK:SSN", "FINAL_CHECK:UNREAD"),
                ReviewReasons.of(waiting("UNREAD_PAGE", "final-check", "SSN,UNREAD", null, null)));
        assertEquals(List.of("SECOND_CHECK:CREDIT_CARD_NUMBER"),
                ReviewReasons.of(waiting("UNREAD_PAGE", "second-check", "CREDIT_CARD_NUMBER", null, null)));
        assertEquals(List.of("PAGE_CHECK:TEXT_NOT_READABLE"),
                ReviewReasons.of(waiting("UNREAD_PAGE", "vision-page-check", "TEXT_NOT_READABLE", "TEXT_NOT_READABLE", "PAGE_CHECK")));
        assertEquals(List.of("PAGE_CHECK:UNREAD"), ReviewReasons.of(waiting("UNREAD_PAGE", "x", "LV-REV-006", "LV-REV-006", "PAGE_CHECK")),
                "an LV code is not a code word here: the fixed word");
        assertEquals(List.of("NO_PLACE_FOUND:DATE_OF_BIRTH"),
                ReviewReasons.of(waiting("DATE_OF_BIRTH", "ocr", "1", FindingPlacement.NO_PLACE, "OCR")));
        assertEquals(List.of("PERSON:SSN"), ReviewReasons.of(waiting("SSN", "x", "1", "free text 123-45-6789", "OCR")),
                "free text never passes: the fixed word");
        assertEquals(List.of("VISION_SCORE:SSN"), ReviewReasons.of(waiting("SSN", "vision", "v2", null, "VISION")));
        assertEquals(List.of("LOW_CONFIDENCE:BANK_ACCOUNT_NUMBER"),
                ReviewReasons.of(waiting("BANK_ACCOUNT_NUMBER", "local", "1", null, "PDF_TEXT")));
    }

    @Test
    void onlyCausesThatMeanThePageCouldNotBeReadAreUnreadable() {
        assertTrue(ReviewReasons.unreadable("PAGE_CHECK:UNREAD"));
        assertTrue(ReviewReasons.unreadable("PAGE_CHECK:TEXT_NOT_READABLE"));
        assertTrue(ReviewReasons.unreadable("PAGE_CHECK:READ_IN_PART"));
        assertTrue(ReviewReasons.unreadable("FINAL_CHECK:UNREAD"));
        assertTrue(ReviewReasons.unreadable("SECOND_CHECK:UNREAD"));
        assertFalse(ReviewReasons.unreadable("PAGE_CHECK:ITEM_NOT_PLACED"), "seen, not placed: a decision");
        assertFalse(ReviewReasons.unreadable("PAGE_CHECK:AI_EMPTY_WITH_INSTRUCTIONS"));
        assertFalse(ReviewReasons.unreadable("PAGE_CHECK:VISION_OFF"), "a setting, not the page");
        assertFalse(ReviewReasons.unreadable("FINAL_CHECK:SSN"));
        assertFalse(ReviewReasons.unreadable("LOW_CONFIDENCE:SSN"));
        assertFalse(ReviewReasons.unreadable(null));
    }

    @Test
    void everyReasonCodeTheProductGivesHasWords() throws IllegalAccessException {
        List<String> codes = new ArrayList<>();
        for (Field f : FindingPlacement.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == String.class) codes.add(f.get(null) + ":SSN");
        }
        assertTrue(codes.size() >= 10, "the placement reasons: " + codes);
        for (String cause : ReviewReasonWords.PAGE_CHECK.keySet()) codes.add("PAGE_CHECK:" + cause);
        for (String cause : List.of("UNREAD", "TEXT_NOT_READABLE", "READ_IN_PART", "ITEM_NOT_PLACED", "VISION_OFF",
                "GROUP_INCOMPLETE", "AI_ANSWER_NOT_USABLE", "AI_NOT_CONFIGURED",
                com.securedoc.platform.application.detection.service.EmptyAnswerCheck.LONG_PAGE,
                com.securedoc.platform.application.detection.service.EmptyAnswerCheck.INSTRUCTIONS)) {
            codes.add("PAGE_CHECK:" + cause);
        }
        codes.addAll(List.of("FINAL_CHECK:SSN", "FINAL_CHECK:UNREAD", "SECOND_CHECK:CREDIT_CARD_NUMBER",
                "SECOND_CHECK:UNREAD", "VISION_SCORE:SSN", "LOW_CONFIDENCE:DATE_OF_BIRTH", "PERSON:SSN", "FIELD_CHECK",
                "FIELD_CHECK:DIFFERENT", "FIELD_CHECK:CLOSE_UNCONFIRMED"));
        for (String code : codes) {
            assertTrue(ReviewReasonWords.known(code), code + " has words: " + ReviewReasonWords.words(code));
            assertFalse(ReviewReasonWords.words(code).contains("_"), code + " reads as words");
        }
        assertFalse(ReviewReasonWords.known("PAGE_CHECK:SOMETHING_NEW"), "an unknown cause shows its code");
    }

    @Test
    void wordsReadAsASentence() {
        assertEquals("not sure it is a date of birth", ReviewReasonWords.words("LOW_CONFIDENCE:DATE_OF_BIRTH"));
        assertEquals("the second check found a credit card number",
                ReviewReasonWords.words("SECOND_CHECK:CREDIT_CARD_NUMBER"));
        assertEquals("the final check found a Social Security Number still readable",
                ReviewReasonWords.words("FINAL_CHECK:SSN"));
        assertEquals("not sure it is an ITIN", ReviewReasonWords.words("LOW_CONFIDENCE:ITIN"));
    }

    @Test
    void anItemTheVisionModelCouldNotPlaceReadsAsPlaceUnknownAsOnTheReviewScreen() {
        assertEquals("something sensitive was seen on the page, but its place is unknown",
                ReviewReasonWords.words("PAGE_CHECK:ITEM_NOT_PLACED"));
    }
}
