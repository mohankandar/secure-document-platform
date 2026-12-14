package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0325 (R2; design chat 10 Dec 08:08): a date of birth takes its label only from its own place. (a) A label word
 * inside running text further up ("..., born March 9, 1985, acknowledges") is no column header: it labels no date below
 * it. (b) A date printed elsewhere on the page under a label of something else (a sale, signing or payment date) is no
 * date of birth where it has no birth label of its own. Made-up values and general layouts, never a test set's page.
 */
class Task0325DateOfBirthPlaceTest {

    private static final double H = 0.012;

    @AfterEach
    void switchOff() {
        OwnLabelRule.headerInItsOwnCell(false);
    }

    /**
     * Words in rows: each row is its top and its words, placed left to right from {@code left}, one space apart. A typed
     * row ({@code typed}) is monospaced as a typewriter page reads: every character, the space too, 0.0093 wide, 0.0048
     * high (the geometry of the page the 0325 replay traced); otherwise proportional.
     */
    private record Row(double top, double left, String words, boolean typed) {
        Row(double top, double left, String words) {
            this(top, left, words, false);
        }
    }

    private static final double CHAR = 0.0093;

    /** A row whose words stand in two cells: {@code first} at {@code left}, {@code second} far to the right. */
    private static List<Row> cells(double top, double left, String first, double secondLeft, String second) {
        return List.of(new Row(top, left, first), new Row(top, secondLeft, second));
    }

    private static PageText page(List<Row> rows) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Row row : rows) {
            double x = row.left();
            for (String w : row.words().split(" ")) {
                if (!text.isEmpty()) text.append(text.charAt(text.length() - 1) == '\n' ? "" : " ");
                int start = text.length();
                text.append(w);
                double width = (row.typed() ? CHAR : 0.008) * w.length();
                spans.add(new TextSpan(start, text.length(), x, row.top(), width, row.typed() ? 0.0048 : H, 0.95));
                x += width + (row.typed() ? CHAR : 0.006); // one space
            }
            text.append('\n');
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
    }

    private static ValuePlace at(PageText page, String value, int occurrence) {
        int from = -1;
        for (int i = 0; i <= occurrence; i++) from = page.text().indexOf(value, from + 1);
        return ValuePlace.ofText(from, from + value.length());
    }

    private static Evidence evidence(PageText page, String value, int occurrence) {
        return OwnLabelRule.evidence(EntityType.DATE_OF_BIRTH, ValueShape.VALID, PageWords.fromPageText(page),
                at(page, value, occurrence), false);
    }

    /**
     * A typed page: a sentence with "born" in it, a line of running text and a payment line under it, then a date standing
     * alone under the word "born", with a signature line's caption under the date.
     */
    private static PageText bornInASentence() {
        String sentence = "Buyer Ann Q. Lee, SSN No. 287-65-4321, born March 9, 1985, acknowledges";
        double born = 0.0882 + CHAR * sentence.indexOf("born");
        return page(List.of(
                new Row(0.7407, 0.0882, sentence, true),
                new Row(0.7575, 0.0882, "receipt of the disclosures.", true),
                new Row(0.7793, 0.0882, "Deposit paid by card 4111 111111 11111 on 03/14/2024.", true),
                new Row(0.8088, born, "03/14/2024", true),
                new Row(0.8272, 0.0882, "Buyer: Ann Lee", true),
                new Row(0.8272, born - 0.0081, "Date", true)));
    }

    @Test
    void offTheSentencesBornStillHeadsTheColumnAsBefore() {
        PageText page = bornInASentence();
        Evidence e = evidence(page, "03/14/2024", 0);
        assertNotNull(e.ownLabel(), "unchanged with the switch off: " + e);
        assertEquals(LabelPlace.COLUMN_HEADER, e.ownLabel().place());
    }

    @Test
    void onABirthWordInRunningTextLabelsNoDateBelowIt() {
        OwnLabelRule.headerInItsOwnCell(true);
        PageText page = bornInASentence();
        Evidence e = evidence(page, "03/14/2024", 0);
        assertNull(e.ownLabel(), String.valueOf(e));
        // The sentence's own date keeps its label beside it.
        assertNotNull(evidence(page, "March 9, 1985", 0).ownLabel());
    }

    @Test
    void onTheDateAloneIsNoDateOfBirthWhenTheSameDateStandsUnderADateLabelAtTheTop() {
        OwnLabelRule.headerInItsOwnCell(true);
        List<Row> rows = new ArrayList<>(List.of(new Row(0.2140, 0.0882, "Date: 03/14/2024", true)));
        String sentence = "Buyer Ann Q. Lee, SSN No. 287-65-4321, born March 9, 1985, acknowledges";
        double born = 0.0882 + CHAR * sentence.indexOf("born");
        rows.add(new Row(0.7407, 0.0882, sentence, true));
        rows.add(new Row(0.7575, 0.0882, "receipt of the disclosures.", true));
        rows.add(new Row(0.8088, born, "03/14/2024", true));
        PageText page = page(rows);
        assertTrue(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "03/14/2024", 1)));
        // The labelled copy itself is judged by its own label, as before.
        assertFalse(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "March 9, 1985", 0)));
    }

    @Test
    void onATypedTableHeaderStillHeadsItsColumn() {
        OwnLabelRule.headerInItsOwnCell(true);
        PageText page = page(List.of(
                new Row(0.400, 0.300, "Date of Birth   Account number   Member ID", true),
                new Row(0.430, 0.300, "11/02/1979", true),
                new Row(0.460, 0.300, "05/23/1983", true)));
        Evidence e = evidence(page, "05/23/1983", 0);
        assertNotNull(e.ownLabel(), String.valueOf(e));
        assertEquals(LabelPlace.COLUMN_HEADER, e.ownLabel().place());
    }

    @Test
    void onATableHeaderInItsOwnCellStillHeadsItsColumn() {
        OwnLabelRule.headerInItsOwnCell(true);
        List<Row> rows = new ArrayList<>(cells(0.400, 0.300, "Date of Birth", 0.600, "Member ID"));
        rows.addAll(cells(0.430, 0.300, "11/02/1979", 0.600, "AB-4471"));
        rows.addAll(cells(0.460, 0.300, "05/23/1983", 0.600, "AB-4472"));
        PageText page = page(rows);
        Evidence e = evidence(page, "05/23/1983", 0);
        assertNotNull(e.ownLabel(), String.valueOf(e));
        assertEquals(LabelPlace.COLUMN_HEADER, e.ownLabel().place());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Date signed", "Sale date", "Signature date", "Payment date", "Dated", "Fecha de firma",
            "Datum der Unterschrift"})
    void aCopyUnderALabelOfSomethingElseMeansNoDateOfBirth_labelledCopyFirst(String label) {
        PageText page = page(List.of(
                new Row(0.200, 0.050, label + " 03/14/2024"),
                new Row(0.500, 0.050, "Payment received in full on"),
                new Row(0.700, 0.300, "03/14/2024")));
        assertTrue(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "03/14/2024", 1)), label);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Date signed", "Sale date", "Fecha de firma"})
    void aCopyUnderALabelOfSomethingElseMeansNoDateOfBirth_labelledCopyLast(String label) {
        PageText page = page(List.of(
                new Row(0.200, 0.300, "03/14/2024"),
                new Row(0.500, 0.050, "Payment received in full on"),
                new Row(0.700, 0.050, label + " 03/14/2024")));
        assertTrue(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "03/14/2024", 0)), label);
    }

    @Test
    void aCopyUnderABirthLabelIsNoReason() {
        PageText page = page(List.of(
                new Row(0.200, 0.050, "Date of Birth 03/14/1984"),
                new Row(0.700, 0.300, "03/14/1984")));
        assertFalse(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "03/14/1984", 1)));
    }

    @Test
    void aDateWithItsOwnBirthLabelKeepsItWhateverTheOtherCopySays() {
        PageText page = page(List.of(
                new Row(0.200, 0.050, "Date signed 03/14/1984"),
                new Row(0.700, 0.050, "Date of Birth 03/14/1984")));
        assertFalse(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "03/14/1984", 1)));
    }

    @Test
    void anotherDateUnderAnotherLabelIsNoReason() {
        PageText page = page(List.of(
                new Row(0.200, 0.050, "Date signed 03/14/2024"),
                new Row(0.700, 0.300, "11/02/1979")));
        assertFalse(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "11/02/1979", 0)));
    }

    @Test
    void aCopyWithNoLabelAnywhereIsNoReason() {
        PageText page = page(List.of(
                new Row(0.200, 0.300, "03/14/2024"),
                new Row(0.700, 0.300, "03/14/2024")));
        assertFalse(DateCopies.labelledOtherwiseElsewhere(PageWords.fromPageText(page), at(page, "03/14/2024", 1)));
    }
}
