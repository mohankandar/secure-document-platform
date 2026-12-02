package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0138 (owner 2026-11-30): a 9xx (ITIN) number counts as an SSN on the rules path. Labelled: redacted
 * automatically; unlabelled: recognised by its shape like any other SSN. The never-issued values stay as decided in
 * task 0130. Fake values only.
 */
class Task0138ItinAsSsnRulesTest {

    private final LocalRuleBasedDetectionAdapter adapter = new LocalRuleBasedDetectionAdapter();

    @Test
    void labelled9xxIsCoveredLikeAnySsn() {
        assertEquals(List.of(0.95), ssn("Borrower SSN: 912-78-1234"));
        assertEquals(List.of(0.95), ssn("Social Security Number: 987-65-4320"));
        assertEquals(List.of(0.95), ssn("SSN 912781234"), "nine digits right after the label");
    }

    @Test
    void anItinLabelIsTheValuesSsnLabel() {
        assertEquals(List.of(0.95), ssn("ITIN: 912-78-1234"));
        assertEquals(List.of(0.95), ssn("ITIN: 912-65-1234"), "group outside the ITIN ranges: still an SSN");
        assertEquals(List.of(0.95), ssn("Individual Taxpayer ID No. 900-94-5678"));
        assertEquals(List.of(0.95), ssn("Individual Taxpayer Identification Number 900 94 5678"));
    }

    @Test
    void unlabelled9xxIsFoundByItsShape() {
        // Task 0162 (D3): found by its shape, but with no label a person decides (was covered at 0.90).
        assertEquals(List.of(0.70), ssn("Notes: 912-78-1234"), "ITIN groups: was skipped before 0138");
        assertEquals(List.of(0.70), ssn("Notes: 987-65-4320"), "other groups: was not found before 0138");
    }

    @Test
    void anotherLabelStillSendsItToAPerson() {
        assertEquals(List.of(0.70), ssn("Batch 987-65-4320"));
        assertEquals(List.of(0.70), ssn("Reference no. 912-78-1234"));
    }

    @Test
    void neverIssuedValuesStayAsDecided() {
        // Group 00 or serial 0000 in a 9xx area: never issued (task 0130); under a business label dropped. Task 0162
        // (D10): labelled, covered whatever its range (was 0.75).
        assertEquals(List.of(0.95), ssn("SSN: 912-00-1234"));
        assertEquals(List.of(0.95), ssn("SSN: 912-78-0000"));
        assertEquals(List.of(), ssn("Form Reference 912-00-1234"));
        assertEquals(List.of(), ssn("Notes: 912-00-1234"));
    }

    @Test
    void anEinIsStillNeverAnSsn() {
        assertEquals(List.of(), ssn("EIN: 12-3456789"));
        assertEquals(List.of(), ssn("Employer Identification Number 91-2781234"));
    }

    private List<Double> ssn(String text) {
        return adapter.detect(List.of(new PageInput(1, text))).entities().stream()
                .filter(e -> e.entityType().equals("SSN")).map(DetectedEntity::confidence).toList();
    }
}
