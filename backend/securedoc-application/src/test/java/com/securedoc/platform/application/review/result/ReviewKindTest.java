package com.securedoc.platform.application.review.result;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0295: true review only where nothing is readable at the place; system review otherwise, and when unsure. */
class ReviewKindTest {

    private static ReviewFoundText at(String text) {
        return new ReviewFoundText(text, "", "");
    }

    @Test
    @DisplayName("true review: the page check found the text unreadable; a label with nothing read after it")
    void trueReview() {
        assertEquals(ReviewKind.TRUE_REVIEW, ReviewKind.of(null, "TEXT_NOT_READABLE", List.of("PAGE_CHECK"), null));
        assertEquals(ReviewKind.TRUE_REVIEW, ReviewKind.of("UNREADABLE_AFTER_LABEL", null, List.of("TEXT"), at("")));
        assertEquals(ReviewKind.TRUE_REVIEW, ReviewKind.of("LABEL_WITHOUT_VALUE", null, List.of("TEXT"), at(" ~ ")));
        assertEquals(ReviewKind.TRUE_REVIEW, ReviewKind.of("UNREADABLE_AFTER_LABEL", null, List.of(), null));
    }

    @Test
    @DisplayName("system review: something readable at the place, vision read it, or any other reason")
    void systemReview() {
        assertEquals(ReviewKind.SYSTEM_REVIEW, ReviewKind.of("UNREADABLE_AFTER_LABEL", null, List.of("TEXT"), at("4l2")),
                "a reader read characters there");
        assertEquals(ReviewKind.SYSTEM_REVIEW, ReviewKind.of("UNREADABLE_AFTER_LABEL", null, List.of("TEXT", "VISION"), at("")),
                "vision read a value there");
        for (String reason : List.of("NO_OWN_LABEL", "STRONG_SHAPE_NO_LABEL", "OTHER_LABEL_CLAIMS", "CHARACTERS_UNSURE",
                "SHAPE_NOT_VALID", "KIND_UNSURE", "KINDS_DISAGREE")) {
            assertEquals(ReviewKind.SYSTEM_REVIEW, ReviewKind.of(reason, null, List.of("TEXT"), at("")), reason);
        }
        assertEquals(ReviewKind.SYSTEM_REVIEW, ReviewKind.of(null, "ITEM_NOT_PLACED", List.of("PAGE_CHECK"), null));
        assertEquals(ReviewKind.SYSTEM_REVIEW, ReviewKind.of(null, null, null, null), "unsure: system");
    }
}
