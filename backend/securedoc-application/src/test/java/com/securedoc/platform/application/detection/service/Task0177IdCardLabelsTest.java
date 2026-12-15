package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.Evidence;
import com.securedoc.platform.application.detection.ownlabel.LabelPlace;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0177: on an ID card the card's field code before a label ("3 DOB", "4d DLN"), also read glued to it ("3D0B",
 * "5DD", "4aISs"), and the label directly above a value are the value's own label. Codes of things that are not
 * sensitive (ISS, EXP, DD) stay rule-outs and keep their value visible. One rule for the rule readers
 * ({@link OwnLabelRule#evaluate}) and the AI and vision proposals ({@link OwnLabelRule#evaluateProposal}). The places
 * are those of v6d's cards as the product reads them (code column 0.353, label 0.365-0.374, value 0.441); made-up
 * values.
 */
class Task0177IdCardLabelsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final double CODE = 0.353, LABEL = 0.366, VALUE = 0.441;

    @Test
    void theFieldCodeAndLabelBeforeADateOfBirthCoverIt() {
        PageText card = card().row(0.193, "3", CODE, "DOB", LABEL, "06/04/1974", VALUE).build();
        assertCovered(card, EntityType.DATE_OF_BIRTH, "06/04/1974", "DOB", LabelPlace.ID_FIELD_CODE);
    }

    @Test
    void aFieldCodeGluedToItsLabelStillLabelsTheValue() {
        // How Tesseract's sparse reading gave it on v6d-15's card: "3D0B", a zero for the O.
        PageText card = card().row(0.193, "3D0B", CODE, "06/09/1974", VALUE).build();
        assertCovered(card, EntityType.DATE_OF_BIRTH, "06/09/1974", "3D0B", LabelPlace.ID_FIELD_CODE);
        PageText glued = card().row(0.193, "3DOB", CODE, "06/09/1974", VALUE).build();
        assertTrue(OwnLabelRule.mayBeLabelled(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(glued)),
                "the rule readers' fast path sees the glued label too");
        assertCovered(glued, EntityType.DATE_OF_BIRTH, "06/09/1974", "3DOB", LabelPlace.ID_FIELD_CODE);
    }

    @Test
    void aFullStopReadAfterTheDateIsNoPartOfIt() {
        // v6b-19's card as Tesseract read it: "03/09/1953." under its label was SHAPE_NOT_VALID, for a person.
        PageText card = card().row(0.193, "3", CODE, "DOB", LABEL, "03/09/1953.", VALUE).build();
        assertCovered(card, EntityType.DATE_OF_BIRTH, "03/09/1953.", "DOB", LabelPlace.ID_FIELD_CODE);
    }

    @Test
    void theLicenceNumberAfterItsFieldCodeIsCovered() {
        PageText card = card().row(0.170, "4d", CODE, "DLN", 0.374, "DJ6634960", VALUE).build();
        assertCovered(card, EntityType.DRIVERS_LICENSE_NUMBER, "DJ6634960", "DLN", LabelPlace.ID_FIELD_CODE);
    }

    @Test
    void issueAndExpiryDatesAndTheDocumentDiscriminatorStayVisible() {
        PageText card = card()
                .row(0.193, "3", CODE, "DOB", LABEL, "06/04/1974", VALUE)
                .row(0.308, "4a", CODE, "ISS", 0.374, "06/06/2022", VALUE)
                .row(0.331, "4b", CODE, "EXP", 0.374, "06/04/2030", VALUE)
                .row(0.400, "5", CODE, "DD", 0.366, "1909905782", VALUE).build();
        assertDropped(card, EntityType.DATE_OF_BIRTH, "06/06/2022");
        assertDropped(card, EntityType.DATE_OF_BIRTH, "06/04/2030");
        assertDropped(card, EntityType.DRIVERS_LICENSE_NUMBER, "1909905782");
        assertDropped(card, EntityType.BANK_ACCOUNT_NUMBER, "1909905782");
        // The date of birth two rows up keeps its own label.
        assertCovered(card, EntityType.DATE_OF_BIRTH, "06/04/1974", "DOB", LabelPlace.ID_FIELD_CODE);
    }

    @Test
    void gluedIssueAndDiscriminatorCodesStillRuleTheirValueOut() {
        // Tesseract's sparse reading of v6d's cards: "4aISs" (scored 0.05-0.14 but read right) and "5DD".
        PageText card = card()
                .row(0.308, "4aISs", CODE, "06/06/2022", VALUE)
                .row(0.400, "5DD", CODE, "1909905782", VALUE).build();
        assertDropped(card, EntityType.DATE_OF_BIRTH, "06/06/2022");
        assertDropped(card, EntityType.DRIVERS_LICENSE_NUMBER, "1909905782");
    }

    @Test
    void theLabelDirectlyAboveAValueLabelsIt() {
        // A card that prints the label over the value, a little to the right from the scan's tilt.
        PageText card = card().row(0.180, "DOB", VALUE + 0.004).row(0.196, "06/04/1974", VALUE).build();
        assertCovered(card, EntityType.DATE_OF_BIRTH, "06/04/1974", "DOB", LabelPlace.LINE_ABOVE);
        PageText withCode = card().row(0.180, "3", VALUE, "DOB", VALUE + 0.012).row(0.196, "06/04/1974", VALUE).build();
        assertCovered(withCode, EntityType.DATE_OF_BIRTH, "06/04/1974", "DOB", LabelPlace.ID_FIELD_CODE);
    }

    @Test
    void aValueStartingItsLineTakesItsOwnLabelEndingTheLineAbove() {
        // "DOB" stands alone on the line above, in another column (far right), and the value starts the next line. The
        // wrapped label has no column limit: a label ending the line above labels a value starting the next line, even
        // from another column. So a label above another column does label the value here; the cost is a possible wrong
        // cover of a date on an ID card, never a leak (ID pages go to a person).
        PageText card = card().row(0.180, "DOB", 0.700).row(0.196, "06/04/1974", VALUE).build();
        Outcome o = proposal(card, EntityType.DATE_OF_BIRTH, "06/04/1974");
        assertEquals(Outcome.Decision.COVER, o.decision());
        assertEquals("DOB", o.labelWords());
    }

    @Test
    void aDateWithNoLabelOnTheCardGoesToAPerson() {
        // As before the fix, when the field-code column was not read at all.
        PageText card = card().row(0.193, "06/04/1974", VALUE).row(0.217, "BARROW", VALUE).build();
        Outcome o = proposal(card, EntityType.DATE_OF_BIRTH, "06/04/1974");
        assertEquals(Outcome.Decision.PERSON, o.decision());
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, o.reason());
        assertNull(o.labelWords());
    }

    @Test
    void aNumberGluedToWordsThatAreNoLabelIsNoFieldCode() {
        // "12abc" is no code and label: the date has no label and goes to a person.
        PageText card = card().row(0.193, "12abc", CODE, "06/04/1974", VALUE).build();
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, proposal(card, EntityType.DATE_OF_BIRTH, "06/04/1974").reason());
        // A field code needs a label after it: "3" alone before a date is no label.
        PageText bare = card().row(0.193, "3", CODE, "06/04/1974", VALUE).build();
        assertFalse(proposal(bare, EntityType.DATE_OF_BIRTH, "06/04/1974").decision() == Outcome.Decision.COVER);
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    private static void assertCovered(PageText page, EntityType kind, String value, String label, LabelPlace place) {
        Outcome proposal = proposal(page, kind, value);
        assertEquals(Outcome.Decision.COVER, proposal.decision(), () -> "proposal " + proposal);
        assertEquals(label, proposal.labelWords());
        Outcome rule = OwnLabelRule.evaluate(kind, PageWords.fromPageText(page), at(page, value), TODAY);
        assertEquals(Outcome.Decision.COVER, rule.decision(), () -> "rule " + rule);
        Evidence evidence = OwnLabelRule.evidence(kind, OwnLabelRule.shapeOf(kind, value, TODAY),
                PageWords.fromPageText(page), at(page, value), false);
        assertEquals(place, evidence.ownLabel().place());
    }

    private static void assertDropped(PageText page, EntityType kind, String value) {
        Outcome o = proposal(page, kind, value);
        assertTrue(o.dropped(), () -> kind + " " + value + ": " + o);
        assertEquals("OTHER_LABEL", OwnLabelRule.proposalDropReason(kind, PageWords.fromPageText(page), at(page, value),
                TODAY));
    }

    private static Outcome proposal(PageText page, EntityType kind, String value) {
        return OwnLabelRule.evaluateProposal(kind, PageWords.fromPageText(page), at(page, value), TODAY);
    }

    private static ValuePlace at(PageText page, String value) {
        int start = page.text().indexOf(value);
        return ValuePlace.ofText(start, start + value.length());
    }

    private static Page card() {
        return new Page().row(0.121, "ID", 0.151, "DRIVER", 0.190, "LICENSE", 0.310);
    }

    /** A read page built row by row: word, left, word, left, … at the row's top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                double width = i + 3 < wordsAndLefts.length
                        ? Math.min(0.0075 * word.length(), (Double) wordsAndLefts[i + 3] - left - 0.004)
                        : 0.0075 * word.length();
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
