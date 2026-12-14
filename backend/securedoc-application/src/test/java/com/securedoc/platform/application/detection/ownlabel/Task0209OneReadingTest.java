package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0209 (design chat 4 Dec 14:57; A's 0207 F3): one reading per place. A word lying on a word read earlier with the
 * same characters is that reading again and is left out; a word whose characters differ is never left out. Made-up
 * values.
 */
class Task0209OneReadingTest {

    @Test
    void aRowReadTwiceIsReadOnce() {
        PageText page = new Page()
                .line().word("Social", 0.10, 0.20, 0.06).word("Security", 0.17, 0.20, 0.08).word("412557531", 0.26, 0.20, 0.09)
                .line().word("Social", 0.1003, 0.2002, 0.06).word("Security", 0.1703, 0.2002, 0.08)
                .word("412557531", 0.2603, 0.2002, 0.09).build();
        assertEquals(List.of("Social", "Security", "412557531"), texts(PageWords.fromPageText(page)));
    }

    @Test
    void aLayerOfOneWordPerCharacterOverAWordIsReadOnce() {
        Page page = new Page().line().word("412557531", 0.26, 0.20, 0.09).line();
        String digits = "412557531";
        for (int i = 0; i < digits.length(); i++) page.word(digits.substring(i, i + 1), 0.26 + i * 0.01, 0.2002, 0.01);
        assertEquals(List.of("412557531"), texts(PageWords.fromPageText(page.build())));
    }

    @Test
    void aWordReadDifferentlyAtThePlaceIsKept() {
        // The layer misreads a label word and a digit: both stay, as they are another reading (never dropped).
        PageText page = new Page()
                .line().word("Birth", 0.10, 0.20, 0.05).word("412557531", 0.26, 0.20, 0.09)
                .line().word("Bkth", 0.1003, 0.2002, 0.05).word("412557581", 0.2603, 0.2002, 0.09).build();
        assertEquals(List.of("Birth", "412557531", "Bkth", "412557581"), texts(PageWords.fromPageText(page)));
        // One character per word, one of them different from the word under it: that character stays.
        Page chars = new Page().line().word("742", 0.30, 0.40, 0.03).line();
        String read = "782";
        for (int i = 0; i < read.length(); i++) chars.word(read.substring(i, i + 1), 0.30 + i * 0.01, 0.4002, 0.01);
        assertEquals(List.of("742", "8"), texts(PageWords.fromPageText(chars.build())));
    }

    @Test
    void theSameWordElsewhereIsKept() {
        // The same value in two places on the page (two rows): both stay.
        PageText page = new Page().line().word("412557531", 0.26, 0.20, 0.09)
                .line().word("412557531", 0.26, 0.40, 0.09).build();
        assertEquals(List.of("412557531", "412557531"), texts(PageWords.fromPageText(page)));
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static List<String> texts(PageWords words) {
        return words.words().stream().map(PageWord::text).toList();
    }

    /** A read page built line by line, word by word: text, left, top, width (height 0.012). */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page line() {
            if (!text.isEmpty()) text.append('\n');
            return this;
        }

        Page word(String word, double left, double top, double width) {
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
