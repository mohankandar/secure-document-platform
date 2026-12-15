package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TurnedLinesPort.Word;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0395 (group A): a state disclosure prints a card number twice, once in its table and once in a margin note
 * ("card auth 4### #### #### ####"). The platform's reading left the margin line out, so only the table copy was covered
 * and the check of the redacted copy (standard reading) found the other and stopped the case. With
 * {@code securedoc.redaction.same-page-copies.enabled} the standard reading's lines are searched for runs equal to a
 * covered value of their page, and each copy not already covered gets a cover. Made-up values.
 */
class Task0395SamePageCopiesTest {

    private static final String CARD = "4111 1111 1111 1111";

    /** A page text with one span per word; each line one row down. */
    private static PageText page(String... lines) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int row = 0; row < lines.length; row++) {
            int lineStart = text.length();
            String line = lines[row];
            int i = 0;
            while (i < line.length()) {
                if (line.charAt(i) == ' ') { i++; continue; }
                int j = i;
                while (j < line.length() && line.charAt(j) != ' ') j++;
                spans.add(new TextSpan(lineStart + i, lineStart + j, 0.05 + i * 0.01, 0.1 + row * 0.05,
                        (j - i) * 0.01, 0.02, 0.9));
                i = j;
            }
            text.append(line).append('\n');
        }
        return new PageText(1, 612, 792, text.toString(), spans);
    }

    private static final PageText DISCLOSURE = page(
            "STATE DISCLOSURE",
            "Card number " + CARD + " Amount 500.00",
            "Signed by the purchaser",
            "card auth " + CARD + " ref 7734");

    /** The cover detection made: the table copy (line 2). */
    private static RedactionTarget tableCover() {
        List<Word> words = SamePageCopies.lines(DISCLOSURE).get(1);
        Word first = words.get(2);
        Word last = words.get(5);
        return new RedactionTarget(1, first.left(), first.top(), last.left() + last.width() - first.left(), first.height());
    }

    @Test
    void theLinesFollowThePageTextWordByWord() {
        List<List<Word>> lines = SamePageCopies.lines(DISCLOSURE);
        assertEquals(4, lines.size());
        assertEquals(List.of("card", "auth", "4111", "1111", "1111", "1111", "ref", "7734"),
                lines.get(3).stream().map(Word::text).toList());
    }

    @Test
    void theMarginCopyOfACoveredValueGetsACoverAndTheCoveredCopyNone() {
        List<RedactionTarget> added = SamePageCopies.covers(Map.of(1, SamePageCopies.lines(DISCLOSURE)),
                Map.of(1, Set.of(CARD)), List.of(tableCover()));
        assertEquals(1, added.size(), added.toString());
        RedactionTarget margin = added.get(0);
        assertEquals(0.1 + 3 * 0.05, margin.top(), 1e-9, "on the margin line");
        assertTrue(margin.left() > 0.1, "from the first digit group, not the words before it");
    }

    private static final com.securedoc.platform.application.port.out.PdfRedactionPort.KeptDigits KEPT =
            new com.securedoc.platform.application.port.out.PdfRedactionPort.KeptDigits("1111", 0.21);

    private static Map<String, com.securedoc.platform.application.port.out.PdfRedactionPort.KeptDigits> kept(
            String value) {
        return Map.of(com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues
                .comparable(value), KEPT);
    }

    /**
     * Owner 14 Dec 07:35 ("keep the last four digits, everywhere; covering the second copy misleads customers"): a
     * copy of a value whose cover keeps its last four gets the same cover, with the same four kept.
     */
    @Test
    void theCopyOfAValueThatKeepsItsLastFourKeepsTheSameFour() {
        SamePageCopies.Copies copies = SamePageCopies.covers(Map.of(1, SamePageCopies.lines(DISCLOSURE)),
                Map.of(1, Set.of(CARD)), List.of(tableCover().keeping(KEPT)), kept(CARD));
        assertEquals(1, copies.added().size(), copies.added().toString());
        var copyKept = copies.added().get(0).kept();
        assertTrue(copyKept != null && copyKept.are("1111"), "the copy keeps the original's four");
        assertEquals(4.0 / CARD.length(), copyKept.share(), 1e-9, "printed the same way: the same share");
        assertEquals(0, copies.keptNotPlaced());
    }

    /**
     * C's review 08:33: the kept share is the four's part of the value as printed. A copy printed with separators is
     * longer than its original, so the original's share would leave more than the four visible on the copy ("-6789"
     * and part of the "5"). The copy gets its own share, 4 / its printed length.
     */
    @Test
    void aCopyPrintedLongerThanItsOriginalGetsItsOwnShare() {
        PageText form = page("SSN 123456789 on file", "ref 123-45-6789");
        Word original = SamePageCopies.lines(form).get(0).get(1);
        com.securedoc.platform.application.port.out.PdfRedactionPort.KeptDigits originalKept =
                new com.securedoc.platform.application.port.out.PdfRedactionPort.KeptDigits("6789", 4.0 / 9);
        RedactionTarget cover = new RedactionTarget(1, original.left(), original.top(), original.width(),
                original.height()).keeping(originalKept);
        SamePageCopies.Copies copies = SamePageCopies.covers(Map.of(1, SamePageCopies.lines(form)),
                Map.of(1, Set.of("123456789")), List.of(cover),
                Map.of(com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues
                        .comparable("123456789"), originalKept));
        assertEquals(1, copies.added().size(), copies.added().toString());
        var copyKept = copies.added().get(0).kept();
        assertTrue(copyKept != null && copyKept.are("6789"), "the copy keeps the same four");
        assertEquals(4.0 / 11, copyKept.share(), 1e-9, "its share is of its own printed form");
        assertEquals(0, copies.keptNotPlaced());
    }

    /** A copy whose four can't be placed exactly (it runs over three lines) is covered in full: fail closed, counted. */
    @Test
    void aKeptValuesCopyOverSeveralLinesIsCoveredInFullAndCounted() {
        String amex = "3782 822463 11111";
        PageText margin = page("Card number " + amex, "3782", "822463", "11111");
        List<Word> table = SamePageCopies.lines(margin).get(0);
        RedactionTarget tableCover = new RedactionTarget(1, table.get(2).left(), table.get(2).top(),
                table.get(4).left() + table.get(4).width() - table.get(2).left(), table.get(2).height()).keeping(KEPT);
        SamePageCopies.Copies copies = SamePageCopies.covers(Map.of(1, SamePageCopies.lines(margin)),
                Map.of(1, Set.of(amex)), List.of(tableCover), kept(amex));
        assertEquals(3, copies.added().size(), copies.added().toString());
        assertTrue(copies.added().stream().allMatch(t -> t.kept() == null), "no piece keeps a guessed four");
        assertEquals(3, copies.keptNotPlaced());
    }

    /** A value that keeps nothing: its copy keeps nothing (the map names only kept values). */
    @Test
    void aCopyOfAValueCoveredInFullKeepsNothing() {
        SamePageCopies.Copies copies = SamePageCopies.covers(Map.of(1, SamePageCopies.lines(DISCLOSURE)),
                Map.of(1, Set.of(CARD)), List.of(tableCover()), Map.of());
        assertEquals(1, copies.added().size());
        assertEquals(null, copies.added().get(0).kept());
    }

    @Test
    void aValueNotCoveredOnThePageAddsNothing() {
        assertEquals(List.of(), SamePageCopies.covers(Map.of(1, SamePageCopies.lines(DISCLOSURE)),
                Map.of(1, Set.of("5500 0000 0000 0004")), List.of(tableCover())));
        assertEquals(List.of(), SamePageCopies.covers(Map.of(1, SamePageCopies.lines(DISCLOSURE)),
                Map.of(2, Set.of(CARD)), List.of(tableCover())), "a value covered on another page only");
    }

    @Test
    void aCopyPrintedDownTheMarginOverThreeLinesGetsOneCoverPerLine() {
        // ts1w-13 / -31: an Amex-shaped number read as three rows (4, 6 and 5 digits) of the sideways margin note.
        String amex = "3782 822463 10005";
        PageText margin = page(
                "STATE DISCLOSURE",
                "Card number " + amex + " Amount 500.00",
                "3782",
                "822463",
                "10005",
                "Signed by the purchaser");
        List<Word> table = SamePageCopies.lines(margin).get(1);
        RedactionTarget tableCover = new RedactionTarget(1, table.get(2).left(), table.get(2).top(),
                table.get(4).left() + table.get(4).width() - table.get(2).left(), table.get(2).height());
        List<RedactionTarget> added = SamePageCopies.covers(Map.of(1, SamePageCopies.lines(margin)),
                Map.of(1, Set.of(amex)), List.of(tableCover));
        assertEquals(3, added.size(), added.toString());
        for (int k = 0; k < 3; k++) assertEquals(0.1 + (2 + k) * 0.05, added.get(k).top(), 1e-9);
        assertTrue(added.stream().noneMatch(t -> t.top() > 0.1 + 4 * 0.05 + 1e-9), "nothing on the line after");
    }

    @Test
    void aRunBrokenByAnotherWordIsNoCopy() {
        PageText broken = page("Card " + CARD, "4111 1111 ref 1111 1111");
        List<Word> first = SamePageCopies.lines(broken).get(0);
        RedactionTarget cover = new RedactionTarget(1, first.get(1).left(), first.get(1).top(), 0.3, 0.02);
        assertEquals(List.of(), SamePageCopies.covers(Map.of(1, SamePageCopies.lines(broken)), Map.of(1, Set.of(CARD)),
                List.of(cover)));
    }

    @Test
    void aSpanWithoutABoxOrCharactersIsNoWord() {
        PageText odd = new PageText(1, 612, 792, "a  b\n", List.of(new TextSpan(0, 1, 0.1, 0.1, 0.0, 0.02, 0.9),
                new TextSpan(1, 3, 0.2, 0.1, 0.02, 0.02, 0.9), new TextSpan(3, 4, 0.3, 0.1, 0.01, 0.02, 0.9)));
        assertEquals(List.of(List.of("b")), SamePageCopies.lines(odd).stream()
                .map(l -> l.stream().map(Word::text).toList()).toList());
    }
}
