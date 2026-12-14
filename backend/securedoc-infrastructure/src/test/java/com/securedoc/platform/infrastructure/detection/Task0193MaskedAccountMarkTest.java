package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0193 (final benchmark, v6-26 paystub): OCR read "Checking ****5205." as "Checking ***\"5205.", one star read as a
 * quotation mark. 0174's mask check needed the mask right before the digits, so the four digits were taken as an
 * account under "Checking" and covered (a must-not value). Made-up values.
 */
class Task0193MaskedAccountMarkTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private String found(String text, String kind) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals(kind)) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    @DisplayName("A mask with a mark OCR read in it is still a mask")
    void aMaskWithAnOcrMarkIsStillAMask() {
        assertEquals("", found("Direct deposit: Checking ***\"5205. This statement is not negotiable.",
                "BANK_ACCOUNT_NUMBER"), "v6-26 as OCR read it");
        assertEquals("", found("Direct deposit: Checking ***'5205.", "BANK_ACCOUNT_NUMBER"));
    }

    @Test
    @DisplayName("A quotation mark alone is no mask; a full account is still covered")
    void aMarkAloneIsNoMask() {
        assertEquals("4410098765", found("Direct deposit: Checking \"4410098765\".", "BANK_ACCOUNT_NUMBER"));
        assertEquals("4410098765", found("Direct deposit: Checking 4410098765.", "BANK_ACCOUNT_NUMBER"));
    }
}
