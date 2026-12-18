package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An account number with letters among its digits, under its own account label: with the switch on it is found whole;
 * off, it is not found, or only its first digits are.
 */
class AccountWithLettersTest {

    private static String accounts(boolean on, String text) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.accountWithLetters(on);
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("BANK_ACCOUNT_NUMBER")) continue;
            if (!b.isEmpty()) b.append(" | ");
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    void anAccountWithLettersUnderItsLabelIsFoundWhole() {
        for (String value : List.of("AB4402917730", "4402917730A", "CHK-4402917730", "0044A02917730", "12A45B78C9",
                "GB29NWBK60161331926819")) {
            String text = "STATEMENT\nAccount No. " + value + "\nStatement period 11/01/2026 - 11/30/2026";
            assertEquals("", accounts(false, text), value);
            assertEquals(value, accounts(true, text), value);
        }
    }

    @Test
    void anAccountWithLettersInItsMiddleIsCoveredWholeNotOnlyItsFirstDigits() {
        String text = "Account No. 44029-AB-17730";
        assertEquals("44029", accounts(false, text));
        assertTrue(accounts(true, text).contains("44029-AB-17730"), accounts(true, text));
    }

    @Test
    void anAccountTheLettersRuleCannotTakeWholeIsStillCoveredAsDigits() {
        for (String text : List.of("Account No. 4402917730--CHK", "Account No. 4402917730-CHK-01-AB-X",
                "Account No. 4402917730-ABc")) {
            assertEquals("4402917730", accounts(false, text), text);
            assertEquals("4402917730", accounts(true, text), text);
        }
    }

    @Test
    void lettersAndDigitsWithoutAnAccountLabelOrWithFewDigitsAreNoAccount() {
        assertEquals("", accounts(true, "Invoice No. INV-4402917730 is due."), "another label");
        assertEquals("", accounts(true, "Model SB4402917730 replaced the old unit."));
        assertEquals("", accounts(true, "Account No. W2-2026 is filed."), "fewer than six digits");
        assertFalse(OwnLabelRuleReader.withLettersAndDigits("ABCDEF"));
        assertFalse(OwnLabelRuleReader.withLettersAndDigits("12345678"), "digits only are the plain rule's");
        assertTrue(OwnLabelRuleReader.withLettersAndDigits("CHK-4402917730"));
    }
}
