package com.securedoc.platform.api.controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fewer record years that would erase anything now are saved only after the Business admin confirmed it, on the server
 * too: a client that skips the screen's confirmation is refused.
 */
class RecordRetentionConfirmationTest {

    @Test
    void fewerYearsThatEraseSomethingNeedTheConfirmation() {
        assertTrue(RecordRetentionController.mustConfirm(7, 2, 3, 0, 0, false));
        assertTrue(RecordRetentionController.mustConfirm(7, 2, 0, 120, 0, false));
        assertTrue(RecordRetentionController.mustConfirm(7, 2, 0, 0, 4, false));
        assertFalse(RecordRetentionController.mustConfirm(7, 2, 3, 120, 4, true));
    }

    @Test
    void moreYearsTheSameYearsOrFewerThatEraseNothingNeedNone() {
        assertFalse(RecordRetentionController.mustConfirm(7, 10, 3, 120, 4, false));
        assertFalse(RecordRetentionController.mustConfirm(7, 7, 3, 120, 4, false));
        assertFalse(RecordRetentionController.mustConfirm(7, 2, 0, 0, 0, false));
    }
}
