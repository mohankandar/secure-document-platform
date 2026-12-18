package com.securedoc.platform.domain.find;

import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.find.FindResult.Seen;
import com.securedoc.platform.domain.find.FindResult.Source;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.DocumentId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** FindResult holds places, outcomes and codes, never a value; the same values seen give an equal result. */
class FindResultTest {
    private static final DocumentId DOCUMENT = DocumentId.generate();
    private static final Seen COVERED = new Seen(1, EntityType.SSN, new BoundingBox(0.1, 0.2, 0.1, 0.02),
            Outcome.COVER, null, Source.RULE, false);
    private static final Seen ROUTING = new Seen(1, EntityType.SSN, new BoundingBox(0.1, 0.5, 0.1, 0.02),
            Outcome.VISIBLE, "OTHER_LABEL_CLAIMS", Source.RULE, false);
    private static final Seen ASKED = new Seen(2, EntityType.DATE_OF_BIRTH, null, Outcome.PERSON, "CHARACTERS_UNSURE",
            Source.VISION, false);

    @Test
    void theOrderSeenDoesNotChangeTheResult() {
        FindResult one = new FindResult(DOCUMENT, "2026.12.2", Map.of("DECISION_TABLE", "1"), List.of(ASKED, ROUTING, COVERED));
        FindResult two = new FindResult(DOCUMENT, "2026.12.2", Map.of("DECISION_TABLE", "1"), List.of(COVERED, ASKED, ROUTING));
        assertEquals(one, two);
        assertEquals(List.of(COVERED, ROUTING, ASKED), one.seen());
    }

    @Test
    void boxesDifferingOnlyInSizeAreOrderedTheSameWhicheverCameFirst() {
        Seen narrow = new Seen(1, EntityType.SSN, new BoundingBox(0.1, 0.2, 0.1, 0.02), Outcome.COVER, null,
                Source.RULE, false);
        Seen wide = new Seen(1, EntityType.SSN, new BoundingBox(0.1, 0.2, 0.3, 0.02), Outcome.COVER, null,
                Source.RULE, false);
        Seen tall = new Seen(1, EntityType.SSN, new BoundingBox(0.1, 0.2, 0.1, 0.05), Outcome.COVER, null,
                Source.RULE, false);
        assertEquals(new FindResult(DOCUMENT, "1", Map.of(), List.of(narrow, wide, tall)),
                new FindResult(DOCUMENT, "1", Map.of(), List.of(tall, wide, narrow)));
    }

    @Test
    void countsPerKindPageAndOutcome() {
        FindResult result = new FindResult(DOCUMENT, null, null, List.of(COVERED, ROUTING, ASKED));
        assertEquals(Map.of(1, Map.of(Outcome.COVER, 1, Outcome.VISIBLE, 1)), result.counts().get(EntityType.SSN));
        assertEquals(1, result.count(EntityType.DATE_OF_BIRTH, Outcome.PERSON));
        assertEquals(0, result.count(EntityType.SSN, Outcome.PERSON));
    }

    /** Nothing read from a page fits where a code or a version goes. */
    @Test
    void aValueCanNotBeCarriedInACodeOrAVersion() {
        for (String notACode : List.of("123-45-6789", "SSN 123456789", "ssn", "OTHER LABEL", "")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Seen(1, EntityType.SSN, null, Outcome.VISIBLE, notACode, Source.RULE, false), notACode);
        }
        assertThrows(IllegalArgumentException.class,
                () -> new FindResult(DOCUMENT, "list 123-45-6789", Map.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new FindResult(DOCUMENT, null, Map.of("OCR", "4111 1111 1111 1111"), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new FindResult(DOCUMENT, null, Map.of("ocr engine", "5.4"), List.of()));
    }

    @Test
    void aValueLeftVisibleSaysWhy() {
        assertThrows(IllegalArgumentException.class,
                () -> new Seen(1, EntityType.SSN, null, Outcome.VISIBLE, null, Source.RULE, false));
        assertThrows(IllegalArgumentException.class,
                () -> new Seen(0, EntityType.SSN, null, Outcome.COVER, null, Source.RULE, false));
    }

    @Test
    void theSearchRecordChangesNothingElseAndCountsInEquality() {
        FindResult plain = new FindResult(DOCUMENT, "1", Map.of(), List.of(COVERED, ASKED));
        java.util.UUID record = java.util.UUID.fromString("3f2b8c1e-0a4d-4e7b-9c61-5d2e8f0a1b37");
        FindResult recorded = plain.withSearchRecord(record);
        assertEquals(record, recorded.searchRecord());
        assertEquals(plain.seen(), recorded.seen());
        assertEquals(plain.versions(), recorded.versions());
        assertEquals(null, plain.searchRecord());
        org.junit.jupiter.api.Assertions.assertNotEquals(plain, recorded);
        assertThrows(NullPointerException.class, () -> plain.withSearchRecord(null));
    }
}
