package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0167 (design chat 20:45, answer to A's Q3, within owner D4): two more own-label positions: a label across a page
 * break, and a label right after the value. Values synthetic. The 0162 readers fail these.
 */
class Task0167LabelPositionsTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** value@confidence[/reason] for every finding of {@code kind} on the {@code page}-th input page (1-based). */
    private String found(List<PageInput> pages, int page, String kind) {
        String text = pages.get(page - 1).text();
        int number = pages.get(page - 1).pageNumber();
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(pages).entities()) {
            if (e.pageNumber() != number || !e.entityType().equals(kind)) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset()).append('@').append(e.confidence());
            if (e.reasonCode() != null) b.append('/').append(e.reasonCode());
        }
        return b.toString();
    }

    private String found(String text, String kind) {
        return found(List.of(new PageInput(1, text)), 1, kind);
    }

    // ------------------------------------------------------------------------------------------------- after the value

    @Test
    @DisplayName("A's fixture: \"Applicant 04/05/1961 is the birthday\": the label after the value, ending the row")
    void labelAfterInASentence() {
        assertEquals("04/05/1961@0.95", found("Applicant 04/05/1961 is the birthday", "DATE_OF_BIRTH"));
        assertEquals("04/05/1961@0.95", found("Applicant 04/05/1961 was the date of birth.", "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("\"04/05/1961 (DOB)\" and \"1234 (last four of SSN)\": a bracketed label right after the value")
    void bracketedLabelsAfter() {
        assertEquals("04/05/1961@0.95", found("Co-borrower J. Sample 04/05/1961 (DOB)", "DATE_OF_BIRTH"));
        String lastFour = "Caller verified 4321 (last four of SSN)";
        List<DetectedEntity> e = rules.detect(List.of(new PageInput(1, lastFour))).entities().stream()
                .filter(x -> x.entityType().equals("SSN")).toList();
        assertEquals(1, e.size());
        assertEquals("4321", lastFour.substring(e.get(0).startOffset(), e.get(0).endOffset()));
        assertEquals(SensitiveDataDetectionPort.SSN_LAST_FOUR_DETECTOR, e.get(0).detectorName(),
                "the last-four setting still decides");
        assertEquals("4321@0.95", found("Caller gave 4321 = last 4 of SSN", "SSN"));
    }

    @Test
    @DisplayName("A label followed by its own value starts the next field: it is not the value before it")
    void aLabelBeforeTheNextValueIsNotThisOnesLabel() {
        // The licence number has no label before it; "Date of Birth" after it belongs to the date.
        String row = "D1234567 Date of Birth 01/02/1980";
        assertEquals("", found(row, "DRIVERS_LICENSE_NUMBER"));
        assertEquals("01/02/1980@0.95", found(row, "DATE_OF_BIRTH"));
        assertEquals("123-45-6789@0.95", found("SSN: 123-45-6789 Date of Birth: 01/02/1980", "SSN"),
                "the label before still decides; the next field's label does not compete");
    }

    @Test
    @DisplayName("A label after the value never crosses a sentence end (\"300 to 850. Your credit score can change\")")
    void notAcrossASentenceEnd() {
        assertEquals("", found("Credit score range 300 to 850. Your credit score can change over time.", "CREDIT_SCORE"));
        assertEquals("", found("Signed 04/05/1961. The birthday card was sent", "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("A label of another kind right after the value rules a weak shape out")
    void anotherKindsLabelAfter() {
        assertEquals("", found("Signed 04/05/2021 (signing date)", "DATE_OF_BIRTH"));
        assertEquals("412-55-7531@0.7/OTHER_LABEL_CLAIMS", found("Filed 412-55-7531 (reference number)", "SSN"),
                "a strong shape under another kind's label after it goes to a person");
    }

    // ----------------------------------------------------------------------------------------------- across a page

    @Test
    @DisplayName("A's fixture: \"date of birth follows\" at the foot of page 20, the date at the top of page 21")
    void labelAtTheFootOfThePageBefore() {
        List<PageInput> pages = List.of(
                new PageInput(1, "Synthetic loan file, page 20 of 500\nNotes on the applicant\n"
                        + "The borrower's date of birth follows"),
                new PageInput(2, "Synthetic loan file, page 21 of 500\n04/05/1961\nEmployment history"));
        assertEquals("04/05/1961@0.95", found(pages, 2, "DATE_OF_BIRTH"));
        assertEquals("", found(List.of(pages.get(1)), 1, "DATE_OF_BIRTH"), "without the page before: no label");
    }

    @Test
    @DisplayName("Across a page: a value of another kind at the top of the next page is not owned")
    void crossPageOtherKind() {
        List<PageInput> pages = List.of(
                new PageInput(1, "Applicant details\nDate of birth"),
                new PageInput(2, "D1234567\nEmployment history"));
        assertEquals("", found(pages, 2, "DRIVERS_LICENSE_NUMBER"));
        assertEquals("", found(pages, 2, "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("Across a page: a label whose own value follows it on its page does not cross")
    void labelWithItsValueDoesNotCross() {
        List<PageInput> pages = List.of(
                new PageInput(1, "Applicant details\nDate of birth\n03/03/1970"),
                new PageInput(2, "04/05/1961\nEmployment history"));
        assertEquals("03/03/1970@0.95", found(pages, 1, "DATE_OF_BIRTH"));
        assertEquals("", found(pages, 2, "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("Across a page: only the first number at the top of the page, and only from the page right before")
    void onlyTheTopOfTheNextPage() {
        List<PageInput> lower = List.of(
                new PageInput(1, "Applicant details\nThe borrower's date of birth follows"),
                new PageInput(2, "Loan file, page 2\nLoan 7700123456 closed\n04/05/1961"));
        assertEquals("", found(lower, 2, "DATE_OF_BIRTH"), "another number stands above it");
        List<PageInput> gap = List.of(
                new PageInput(1, "The borrower's date of birth follows"),
                new PageInput(3, "04/05/1961"));
        assertEquals("", found(gap, 2, "DATE_OF_BIRTH"), "page 2 is not the page before page 3");
    }

    // ------------------------------------------------------------------------------------- found by the benchmark

    @Test
    @DisplayName("\"Driver Lic. No.\" labels a licence number (v6 bank application; the AI did not always propose it)")
    void driverLicAbbreviated() {
        String rows = "Address 1234 Copper Ridge Dr, Sacramento, CA 95814\nDriver Lic. No. L0123456 State CA";
        assertEquals("L0123456@0.95", found(rows, "DRIVERS_LICENSE_NUMBER"));
        assertEquals("X123-456-72-345-0@0.95", found("Driver's Lic. X123-456-72-345-0 State FL", "DRIVERS_LICENSE_NUMBER"));
    }
}
