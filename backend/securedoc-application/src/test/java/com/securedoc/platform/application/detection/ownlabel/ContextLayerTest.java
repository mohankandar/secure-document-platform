package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.PageRegionsPort.TableCell;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0295 (R3): the context layer's context records (sentence, column header) and its confirm rule (context names the
 * kind and the value's own check passes). Pages are made up: each line a row, each character 0.01 of the page wide.
 * Values are made up (an issuable SSN, a Luhn-valid card number, an ABA-valid routing number).
 */
class ContextLayerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);
    private static final String SSN = "412-55-7531";
    private static final String CARD = "4273615048291733";
    private static final String ROUTING = "072304187";

    /** The page's words with their boxes: line n at top 0.05 + n x 0.03, character i at left 0.05 + i x 0.01. */
    static PageWords page(String... lines) {
        String text = String.join("\n", lines);
        List<TextSpan> spans = new ArrayList<>();
        int lineStart = 0;
        for (int row = 0; row < lines.length; row++) {
            String line = lines[row];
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
        }
        return PageWords.fromPageText(new PageText(1, 1000, 1000, text, spans));
    }

    static ValuePlace at(PageWords page, String value) {
        int s = page.text().indexOf(value);
        return ValuePlace.ofText(s, s + value.length());
    }

    @Test
    @DisplayName("text: a sentence naming whose number it is (hold 1, a contract's text) is the context; with the check: confirmed")
    void sentenceNamesTheKind() {
        PageWords p = page("PURCHASE AGREEMENT",
                "",
                "The Buyer agrees to the terms below. For the closing the Buyer's Social Security",
                "Number shall be reported to the title company and is " + SSN + " as stated by",
                "the Buyer in the application of this agreement.");
        ContextLayer.Context c = ContextLayer.of(p, at(p, SSN));
        assertEquals(ContextLayer.Region.TEXT, c.region());
        assertTrue(c.kinds().contains(EntityType.SSN) && Set.of(EntityType.SSN, EntityType.ITIN).containsAll(c.kinds()),
                c.toString());
        assertEquals("Social Security Number", c.labelText());
        assertTrue(ContextLayer.confirms(EntityType.SSN, SSN, c, TODAY));
    }

    @Test
    @DisplayName("text: the sentence before names it; the label after the value counts too (both sides)")
    void sentenceBeforeAndAfter() {
        PageWords before = page("The co-borrower gave a Social Security number for the credit report.",
                "The number the co-borrower wrote down was " + SSN + " and it was checked by the lender today.");
        ContextLayer.Context b = ContextLayer.of(before, at(before, SSN));
        assertTrue(ContextLayer.confirms(EntityType.SSN, SSN, b, TODAY), b.region() + " " + b.kinds() + " " + b.otherLabel() + " " + b.text());
        PageWords after = page("At the closing the lender checked " + SSN + " which is the co-borrower's",
                "Social Security number as given in the credit application.");
        assertTrue(ContextLayer.confirms(EntityType.SSN, SSN, ContextLayer.of(after, at(after, SSN)), TODAY));
    }

    @Test
    @DisplayName("text: a sentence naming another kind or another label is a conflict: not confirmed")
    void sentenceConflicts() {
        PageWords account = page("The Buyer's Social Security number and the loan number were checked. The loan",
                "number " + SSN + " is the one in the lender's records for this purchase agreement.");
        ContextLayer.Context c = ContextLayer.of(account, at(account, SSN));
        assertTrue(c.otherLabel() || c.kinds().size() > 1 || !c.kinds().contains(EntityType.SSN), c.toString());
        assertFalse(ContextLayer.confirms(EntityType.SSN, SSN, c, TODAY));
        PageWords bank = page("The payment comes from the Buyer's bank account each month as agreed here.",
                "The account used is " + SSN + " at the Buyer's bank for this monthly payment plan.");
        assertFalse(ContextLayer.confirms(EntityType.SSN, SSN, ContextLayer.of(bank, at(bank, SSN)), TODAY));
    }

    @Test
    @DisplayName("text: an everyday label word right beside the value is a conflict; elsewhere in the sentence it is not")
    void otherLabelBeside() {
        PageWords beside = page("The co-borrower gave a Social Security number for the credit report.",
                "The number given at the closing was " + SSN + " and it was checked by the lender today.");
        assertFalse(ContextLayer.confirms(EntityType.SSN, SSN, ContextLayer.of(beside, at(beside, SSN)), TODAY),
                "'closing' right before the value");
        PageWords elsewhere = page("The co-borrower gave a Social Security number for the closing and the payment.",
                "The number the co-borrower wrote down was " + SSN + " and it was checked by the lender today.");
        assertTrue(ContextLayer.confirms(EntityType.SSN, SSN, ContextLayer.of(elsewhere, at(elsewhere, SSN)), TODAY));
    }

    @Test
    @DisplayName("text: a sentence naming nothing is no source: not confirmed (the hold stays)")
    void sentenceNamesNothing() {
        PageWords p = page("The parties agree to the terms of this agreement as set out below in full.",
                "The reference " + SSN + " is given for the file of this agreement and its records.");
        ContextLayer.Context c = ContextLayer.of(p, at(p, SSN));
        assertEquals(Set.of(), c.kinds());
        assertFalse(ContextLayer.confirms(EntityType.SSN, SSN, c, TODAY));
    }

    @Test
    @DisplayName("the value's own check must pass: a non-issuable SSN, a card without Luhn, digits written together")
    void valueCheck() {
        PageWords p = page("The Buyer's Social Security Number was given at the closing of the purchase.",
                "It was 666-55-7531 as the Buyer wrote it in the application for the loan today.");
        assertFalse(ContextLayer.confirms(EntityType.SSN, "666-55-7531", ContextLayer.of(p, at(p, "666-55-7531")), TODAY),
                "area 666 is never issued");
        assertFalse(ContextLayer.valueCheckPasses(EntityType.SSN, "412557531", TODAY), "written together: not STRONG");
        assertTrue(ContextLayer.valueCheckPasses(EntityType.CREDIT_CARD_NUMBER, CARD, TODAY));
        assertFalse(ContextLayer.valueCheckPasses(EntityType.CREDIT_CARD_NUMBER, "4273615048291734", TODAY), "Luhn fails");
        assertTrue(ContextLayer.valueCheckPasses(EntityType.BANK_ROUTING_NUMBER, ROUTING, TODAY));
        assertFalse(ContextLayer.valueCheckPasses(EntityType.BANK_ROUTING_NUMBER, "072304188", TODAY), "ABA fails");
        assertFalse(ContextLayer.valueCheckPasses(EntityType.DATE_OF_BIRTH, "01/02/1980", TODAY), "no own check: no source");
    }

    @Test
    @DisplayName("table: the header of the value's column, rows above; the cell directly above alone is no column")
    void columnHeader() {
        PageWords p = page("Card holder        Card Number          Expires",
                "J SAMPLE           4000123412341234     12/29",
                "K SAMPLE           " + CARD + "     11/28");
        ContextLayer.Context c = ContextLayer.of(p, at(p, CARD));
        assertEquals(ContextLayer.Region.TABLE, c.region());
        assertTrue(c.kinds().contains(EntityType.CREDIT_CARD_NUMBER), c.toString());
        assertTrue(ContextLayer.confirms(EntityType.CREDIT_CARD_NUMBER, CARD, c, TODAY));
        PageWords oneRow = page("Card Number", CARD);
        assertEquals(ContextLayer.Region.NONE, ContextLayer.of(oneRow, at(oneRow, CARD)).region(),
                "a label directly above is the own-label rule's, not a column");
    }

    @Test
    @DisplayName("table: a column header naming another kind is a conflict")
    void columnOtherKind() {
        PageWords p = page("Name               Routing Number       Account",
                "J SAMPLE           072304187            55501",
                "K SAMPLE           " + CARD + "     55502");
        assertFalse(ContextLayer.confirms(EntityType.CREDIT_CARD_NUMBER, CARD, ContextLayer.of(p, at(p, CARD)), TODAY));
    }

    @Test
    @DisplayName("a label and its value on a form line is no sentence (the own-label rule's place)")
    void formLineIsNoSentence() {
        PageWords p = page("SSN: " + SSN);
        assertEquals(ContextLayer.Region.NONE, ContextLayer.of(p, at(p, SSN)).region());
    }

    @Test
    @DisplayName("sentence ends: abbreviations are no end ('No.', 'Sec.'); a word of four letters with a full stop is")
    void sentenceEnds() {
        assertFalse(ContextLayer.endsSentence(new PageWord("No.", 0, 3, 0, 0, 0.03, 0.02, 1)));
        assertFalse(ContextLayer.endsSentence(new PageWord("Sec.", 0, 4, 0, 0, 0.03, 0.02, 1)));
        assertTrue(ContextLayer.endsSentence(new PageWord("closing.", 0, 8, 0, 0, 0.08, 0.02, 1)));
        assertTrue(ContextLayer.endsSentence(new PageWord("today?", 0, 6, 0, 0, 0.06, 0.02, 1)));
    }

    // ------------------------------------------------------------------------------------------- cells (Source A)

    /** A cell over characters [c0, c1) of rows [r0, r1] of {@link #page}'s grid. */
    static TableCell cell(int row, int col, int c0, int c1, int r0, int r1, boolean columnHeader) {
        return new TableCell(0, row, col, 1, 1, columnHeader, false, 0.045 + c0 * 0.01, 0.045 + r0 * 0.03,
                (c1 - c0) * 0.01, (r1 - r0 + 1) * 0.03 - 0.005);
    }

    /** Hold 5's shape: the value's column cell names SSN; the next field's label stands nearer, on the value's row. */
    private static final String[] FORM = {"SSN", SSN + "   Loan Number   00042"};
    private static final List<TableCell> FORM_CELLS = List.of(
            cell(0, 0, 0, 12, 0, 0, false), cell(0, 1, 13, 27, 0, 0, false), cell(0, 2, 28, 34, 0, 0, false),
            cell(1, 0, 0, 12, 1, 1, false), cell(1, 1, 13, 27, 1, 1, false), cell(1, 2, 28, 34, 1, 1, false));

    @Test
    @DisplayName("cell (hold 5): the cell above names the kind; the nearer label is the next cell's, not the value's: confirmed")
    void cellAboveNamesTheKind() {
        PageWords p = page(FORM);
        ContextLayer.Context lines = ContextLayer.of(p, at(p, SSN));
        assertFalse(ContextLayer.confirms(EntityType.SSN, SSN, lines, TODAY), "without cells: " + lines);
        ContextLayer.Context c = ContextLayer.of(p, at(p, SSN), FORM_CELLS);
        assertEquals(ContextLayer.Region.CELL, c.region());
        assertEquals("SSN", c.labelText());
        assertTrue(ContextLayer.confirms(EntityType.SSN, SSN, c, TODAY), c.toString());
    }

    @Test
    @DisplayName("cell: another label in the cell to the left is the value's label: a conflict, not confirmed")
    void cellLeftOtherLabel() {
        PageWords p = page("SSN", "Loan Number   " + SSN);
        List<TableCell> cells = List.of(cell(0, 0, 0, 13, 0, 0, false), cell(0, 1, 14, 26, 0, 0, false),
                cell(1, 0, 0, 13, 1, 1, false), cell(1, 1, 14, 26, 1, 1, false));
        ContextLayer.Context c = ContextLayer.of(p, at(p, SSN), cells);
        assertEquals(ContextLayer.Region.CELL, c.region());
        assertTrue(c.otherLabel(), c.toString());
        assertFalse(ContextLayer.confirms(EntityType.SSN, SSN, c, TODAY));
    }

    @Test
    @DisplayName("cell: a column header names the kind (a value row under other value rows); a header naming another kind does not confirm")
    void cellColumnHeader() {
        PageWords p = page("Card Number        Amount", "4111111111111111   12.00", CARD + "   80.00");
        List<TableCell> cells = List.of(cell(0, 0, 0, 17, 0, 0, true), cell(0, 1, 19, 25, 0, 0, true),
                cell(1, 0, 0, 17, 1, 1, false), cell(1, 1, 19, 25, 1, 1, false),
                cell(2, 0, 0, 17, 2, 2, false), cell(2, 1, 19, 25, 2, 2, false));
        ContextLayer.Context c = ContextLayer.of(p, at(p, CARD), cells);
        assertEquals(ContextLayer.Region.CELL, c.region());
        assertTrue(ContextLayer.confirms(EntityType.CREDIT_CARD_NUMBER, CARD, c, TODAY), c.toString());
        assertFalse(ContextLayer.confirms(EntityType.SSN, CARD, c, TODAY));
    }

    @Test
    @DisplayName("cell: a value in no cell, or in a cell naming nothing, reads the page's lines as without cells")
    void noCellFallsBack() {
        PageWords p = page(FORM);
        List<TableCell> elsewhere = List.of(cell(0, 0, 40, 50, 5, 5, false));
        assertEquals(ContextLayer.of(p, at(p, SSN)).region(), ContextLayer.of(p, at(p, SSN), elsewhere).region());
        List<TableCell> alone = List.of(cell(0, 0, 0, 12, 1, 1, false));
        assertEquals(ContextLayer.of(p, at(p, SSN)).region(), ContextLayer.of(p, at(p, SSN), alone).region());
    }
}
