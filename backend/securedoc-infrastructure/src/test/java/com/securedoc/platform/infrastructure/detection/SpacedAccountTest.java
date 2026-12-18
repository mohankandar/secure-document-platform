package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An account number printed in digit groups with single spaces, in running text after its label: with the switch on
 * the whole run is the account number; off, nothing is found, as before.
 */
class SpacedAccountTest {

    private static String accounts(boolean on, String text) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.spacedAccount(on);
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("BANK_ACCOUNT_NUMBER")) continue;
            if (!b.isEmpty()) b.append(" | ");
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    void aSpacedAccountNumberAfterItsLabelInRunningTextIsFoundWhole() {
        String letter = "The payoff will be drawn from the borrower's checking account 5523 0098 1176 held at Example "
                + "Credit Union on the closing date.";
        assertEquals("", accounts(false, letter));
        assertEquals("5523 0098 1176", accounts(true, letter));
        assertEquals("4402 917 730", accounts(true, "Please wire the funds to account number 4402 917 730 today."));
    }

    @Test
    void anUnbrokenAccountNumberIsFoundAsBeforeEitherWay() {
        String letter = "Please wire the payoff amount to our account 4402917730 at Sample Bank.";
        assertEquals("4402917730", accounts(false, letter));
        assertEquals("4402917730", accounts(true, letter));
    }

    @Test
    void spacedNumbersThatAreNoAccountStayUnfound() {
        assertEquals("", accounts(true, "The account was opened in 2019 and 360 payments were scheduled."));
        assertEquals("", accounts(true, "Questions about your account: call 555 014 2290 today."));
        assertEquals("", accounts(true, "Account balance 1 250 000 as of today."));
        assertEquals("", accounts(true, "Loan reference 5523 0098 1176 is shown above."));
        assertEquals("", accounts(true, "account 123 456"), "under eight digits");
        assertEquals("", accounts(true, "account number 440 291 7730"), "a phone's shape, as an unbroken one");
    }
}
