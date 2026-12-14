package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0325 (b): an AI date of birth with no context, on a page that prints the date twice, is judged at every place
 * the date stands (made-up values; text pages, both orders of the copies).
 */
class Task0325AmbiguousDateTest {

    private static PageText page(String text) {
        return new PageText(1, 612, 792, text, List.of(), ExtractionSource.NATIVE_PDF_TEXT, 1.0);
    }

    @Test
    void aDateAlsoPrintedAsTheSigningDateIsNoDateOfBirth_eitherOrder() {
        for (String text : List.of("Date signed: 03/14/2024\nPayment received.\n03/14/2024\n",
                "03/14/2024\nPayment received.\nDate signed: 03/14/2024\n")) {
            PageText page = page(text);
            assertTrue(SensitiveDataDetectionService.labelledOtherwiseElsewhere(page,
                    ValuePlaces.of(text, "03/14/2024")), text);
        }
    }

    @Test
    void aDateWithItsBirthLabelStaysADateOfBirth() {
        String text = "Date of birth: 03/14/1984\nPayment received.\n03/14/1984\n";
        assertFalse(SensitiveDataDetectionService.labelledOtherwiseElsewhere(page(text), ValuePlaces.of(text, "03/14/1984")));
    }
}
