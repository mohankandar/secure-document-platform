package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0138 (owner 2026-11-30) made a 9xx (ITIN) number an SSN on the rules path. Task 0188 (owner 3 Dec 15:25) replaces
 * it: an ITIN has its own switch and is never an SSN. A 9xx value is found as an ITIN, under an ITIN label, an SSN label
 * or none, as an SSN would be (labelled: covered; unlabelled 3-2-4: a person); the detection service drops it when the
 * entity has ITIN off. Never an SSN finding. Fake values only.
 */
class Task0138ItinAsSsnRulesTest {

    private final LocalRuleBasedDetectionAdapter adapter = new LocalRuleBasedDetectionAdapter();

    @Test
    void labelled9xxIsAnItinNeverAnSsn() {
        for (String text : List.of("Borrower SSN: 912-78-1234", "Social Security Number: 987-65-4320",
                "SSN 912781234", "ITIN: 912-78-1234", "ITIN: 912-65-1234", "Individual Taxpayer ID No. 900-94-5678",
                "Individual Taxpayer Identification Number 900 94 5678", "SSN or ITIN: 912-78-1234")) {
            assertEquals(List.of(), of("SSN", text), text);
            assertTrue(!of("ITIN", text).isEmpty() && of("ITIN", text).stream().allMatch(c -> c >= 0.95), text);
        }
    }

    @Test
    void unlabelled9xxIsAnItinForAPerson() {
        assertEquals(List.of(), of("SSN", "Notes: 912-78-1234"));
        assertTrue(of("ITIN", "Notes: 912-78-1234").stream().allMatch(c -> c < 0.80), "a person decides");
    }

    @Test
    void anotherLabelOwnsA9xxValue() {
        // Under the label of something else a 9xx value is no finding of any kind (task 0188's rule).
        for (String text : List.of("Batch 987-65-4320", "Reference no. 912-78-1234", "Form Reference 912-00-1234")) {
            assertEquals(List.of(), of("SSN", text), text);
            assertEquals(List.of(), of("ITIN", text), text);
        }
    }

    @Test
    void otherAreasAreSsnsNeverItins() {
        assertEquals(List.of(0.95), of("SSN", "ITIN or SSN: 412-55-7531"));
        assertEquals(List.of(), of("ITIN", "ITIN or SSN: 412-55-7531"));
        assertEquals(List.of(), of("ITIN", "Borrower SSN: 512-78-1234"));
    }

    @Test
    void anEinIsStillNeverAnSsn() {
        assertEquals(List.of(), of("SSN", "EIN: 12-3456789"));
        assertEquals(List.of(), of("SSN", "Employer Identification Number 91-2781234"));
    }

    private List<Double> of(String kind, String text) {
        return adapter.detect(List.of(new PageInput(1, text))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).map(DetectedEntity::confidence).toList();
    }
}
