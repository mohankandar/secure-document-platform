package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0174 (design chat 19:03): a masked account ("Checking ****1234") is never an account finding. In the 0172 round
 * the account reader took the last four digits after the mask as an account under "Checking" and covered them on three
 * v6 / v6b paystubs (a must-not value). An SSN's last four are unchanged. Made-up values.
 */
class Task0174MaskedAccountTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private String found(String text, String kind) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals(kind)) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
            if (e.reasonCode() != null) b.append('/').append(e.reasonCode());
        }
        return b.toString();
    }

    @Test
    @DisplayName("The paystub's masked account under Checking is no account finding, in any mask spelling")
    void aMaskedAccountIsNeverAnAccountFinding() {
        assertEquals("", found("Direct deposit: Checking ****4417. This statement is not negotiable.",
                "BANK_ACCOUNT_NUMBER"));
        assertEquals("", found("Direct deposit: Checking ***4417. This statement is not negotiable.",
                "BANK_ACCOUNT_NUMBER"), "v6b's three stars");
        assertEquals("", found("Checking account XXXX-4417", "BANK_ACCOUNT_NUMBER"));
        assertEquals("", found("Account number •••• 4417", "BANK_ACCOUNT_NUMBER"));
        assertEquals("", found("Savings ###4417", "BANK_ACCOUNT_NUMBER"));
    }

    @Test
    @DisplayName("A full account number under its label is still covered")
    void aFullAccountIsStillCovered() {
        assertEquals("4410098765", found("Direct deposit: Checking 4410098765. This statement is not negotiable.",
                "BANK_ACCOUNT_NUMBER"));
        // One star alone is no mask (a footnote mark).
        assertEquals("4410098765", found("Account number *4410098765", "BANK_ACCOUNT_NUMBER"));
    }

    @Test
    @DisplayName("An SSN's last four are unchanged")
    void ssnLastFourUnchanged() {
        String page = "SSN XXX-XX-4417 Pay Date 11/14/2026";
        assertEquals("4417", found(page, "SSN"), "the last four, as before 0174");
    }
}
