package com.securedoc.platform.application.detection.decide.shapes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Made-up test card numbers. */
class CardCheckTest {

    @Test
    void aCardWhoseDigitsSumRightPasses() {
        assertTrue(CardCheck.passes("4111111111111111"));
        assertTrue(CardCheck.passes("378282246310005"));
        assertTrue(CardCheck.passes("6011111111111117"));
    }

    @Test
    void oneDigitWrongFails() {
        assertFalse(CardCheck.passes("4111111111111112"));
        assertFalse(CardCheck.passes("378282246310006"));
    }

    @Test
    void anythingButDigitsFails() {
        assertFalse(CardCheck.passes("41111a1111111111"));
        assertFalse(CardCheck.passes("4111 1111 1111 1111"));
        assertFalse(CardCheck.passes(""));
        assertFalse(CardCheck.passes(null));
    }
}
