package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A line printed up the left margin, read again turned by the reading service, comes back as one line whose words
 * stand one above the next, the first word lowest, their left edges a few pixels apart. With turned text on it stays one line in the order read, after the
 * page's upright lines; off, the reading is laid out as before. Made-up text; the card number is a standard test
 * number.
 */
class TurnedLineOrderTest {

    private static final String HEADER = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext";
    private static final int W = 2550;
    private static final int H = 3300;

    private static String word(int block, int n, int left, int top, int width, int height, String text) {
        return "5\t1\t" + block + "\t1\t1\t" + n + "\t" + left + "\t" + top + "\t" + width + "\t" + height + "\t99\t" + text;
    }

    /** An upright body line, then the margin's words up the page: each 35 wide, standing above the one before. */
    private static List<String> page() {
        List<String> lines = new ArrayList<>(List.of(HEADER,
                word(1, 1, 300, 560, 160, 40, "Purchaser:"), word(1, 2, 480, 560, 90, 40, "Jane"),
                word(1, 3, 590, 560, 140, 40, "Sample")));
        String[] margin = {"Dep", "card", "4111", "1111", "1111", "1111", "exp", "09/29"};
        int[] lean = {3, 9, 0, 0, 1, 1, 7, 0}; // a reader's turned boxes start a few pixels apart, as on a scan
        int bottom = 2450;
        for (int i = 0; i < margin.length; i++) {
            int height = 20 * margin[i].length() + 20;
            bottom -= height + 25;
            lines.add(word(2, i + 1, 90 + lean[i], bottom, 35, height, margin[i]));
        }
        return lines;
    }

    private static TesseractOcrAdapter adapter(boolean turned) {
        ReadingServiceClient client = new ReadingServiceClient("http://127.0.0.1:1", Duration.ofSeconds(1),
                Duration.ofSeconds(1)).withTurnedText(turned);
        return new TesseractOcrAdapter(new TesseractOcrProperties(), client);
    }

    @Test
    void onATurnedLineStaysOneLineInTheOrderReadAfterThePagesOwnLines() {
        OcrPort.OcrPageOutput out = adapter(true).parseTsv(page(), W, H);
        assertEquals("Purchaser: Jane Sample\nDep card 4111 1111 1111 1111 exp 09/29", out.text());
        assertEquals(11, out.spans().size(), "every word keeps its own box");
    }

    @Test
    void offTheReadingIsLaidOutAsBefore() {
        String text = adapter(false).parseTsv(page(), W, H).text();
        assertFalse(text.contains("4111 1111 1111 1111"), text);
    }

    @Test
    void anUprightLineIsNeverTakenForATurnedOne() {
        List<String> lines = List.of(HEADER, word(1, 1, 300, 560, 30, 40, "I"), word(1, 2, 340, 560, 30, 40, "1"),
                word(1, 3, 380, 560, 30, 40, "l"));
        assertEquals("I 1 l", adapter(true).parseTsv(lines, W, H).text());
    }

    @Test
    void aTurnedLineIsNeverJoinedToAnUprightRowBesideIt() {
        List<String> lines = new ArrayList<>(page());
        lines.add(word(3, 1, 200, 2300, 120, 40, "Initials"));
        String text = adapter(true).parseTsv(lines, W, H).text();
        assertTrue(text.endsWith("\nDep card 4111 1111 1111 1111 exp 09/29"), text);
    }
}
