package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.service.ValueShapes;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Working-10 leak (round 20261214-143134, ts1w-33's credit application): a Washington driver's licence under its own
 * label was left readable. Its old form ("SMITHJD123AB": 5 letters of the last name, 2 initials, 3 digits, 2 check
 * characters) has only 3 digits, and every licence check wanted 4 or more. Values made up.
 */
class WashingtonLicenceTest {

    private static String licences(String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : new LocalRuleBasedDetectionAdapter().detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("DRIVERS_LICENSE_NUMBER")) continue;
            if (!b.isEmpty()) b.append(" | ");
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    @DisplayName("the credit application's line: a Washington licence under its own label is covered")
    void theCreditApplicationLine() {
        assertEquals("SMITHJD123AB", licences("Driver's License No.: SMITHJD123AB"));
    }

    @Test
    @DisplayName("a short last name padded with '*', and the 2018 form WDL + 9")
    void paddedAndNewForm() {
        assertEquals("DOE**JD123AB", licences("Driver's License No.: DOE**JD123AB"));
        assertEquals("WDLAB12CD34E", licences("Driver License #: WDLAB12CD34E"));
    }

    @Test
    @DisplayName("with no licence label, the shape alone is never a licence")
    void noLabelNoLicence() {
        assertEquals("", licences("Reference: SMITHJD123AB"));
        assertEquals("", licences("Model SMITHJD123AB shipped"));
    }

    @Test
    @DisplayName("near shapes are not Washington's: 6 letters, 4 digits after 7 letters, 13 characters")
    void nearShapes() {
        assertFalse(ValueShapes.washingtonLicence("SMITHJ123AB"));
        assertFalse(ValueShapes.washingtonLicence("SMITHJDA23AB"));
        assertFalse(ValueShapes.washingtonLicence("SMITHJD123ABC"));
        assertFalse(ValueShapes.washingtonLicence("*MITHJD123AB"), "never starts with a pad");
        assertTrue(ValueShapes.washingtonLicence("SMITHJD123AB"));
    }

    @Test
    @DisplayName("the shape check calls it a valid licence; a passport of the same text is not")
    void shapeCheck() {
        LocalDate today = LocalDate.of(2026, 12, 14);
        assertEquals(ValueShapes.Shape.VALID, ValueShapes.of(EntityType.DRIVERS_LICENSE_NUMBER, "SMITHJD123AB", today));
        assertEquals(ValueShapes.Shape.DAMAGED, ValueShapes.of(EntityType.PASSPORT_NUMBER, "SMITHJD123AB", today));
    }

    @Test
    @DisplayName("licences of the other formats are found as before")
    void otherFormatsUnchanged() {
        assertEquals("D1234567", licences("Driver's License No.: D1234567"));
        assertEquals("123456789", licences("Driver's License No.: 123456789"));
    }
}
