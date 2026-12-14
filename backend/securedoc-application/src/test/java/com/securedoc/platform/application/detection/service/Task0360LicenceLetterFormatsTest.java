package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0360 (trial; ts1w-33's credit application): a licence number of mostly letters (seven letters, three digits, two
 * letters) was dropped as DRIVERS_LICENSE_NUMBER_SHAPE (four digits needed). Made-up values only.
 */
class Task0360LicenceLetterFormatsTest {

    private final SensitiveCandidatePlausibilityPolicy policy = new SensitiveCandidatePlausibilityPolicy();

    @AfterEach
    void off() {
        SensitiveCandidatePlausibilityPolicy.letterFormats(false);
    }

    private SensitiveCandidatePlausibilityPolicy.Evaluation of(EntityType type, String value) {
        return policy.evaluate(type, value, "Driver's License No.: " + value, true, ValidationOutcome.NOT_APPLICABLE);
    }

    @Test
    void offAMostlyLetterLicenceIsDroppedAsBefore() {
        var e = of(EntityType.DRIVERS_LICENSE_NUMBER, "QWERTYZ123AB");
        assertFalse(e.plausible());
        assertEquals("DRIVERS_LICENSE_NUMBER_SHAPE", e.reasonCode());
    }

    @Test
    void onAMostlyLetterLicenceIsPlausible() {
        SensitiveCandidatePlausibilityPolicy.letterFormats(true);
        assertTrue(of(EntityType.DRIVERS_LICENSE_NUMBER, "QWERTYZ123AB").plausible());
        assertTrue(of(EntityType.DRIVERS_LICENSE_NUMBER, "QWERT-YZ-123-AB").plausible(), "with dashes");
    }

    @Test
    void onPassportsStayAsBefore() {
        // C's second look (16:30): the trial is for licences only.
        SensitiveCandidatePlausibilityPolicy.letterFormats(true);
        var e = of(EntityType.PASSPORT_NUMBER, "ABCDE123");
        assertFalse(e.plausible(), "8 characters, 3 digits: still four digits needed");
        assertEquals("PASSPORT_NUMBER_SHAPE", e.reasonCode());
        assertTrue(of(EntityType.PASSPORT_NUMBER, "AB1234567").plausible(), "four digits as before");
    }

    @Test
    void onTooFewDigitsOrCharactersOrOtherKindsStayAsBefore() {
        SensitiveCandidatePlausibilityPolicy.letterFormats(true);
        assertFalse(of(EntityType.DRIVERS_LICENSE_NUMBER, "ABCDEFGH12").plausible(), "2 digits");
        assertFalse(of(EntityType.DRIVERS_LICENSE_NUMBER, "ABCD123").plausible(), "7 characters");
        assertFalse(of(EntityType.DRIVERS_LICENSE_NUMBER, "ABCDEFG.123").plausible(), "only letters, digits, spaces, '-'");
        assertFalse(of(EntityType.BANK_ACCOUNT_NUMBER, "ABCDEFG123").plausible(), "other kinds unchanged");
        assertTrue(of(EntityType.DRIVERS_LICENSE_NUMBER, "D1234567").plausible(), "four digits as before");
    }
}
