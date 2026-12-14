package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0237: a voided check's MICR line, as the reading service (docTR) placed its words on v6e-26's check (1870 x 2420;
 * digits made up). docTR gives the line as two pieces: the transit symbols and the routing number, and the account
 * number with the check number, the second starting with the left bar read as a tiny "I". That mark lies over the first
 * piece's ":" marks, and an overlap across the page meant "two rows of one column", so the line was split in two and
 * the check-line rule never saw the account number after the routing number. A small mark no longer makes an overlap.
 */
class CheckLineRow0237Test {

    private static final int W = 1870, H = 2420;
    private static final String HEADER = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext";

    private final TesseractOcrAdapter adapter = new TesseractOcrAdapter(new TesseractOcrProperties());

    @Test
    void theCheckLineStaysOneRowWhenOnlyASmallMarkOverlaps() {
        List<String> words = tsv(
                word(9, 1, 1, 321, 851, 14, 14, "76", "I"),
                word(9, 1, 2, 843, 846, 477, 59, "99", "1634772258931"),
                word(9, 1, 3, 1410, 846, 132, 47, "99", "1128"),
                word(8, 1, 1, 316, 856, 45, 54, "66", ":"),
                word(8, 1, 2, 349, 856, 47, 42, "99", ":"),
                word(8, 1, 3, 377, 846, 378, 62, "55", "231734776]:"));
        OcrPort.OcrPageOutput page = adapter.parseTsv(words, W, H);
        assertEquals(": : 231734776]: I 1634772258931 1128", page.text(), "one row, left to right");
    }

    @Test
    void theCheckLineStaysOneRowWhenTheSmallMarkIsAPieceOfItsOwn() {
        List<String> words = tsv(
                word(10, 1, 1, 321, 851, 14, 14, "76", "I"),
                word(9, 1, 1, 843, 846, 477, 59, "99", "1634772258931"),
                word(9, 1, 2, 1410, 846, 132, 47, "99", "1128"),
                word(8, 1, 1, 316, 856, 45, 54, "66", ":"),
                word(8, 1, 2, 349, 856, 47, 42, "99", ":"),
                word(8, 1, 3, 377, 846, 378, 62, "55", "231734776]:"));
        OcrPort.OcrPageOutput page = adapter.parseTsv(words, W, H);
        String text = page.text();
        assertEquals(1, text.lines().filter(l -> l.contains("231734776") && l.contains("1634772258931")).count(),
                "the routing and account numbers on one row: " + text.replaceAll("\\d", "d").replace('\n', '/'));
        assertTrue(text.indexOf("231734776") < text.indexOf("1634772258931"), "the routing number first");
    }

    @Test
    void twoRowsOfOneColumnThatOverlapStayTwoRows() {
        // Two lines of one paragraph, read as two pieces, one under the other: a real overlap across the page.
        List<String> words = tsv(
                word(1, 1, 1, 300, 800, 200, 40, "95", "Account"),
                word(1, 1, 2, 520, 800, 200, 40, "95", "holder"),
                word(2, 1, 1, 310, 860, 200, 40, "95", "Routing"),
                word(2, 1, 2, 530, 860, 200, 40, "95", "number"));
        OcrPort.OcrPageOutput page = adapter.parseTsv(words, W, H);
        assertEquals("Account holder\nRouting number", page.text());
    }

    @Test
    void aSmallMarkOnAnotherRowStillMakesNoJoin() {
        // A full stop under the first line's words is no reason to pull the next row's words up into it.
        List<String> words = tsv(
                word(1, 1, 1, 300, 800, 200, 40, "95", "Account"),
                word(1, 1, 2, 520, 800, 200, 40, "95", "holder"),
                word(2, 1, 1, 320, 878, 10, 10, "60", "."),
                word(2, 1, 2, 760, 860, 200, 40, "95", "number"));
        OcrPort.OcrPageOutput page = adapter.parseTsv(words, W, H);
        assertTrue(page.text().contains("\n"), "the second line stays its own row: " + page.text().replace('\n', '/'));
    }

    private static List<String> tsv(String... words) {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        lines.addAll(List.of(words));
        return lines;
    }

    private static String word(int block, int paragraph, int n, int left, int top, int width, int height, String conf,
                               String text) {
        return "5\t1\t" + block + "\t" + paragraph + "\t1\t" + n + "\t" + left + "\t" + top + "\t" + width + "\t" + height
                + "\t" + conf + "\t" + text;
    }
}
