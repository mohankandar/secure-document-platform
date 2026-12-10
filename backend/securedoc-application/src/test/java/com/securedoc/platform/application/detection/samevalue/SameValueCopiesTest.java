package com.securedoc.platform.application.detection.samevalue;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0298: every other copy of a found value (synthetic values only). */
class SameValueCopiesTest {

    private static final Predicate<String> SSN_ON = "SSN"::equals;

    private static DetectedEntity found(String text, String value, int page) {
        int start = text.indexOf(value);
        return new DetectedEntity("SSN", page, start, start + value.length(), 0.91, "own-label", "1",
                "LABELLED", "SSN");
    }

    @Test
    void aSecondCopyOnTheSamePageIsAddedWithTheValuesKindReasonAndScore() {
        String text = "SSN: 900-12-3456\nnote 900 12 3456 on file";
        DetectedEntity value = found(text, "900-12-3456", 1);

        List<DetectedEntity> out = SameValueCopies.add(List.of(value), Map.of(1, text), SSN_ON);

        assertEquals(2, out.size());
        assertEquals(value, out.get(0));
        DetectedEntity copy = out.get(1);
        assertEquals("900 12 3456", text.substring(copy.startOffset(), copy.endOffset()));
        assertEquals("SSN", copy.entityType());
        assertEquals(SensitiveDataDetectionPort.SAME_VALUE_DETECTOR, copy.detectorName());
        assertEquals(0.91, copy.confidence());
        assertEquals("LABELLED", copy.reasonCode());
        assertEquals("SSN", copy.labelWords());
    }

    @Test
    void aCopyOnAnotherPageIsAdded() {
        String one = "SSN 900123456";
        String two = "copy: 900-123-456";
        List<DetectedEntity> out = SameValueCopies.add(List.of(found(one, "900123456", 1)),
                Map.of(1, one, 2, two), SSN_ON);
        assertEquals(2, out.size());
        assertEquals(2, out.get(1).pageNumber());
        assertEquals("900-123-456", two.substring(out.get(1).startOffset(), out.get(1).endOffset()));
    }

    @Test
    void partOfALongerWordOrNumberIsNoCopy() {
        String text = "SSN 900123456\nref 9001234567 and A900123456 and 1-900-12-3456 and 900-12-3456-7";
        List<DetectedEntity> out = SameValueCopies.add(List.of(found(text, "900123456", 1)), Map.of(1, text), SSN_ON);
        assertEquals(1, out.size());
    }

    @Test
    void aCopyAcrossALineBreakOrAWideGapIsNoCopy() {
        String text = "SSN 900123456\n900\n123456 and 900   123456";
        List<DetectedEntity> out = SameValueCopies.add(List.of(found(text, "900123456", 1)), Map.of(1, text), SSN_ON);
        assertEquals(1, out.size());
    }

    @Test
    void aShortValueGetsNoCopies() {
        String text = "PIN 12345 and again 12345";
        List<DetectedEntity> out = SameValueCopies.add(List.of(found(text, "12345", 1)), Map.of(1, text), SSN_ON);
        assertEquals(1, out.size());
    }

    @Test
    void aKindThatIsOffGetsNoCopies() {
        String text = "SSN 900123456 and 900123456";
        List<DetectedEntity> out = SameValueCopies.add(List.of(found(text, "900123456", 1)), Map.of(1, text),
                kind -> false);
        assertEquals(1, out.size());
    }

    @Test
    void aPlaceAlreadyFoundIsNotAddedTwice() {
        String text = "SSN 900123456 and 900123456";
        DetectedEntity first = found(text, "900123456", 1);
        int second = text.lastIndexOf("900123456");
        DetectedEntity other = new DetectedEntity("SSN", 1, second, second + 9, 0.5, "rules", "1");
        List<DetectedEntity> out = SameValueCopies.add(List.of(first, other), Map.of(1, text), SSN_ON);
        assertEquals(2, out.size());
    }

    @Test
    void lettersAndCaseAreComparedWithoutPunctuation() {
        String text = "Passport X1234567 and x-123-4567";
        DetectedEntity value = new DetectedEntity("PASSPORT_NUMBER", 1, 9, 17, 0.9, "rules", "1");
        List<DetectedEntity> out = SameValueCopies.add(List.of(value), Map.of(1, text), "PASSPORT_NUMBER"::equals);
        assertEquals(2, out.size());
        assertTrue(text.substring(out.get(1).startOffset(), out.get(1).endOffset()).startsWith("x-"));
    }

    @Test
    void aValueOutsideItsPageTextIsSkipped() {
        DetectedEntity broken = new DetectedEntity("SSN", 1, 5, 500, 0.9, "rules", "1");
        assertEquals(1, SameValueCopies.add(List.of(broken), Map.of(1, "short"), SSN_ON).size());
        DetectedEntity noPage = new DetectedEntity("SSN", 3, 0, 9, 0.9, "rules", "1");
        assertEquals(1, SameValueCopies.add(List.of(noPage), Map.of(1, "900123456"), SSN_ON).size());
    }
}
