package com.securedoc.platform.application.detection.ownlabel;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A word of letters joined by slashes splits into its words, each with its share of the box, only around a label word. */
class SlashGluedLabelTest {

    private static PageWord word(String text) {
        return new PageWord(text, 0, text.length(), 100, 50, 10 * text.length(), 12, 0.9);
    }

    @Test
    void aSlashGluedLabelWordSplitsIntoItsWordsWithTheirShareOfTheBox() {
        List<PageWord> out = PageWords.slashSplit(List.of(word("NACIMIENTO/DATE")));
        assertEquals(List.of("NACIMIENTO", "DATE"), out.stream().map(PageWord::text).toList());
        assertEquals(100, out.get(0).left(), 1e-9);
        assertEquals(100, out.get(0).width(), 1e-9);
        assertEquals(210, out.get(1).left(), 1e-9);
        assertEquals(40, out.get(1).width(), 1e-9);
        assertEquals(11, out.get(1).start());
        assertEquals(15, out.get(1).end());
    }

    @Test
    void slashedWordsWithNoLabelWordStayWhole() {
        assertEquals(List.of("and/or"), PageWords.slashSplit(List.of(word("and/or"))).stream().map(PageWord::text).toList());
        assertEquals(List.of("14/03/1962"),
                PageWords.slashSplit(List.of(word("14/03/1962"))).stream().map(PageWord::text).toList());
    }
}
