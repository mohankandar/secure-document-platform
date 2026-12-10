package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0313 (b) in the vision path (the final check's and detection's): with {@code securedoc.detection.date-role.enabled}
 * on, a date the model boxed as a licence number is no finding (a date is never one), and a date with a role caption over
 * it is no date of birth either. Off (the default): as before. A made-up ID card's front.
 */
class Task0313VisionDateRoleTest {

    @AfterEach
    void off() {
        VisionFindings.dateRole(false);
    }

    /** The card's front: birth date under its caption, expiry under "Válido hasta / Gültig bis / Geldig tot". */
    private static PageText card() {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        Object[][] rows = {
                {0.30, "Fecha", 0.40, "de", 0.44, "nacimiento", 0.47},
                {0.32, "14.07.1983", 0.40},
                {0.36, "Válido", 0.40, "hasta", 0.45, "/", 0.49, "Gültig", 0.51, "bis", 0.56},
                {0.38, "11.02.2031", 0.40}};
        for (Object[] row : rows) {
            if (!text.isEmpty()) text.append('\n');
            double top = (Double) row[0];
            for (int i = 1; i < row.length; i += 2) {
                if (i > 1) text.append(' ');
                String word = (String) row[i];
                int start = text.length();
                text.append(word);
                spans.add(new TextSpan(start, text.length(), (Double) row[i + 1], top, 0.0075 * word.length(), 0.010, 0.92));
            }
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static final BoundingBox EXPIRY = BoundingBox.of(0.399, 0.379, 0.077, 0.012);
    private static final BoundingBox BIRTH = BoundingBox.of(0.399, 0.319, 0.077, 0.012);

    @Test
    @DisplayName("on: the expiry boxed as a licence number or as a date of birth is no finding")
    void on() {
        VisionFindings.dateRole(true);
        assertTrue(VisionFindings.dateNotOfThisKind(EntityType.DRIVERS_LICENSE_NUMBER, EXPIRY, card(), false, null));
        assertTrue(VisionFindings.dateNotOfThisKind(EntityType.DATE_OF_BIRTH, EXPIRY, card(), false, null));
        assertFalse(VisionFindings.dateNotOfThisKind(EntityType.DATE_OF_BIRTH, BIRTH, card(), false, null),
                "the birth date under its own caption stays the rules'");
    }

    @Test
    @DisplayName("off (the default): as before 0313")
    void offAsBefore() {
        assertFalse(VisionFindings.dateNotOfThisKind(EntityType.DRIVERS_LICENSE_NUMBER, EXPIRY, card(), false, null));
        assertFalse(VisionFindings.dateNotOfThisKind(EntityType.DATE_OF_BIRTH, EXPIRY, card(), false, null));
    }

    @Test
    @DisplayName("on: a check line or a box with more than a date is never dropped by the date role")
    void onlyADate() {
        VisionFindings.dateRole(true);
        assertFalse(VisionFindings.dateNotOfThisKind(EntityType.DRIVERS_LICENSE_NUMBER, EXPIRY, card(), true, null));
        BoundingBox wide = BoundingBox.of(0.399, 0.299, 0.2, 0.09);
        assertFalse(VisionFindings.dateNotOfThisKind(EntityType.DRIVERS_LICENSE_NUMBER, wide, card(), false, null));
    }
}
