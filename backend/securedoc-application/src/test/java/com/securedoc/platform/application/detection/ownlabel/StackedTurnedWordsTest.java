package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * W10 (ts1w-13's NV disclosure, round 20261214-162642): on a scanned page the finished PDF's hidden text writes each
 * word of a sideways margin note upright, one word per text line, so TurnedLine (task 0324) saw no turned line and the
 * row search gave the note's number to "Savings" printed above it. With
 * {@code securedoc.detection.stacked-turned-words.enabled} on, one-word lines stacked in one column, their long words
 * taller than wide, are read as one turned line. Made-up values.
 */
class StackedTurnedWordsTest {

    @AfterEach
    void off() {
        TurnedLine.stackedTurnedWords(false);
    }

    /** "Savings" upright; under it a sideways note written one word per line, each word tall and narrow. */
    private static final String NOTE = "Savings\n551203348817\nAuth\nok\n";

    private static PageWords note() {
        return PageWords.fromPageText(new PageText(1, 612, 792, NOTE, List.of(
                new TextSpan(0, 7, 0.035, 0.500, 0.050, 0.012, 0.95),
                new TextSpan(8, 20, 0.038, 0.515, 0.012, 0.100, 0.95),
                new TextSpan(21, 25, 0.038, 0.620, 0.012, 0.035, 0.95),
                new TextSpan(26, 28, 0.038, 0.660, 0.012, 0.018, 0.95)), ExtractionSource.OCR, 0.9));
    }

    /** "Account" over a column of two upright account numbers (wide words). */
    private static final String TABLE = "Account\n551203348817\n448812907315\n";

    private static PageWords table() {
        return PageWords.fromPageText(new PageText(1, 612, 792, TABLE, List.of(
                new TextSpan(0, 7, 0.100, 0.300, 0.060, 0.012, 0.95),
                new TextSpan(8, 20, 0.100, 0.315, 0.100, 0.012, 0.95),
                new TextSpan(21, 33, 0.100, 0.330, 0.100, 0.012, 0.95)), ExtractionSource.OCR, 0.9));
    }

    private static Evidence evidence(PageWords page, String text, String value) {
        int at = text.indexOf(value);
        return OwnLabelRule.evidence(EntityType.BANK_ACCOUNT_NUMBER, ValueShape.VALID, page,
                ValuePlace.ofText(at, at + value.length()), false);
    }

    @Test
    void offTheLabelAboveOwnsTheNotesNumber() {
        assertNotNull(evidence(note(), NOTE, "551203348817").ownLabel(), "as before: Savings owns it");
    }

    @Test
    void onTheStackIsATurnedLineAndTheUprightLabelOwnsNothingInIt() {
        TurnedLine.stackedTurnedWords(true);
        assertNull(evidence(note(), NOTE, "551203348817").ownLabel(), "a sideways note's number has no upright label");
    }

    @Test
    void onAColumnOfUprightNumbersKeepsItsHeader() {
        TurnedLine.stackedTurnedWords(true);
        assertNotNull(evidence(table(), TABLE, "551203348817").ownLabel());
        assertNotNull(evidence(table(), TABLE, "448812907315").ownLabel());
    }
}
