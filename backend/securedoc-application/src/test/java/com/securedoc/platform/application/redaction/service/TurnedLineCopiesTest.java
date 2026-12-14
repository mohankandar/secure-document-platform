package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TurnedLinesPort.Word;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0328: a turned run equal to a value covered on its page is covered; nothing else is. Made-up values; the words
 * stand down the left margin, each below the last, as a line printed at 90° is read.
 */
class TurnedLineCopiesTest {

    private static final RedactionTarget UPRIGHT_COVER = new RedactionTarget(1, 0.40, 0.30, 0.15, 0.02);

    /** A turned line of {@code words}, starting at {@code top}, down the margin at x = 0.03. */
    private static List<Word> line(double top, String... words) {
        List<Word> out = new java.util.ArrayList<>();
        double y = top;
        for (String w : words) {
            double h = 0.012 * w.length();
            out.add(new Word(w, 0.03, y, 0.012, h));
            y += h + 0.008;
        }
        return out;
    }

    @Test
    void aTurnedCopyOfACoveredValueIsCoveredOverItsWholeRun() {
        List<Word> margin = line(0.40, "the", "buyer", "412-55-7531", "acknowledges");
        List<RedactionTarget> added = TurnedLineCopies.covers(Map.of(1, List.of(margin)),
                Map.of(1, Set.of("412-55-7531")), List.of(UPRIGHT_COVER));

        assertEquals(1, added.size());
        Word w = margin.get(2);
        RedactionTarget t = added.get(0);
        assertEquals(1, t.pageNumber());
        assertEquals(w.left(), t.left(), 1e-9);
        assertEquals(w.top(), t.top(), 1e-9);
        assertEquals(w.height(), t.height(), 1e-9);
        assertEquals(null, t.kept(), "a turned copy keeps no digits");
    }

    @Test
    void aValueReadAsSeveralWordsIsOneRun() {
        List<Word> margin = line(0.40, "SSN", "412", "55", "7531", "on", "file");
        List<RedactionTarget> added = TurnedLineCopies.covers(Map.of(1, List.of(margin)),
                Map.of(1, Set.of("412-55-7531")), List.of(UPRIGHT_COVER));

        assertEquals(1, added.size());
        RedactionTarget t = added.get(0);
        assertEquals(margin.get(1).top(), t.top(), 1e-9);
        assertEquals(margin.get(3).top() + margin.get(3).height() - margin.get(1).top(), t.height(), 1e-9);
    }

    @Test
    void anotherValueOnATurnedLineIsNotCovered() {
        List<Word> margin = line(0.40, "account", "412-55-7532", "and", "03/14/1962");
        assertTrue(TurnedLineCopies.covers(Map.of(1, List.of(margin)), Map.of(1, Set.of("412-55-7531")),
                List.of(UPRIGHT_COVER)).isEmpty(), "one digit off is another value: never covered here");
    }

    @Test
    void aValueCoveredOnlyOnAnotherPageIsNotCoveredHere() {
        List<Word> margin = line(0.40, "412-55-7531");
        assertTrue(TurnedLineCopies.covers(Map.of(1, List.of(margin)), Map.of(2, Set.of("412-55-7531")),
                List.of(new RedactionTarget(2, 0.4, 0.3, 0.15, 0.02))).isEmpty());
    }

    @Test
    void aCopyAlreadyUnderACoverGetsNoSecondOne() {
        List<Word> margin = line(0.40, "412-55-7531");
        Word w = margin.get(0);
        RedactionTarget existing = new RedactionTarget(1, w.left() - 0.002, w.top() - 0.002, w.width() + 0.004,
                w.height() + 0.004);
        assertTrue(TurnedLineCopies.covers(Map.of(1, List.of(margin)), Map.of(1, Set.of("412-55-7531")),
                List.of(UPRIGHT_COVER, existing)).isEmpty());
    }

    @Test
    void twoCopiesOnTurnedLinesAreEachCovered() {
        List<Word> first = line(0.20, "ref", "412-55-7531");
        List<Word> second = line(0.60, "412", "55", "7531", "again");
        List<RedactionTarget> added = TurnedLineCopies.covers(Map.of(1, List.of(first, second)),
                Map.of(1, Set.of("412-55-7531", "03/14/1962")), List.of(UPRIGHT_COVER));
        assertEquals(2, added.size());
    }

    @Test
    void aValueShorterThanTheFinalChecksFloorIsNeverCopied() {
        List<Word> margin = line(0.40, "page", "12", "of", "40");
        assertTrue(TurnedLineCopies.covers(Map.of(1, List.of(margin)), Map.of(1, Set.of("12")),
                List.of(UPRIGHT_COVER)).isEmpty());
    }

    @Test
    void aValueInsideALongerTurnedWordIsNotCoveredHere() {
        // Only a whole run of words: the final check still finds a value inside a longer word and stops (fails closed).
        List<Word> margin = line(0.40, "ID412557531X");
        assertTrue(TurnedLineCopies.covers(Map.of(1, List.of(margin)), Map.of(1, Set.of("412-55-7531")),
                List.of(UPRIGHT_COVER)).isEmpty());
    }

    @Test
    void lettersAreComparedAsTheFinalCheckComparesThem() {
        List<Word> margin = line(0.40, "issued", "to", "D-1234-567", "only");
        assertEquals(1, TurnedLineCopies.covers(Map.of(1, List.of(margin)), Map.of(1, Set.of("d1234567")),
                List.of(UPRIGHT_COVER)).size());
    }

    @Test
    void noTurnedLinesNothingAdded() {
        assertTrue(TurnedLineCopies.covers(Map.of(), Map.of(1, Set.of("412-55-7531")), List.of(UPRIGHT_COVER)).isEmpty());
    }
}
