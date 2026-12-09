package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0313 (a) (design chat 9 Dec 12:32/13:00): an SSN-shaped value whose only label, right beside it, is a business's
 * own reference is no finding; anything less certain stays with a person. Made-up pages and values.
 */
class Task0313BusinessLabelHoldsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);

    /** One row a line, a character 0.01 wide. */
    private static PageText page(String text) {
        List<TextSpan> spans = new ArrayList<>();
        int lineStart = 0;
        int row = 0;
        for (String line : text.split("\n", -1)) {
            int i = 0;
            while (i < line.length()) {
                if (line.charAt(i) == ' ') { i++; continue; }
                int j = i;
                while (j < line.length() && line.charAt(j) != ' ') j++;
                spans.add(new TextSpan(lineStart + i, lineStart + j, 0.05 + i * 0.01, 0.05 + row * 0.03,
                        (j - i) * 0.01, 0.02, 0.9));
                i = j;
            }
            lineStart += line.length() + 1;
            row++;
        }
        return new PageText(1, 612, 792, text, spans, ExtractionSource.OCR, 0.9);
    }

    private static DetectedEntity held(String text, String value, String kind, String reason, String label) {
        int at = text.indexOf(value);
        return new DetectedEntity(kind, 1, at, at + value.length(), 0.5, "own-label-rule", "1", reason, label);
    }

    private static List<DetectedEntity> after(String text, DetectedEntity... entities) {
        return BusinessLabelHolds.withoutBusinessNumbers(List.of(entities), Map.of(1, page(text)), TODAY);
    }

    private static final String CLAIMS = ReasonCode.OTHER_LABEL_CLAIMS.name();

    @Test
    @DisplayName("a 'Service Reference' before an SSN-shaped value on its row: no finding")
    void businessLabelOnTheRow() {
        String text = "Owner Sample\nService Reference: 412-55-7310\n";
        assertEquals(List.of(), after(text, held(text, "412-55-7310", "SSN", CLAIMS, "Service Reference:")));
    }

    @Test
    @DisplayName("a 'Reservation Confirmation No.' caption directly above the value: no finding")
    void businessCaptionAbove() {
        String text = "Reservation Confirmation No.\n412-55-7310\n";
        assertEquals(List.of(), after(text,
                held(text, "412-55-7310", "SSN", CLAIMS, "Reservation Confirmation No.")));
    }

    @Test
    @DisplayName("the same digits held as an SSN elsewhere in the document: the hold stays with a person")
    void sameDigitsElsewhereKeepTheHold() {
        String text = "Service Reference: 412-55-7310\nSSN: 412557310\n";
        DetectedEntity business = held(text, "412-55-7310", "SSN", CLAIMS, "Service Reference:");
        DetectedEntity ssn = held(text, "412557310", "SSN", null, "SSN:");
        assertEquals(List.of(business, ssn), after(text, business, ssn));
    }

    @Test
    @DisplayName("a label not in the pack ('Reference' alone), another reason, or another kind: unchanged")
    void anythingElseIsUnchanged() {
        String text = "Reference: 412-55-7310\nService Reference: 523-66-8421\nService Reference: 4111111111111111\n";
        DetectedEntity bare = held(text, "412-55-7310", "SSN", CLAIMS, "Reference:");
        DetectedEntity strongNoLabel = held(text, "523-66-8421", "SSN", ReasonCode.STRONG_SHAPE_NO_LABEL.name(), null);
        DetectedEntity card = held(text, "4111111111111111", "CREDIT_CARD_NUMBER", CLAIMS, "Service Reference:");
        assertEquals(List.of(bare, strongNoLabel, card), after(text, bare, strongNoLabel, card));
    }

    @Test
    @DisplayName("the entity's label words say business, but the page shows no such label beside the value: unchanged")
    void labelMustBeBesideTheValueOnThePage() {
        String text = "Service Reference\n\n\n\n\nNotes 412-55-7310\n";
        DetectedEntity far = held(text, "412-55-7310", "SSN", CLAIMS, "Service Reference");
        assertEquals(List.of(far), after(text, far));
    }
}
