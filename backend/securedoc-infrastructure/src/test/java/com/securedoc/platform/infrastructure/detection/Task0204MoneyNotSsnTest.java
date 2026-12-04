package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0204 (C's R5 from 0201; v6b-26 bank statement): the OCR rules joined two money amounts in one row,
 * "380.93 7,480.66" (OCR dropping the comma), into an SSN shape and held it for a person. A money amount (a two-digit
 * decimal part, or a thousands comma) is never joined into an SSN shape; a plain 9-digit, dashed or spaced SSN is
 * unchanged. Made-up values.
 */
class Task0204MoneyNotSsnTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private String found(String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("SSN")) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
            if (e.reasonCode() != null) b.append('/').append(e.reasonCode());
        }
        return b.toString();
    }

    @Test
    void twoAmountsInABankStatementRowAreNoSsn() {
        assertEquals("", found("12/03 ACH DEBIT UTILITY 380.93 7480.66"), "the comma OCR dropped");
        assertEquals("", found("12/03 ACH DEBIT UTILITY 380.93 7,480.66"));
        assertEquals("", found("Deposit 412.55 7531.20"));
    }

    @Test
    void anAmountBeforeOrAfterTheShapeIsNoSsn() {
        assertEquals("", found("Balance 1,412 55 7531"), "a thousands comma before the first group");
        assertEquals("", found("Totals 412 55 7531.20"), "a decimal part after the last group");
        assertEquals("", found("Totals 412 55 7531,000"), "a thousands group after the last group");
    }

    @Test
    void aRealSsnShapeIsStillFound() {
        assertEquals("412-55-7531/STRONG_SHAPE_NO_LABEL", found("Notes 412-55-7531"), "dashed, no label: a person");
        assertEquals("412 55 7531/STRONG_SHAPE_NO_LABEL", found("Notes 412 55 7531"), "spaced, no label: a person");
        assertEquals("412-55-7531", found("SSN 412-55-7531"), "labelled: covered");
        assertEquals("412.55.7531", found("SSN 412.55.7531"), "dots throughout: an SSN written with dots");
        assertEquals("412-55-7531", found("SSN 412-55-7531."), "a sentence's full stop is no decimal part");
        assertEquals("412557531", found("SSN 412557531"), "nine digits together");
    }
}
