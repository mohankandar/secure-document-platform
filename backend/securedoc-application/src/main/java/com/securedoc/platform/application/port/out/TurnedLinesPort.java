package com.securedoc.platform.application.port.out;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0328 (R1/R3; design chat 10 Dec 09:40): the turned lines of a PDF's pages (text printed at 90° or 270°, such as a
 * note in the margin), read the way the final check reads a burned page. The redaction step covers a turned run equal to
 * a value it already covers on that page.
 *
 * <p>Words stay in memory only. A page that cannot be read is left out of the map, and nothing is added for it: the
 * final check still reads the finished page. Never throws.
 */
public interface TurnedLinesPort {

    /** The turned lines of {@code pages} (1-based); each line is its words in reading order. Pages with none are absent. */
    Map<Integer, List<List<Word>>> turnedLines(InputStream pdf, Set<Integer> pages);

    /** A word and its box, as page fractions with a top-left origin. */
    record Word(String text, double left, double top, double width, double height) {
        /** No text. */
        @Override
        public String toString() {
            return "Word[" + left + "," + top + "," + width + "," + height + "]";
        }
    }
}
