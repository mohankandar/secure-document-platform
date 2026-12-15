package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingPlacement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0377 (spec DOB-ADR-003; PoC {@code queue/docs/0377-poc}): the OCR field guard's date of birth, unreadable under a
 * clear label and boxed at the value's own words or at the field's ink ({@code UNREADABLE_AFTER_LABEL}), is covered at
 * that box with the switch on (no reason for a person, so the confidence policy confirms it). The guessed field area,
 * no place, and other kinds stay with a person. Made-up page.
 */
class Task0377UnreadableDateOfBirthTest {

    private static final String TEXT = "Date of Birth 0?/1?/19?5";

    private static PageText page() {
        return new PageText(1, 612, 792, TEXT, List.of(
                new TextSpan(0, 4, 0.10, 0.30, 0.04, 0.014, 0.95),
                new TextSpan(5, 7, 0.145, 0.30, 0.02, 0.014, 0.95),
                new TextSpan(8, 13, 0.17, 0.30, 0.05, 0.014, 0.95),
                new TextSpan(14, 24, 0.24, 0.30, 0.09, 0.014, 0.31)), ExtractionSource.OCR, 0.6);
    }

    private static FindingPlacements.Placed atItsWords() {
        return FindingPlacements.ofUnsureField(page(), 1, 14, 24, 0, 13);
    }

    @Test
    void theValueBoxedAtItsOwnWordsIsCoveredThere() {
        FindingPlacements.Placed placed = atItsWords();
        assertEquals(FindingPlacement.UNREADABLE_AFTER_LABEL, placed.placement().reason());
        assertEquals(FindingPlacement.UNREADABLE_AFTER_LABEL,
                SensitiveDataDetectionService.unreadableDateOfBirthCovered(false, EntityType.DATE_OF_BIRTH, placed).reason(),
                "switch off: a person");
        FindingPlacement on = SensitiveDataDetectionService.unreadableDateOfBirthCovered(true, EntityType.DATE_OF_BIRTH,
                placed);
        assertNull(on.reason(), "switch on: covered without a person");
        org.junit.jupiter.api.Assertions.assertFalse(com.securedoc.platform.domain.business.RedactionCatalog.alwaysReviewed()
                .contains(EntityType.DATE_OF_BIRTH), "the confidence policy may confirm a date of birth");
        assertEquals(placed.placement().how(), on.how());
        assertEquals(placed.placement().reader(), on.reader());
    }

    @Test
    void theInkOfABlankReadFieldIsCoveredThere() {
        FindingPlacements.Placed placed = FindingPlacements.ofUnsureField(page(), 1, -1, -1, 0, 13,
                FindingLocation.BoundingBox.of(0.24, 0.29, 0.10, 0.02));
        assertEquals(FindingPlacement.UNREADABLE_AFTER_LABEL, placed.placement().reason());
        assertNull(SensitiveDataDetectionService.unreadableDateOfBirthCovered(true, EntityType.DATE_OF_BIRTH, placed)
                .reason());
    }

    @Test
    void aGuessedFieldAreaNoPlaceAndOtherKindsStayWithAPerson() {
        FindingPlacements.Placed guessed = FindingPlacements.ofUnsureField(page(), 1, -1, -1, 0, 13);
        assertEquals(FindingPlacement.LABEL_WITHOUT_VALUE, guessed.placement().reason());
        assertEquals(FindingPlacement.LABEL_WITHOUT_VALUE, SensitiveDataDetectionService
                .unreadableDateOfBirthCovered(true, EntityType.DATE_OF_BIRTH, guessed).reason());
        FindingPlacements.Placed nowhere = FindingPlacements.ofUnsureField(null, 1, -1, -1, -1, -1);
        assertEquals(FindingPlacement.NO_PLACE, SensitiveDataDetectionService
                .unreadableDateOfBirthCovered(true, EntityType.DATE_OF_BIRTH, nowhere).reason());
        assertEquals(FindingPlacement.UNREADABLE_AFTER_LABEL, SensitiveDataDetectionService
                .unreadableDateOfBirthCovered(true, EntityType.SSN, atItsWords()).reason());
    }
}
