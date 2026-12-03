package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.port.out.OcrPort;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0177: on a page with a picture Tesseract also reads the page as sparse text, and the words that reading finds
 * where the first found none join the page. The places are v6d-04's card at 220 dpi (1870 x 2420): Tesseract's
 * page-layout reading gave only the values; its sparse reading gave the field codes and labels beside them.
 */
class SparseRead0177Test {

    private static final int W = 1870, H = 2420;
    private static final String HEADER = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext";

    private final TesseractOcrAdapter adapter = new TesseractOcrAdapter(new TesseractOcrProperties());

    @Test
    void theFieldCodesTheFirstReadingLeftOutStandBeforeTheirValues() {
        List<String> first = tsv(
                word(2, 1, 824, 412, 209, 21, "90", "DJ6634960"),
                word(3, 1, 823, 466, 196, 21, "96", "06/04/1974"),
                word(4, 1, 823, 745, 196, 21, "97", "06/06/2022"));
        List<String> sparse = tsv(
                word(1, 1, 660, 418, 29, 19, "96", "4d"), word(1, 2, 700, 419, 51, 18, "96", "DLN"),
                word(1, 3, 824, 412, 209, 21, "91", "DJ6634960"),
                word(2, 1, 661, 475, 12, 18, "61", "3"), word(2, 2, 683, 475, 56, 18, "61", "DOB"),
                word(2, 3, 823, 466, 196, 21, "96", "06/04/1974"),
                word(3, 1, 660, 754, 78, 17, "14", "4aISs"),
                word(3, 2, 823, 745, 196, 21, "97", "06/06/2022"));
        OcrPort.OcrPageOutput page = adapter.parseTsv(first, sparse, W, H);
        assertEquals("4d DLN DJ6634960\n3 DOB 06/04/1974\n4aISs 06/06/2022", page.text());
        assertEquals(8, page.spans().size(), "every word keeps its place; the values once, not twice");
        assertEquals((0.90 + 0.96 + 0.97) / 3, page.confidence(), 1e-9, "the page confidence is the first reading's");
        // "4aISs" is kept although Tesseract scored it 0.14: it is read right, and a low score keeps no word out of
        // the first reading either.
        assertTrue(page.text().contains("4aISs"));
    }

    @Test
    void aSparseWordOverAFirstReadingWordIsNotAdded() {
        // The same value read differently: the first reading stands; nothing is read twice.
        List<String> first = tsv(word(1, 1, 823, 466, 196, 21, "96", "06/04/1974"));
        List<String> sparse = tsv(word(1, 1, 830, 468, 120, 19, "40", "06/04/"), word(1, 2, 952, 468, 66, 19, "40", "1974"));
        OcrPort.OcrPageOutput page = adapter.parseTsv(first, sparse, W, H);
        assertEquals("06/04/1974", page.text());
        assertEquals(1, page.spans().size());
    }

    @Test
    void noiseFromMarksAndPicturesIsNotAdded() {
        // v6-06's purchase page: the sparse reading read a mark four lines tall as "a" (0.18) between "Soc. Sec. #" and
        // the number, which cost the number its label. A short word read unsurely ("ete", 0.04) is noise too; a card's
        // field code read unsurely ("4aISs", 0.14) is kept.
        List<String> first = tsv(
                word(1, 1, 1034, 600, 41, 22, "87", "Soc."), word(1, 2, 1083, 598, 41, 20, "89", "Sec."),
                word(1, 3, 1130, 597, 13, 20, "89", "#"), word(1, 4, 1247, 585, 129, 27, "87", "310-47-7106"));
        List<String> sparse = tsv(
                word(1, 1, 1199, 576, 62, 102, "18", "a"),
                word(2, 1, 300, 900, 60, 22, "4", "ete"),
                word(3, 1, 300, 1200, 78, 20, "14", "4aISs"));
        OcrPort.OcrPageOutput page = adapter.parseTsv(first, sparse, W, H);
        assertEquals("Soc. Sec. # 310-47-7106\n4aISs", page.text());
    }

    @Test
    void withoutASparseReadingThePageIsReadAsBefore() {
        List<String> first = tsv(word(1, 1, 823, 466, 196, 21, "96", "06/04/1974"), word(1, 2, 1030, 466, 90, 21, "80", "BARROW"));
        assertEquals(adapter.parseTsv(first, W, H), adapter.parseTsv(first, List.of(), W, H));
    }

    @Test
    void sparseWordsOnTheirOwnRowStayOnTheirOwnLine() {
        // A word far below every value (a card's footer) forms its own line; it never joins a value's line.
        List<String> first = tsv(word(1, 1, 823, 466, 196, 21, "96", "06/04/1974"));
        List<String> sparse = tsv(word(1, 1, 661, 1500, 120, 18, "70", "SPECIMEN"));
        assertEquals("06/04/1974\nSPECIMEN", adapter.parseTsv(first, sparse, W, H).text());
    }

    @Test
    void theDebugTraceShowsWhatTheSparseReadingAddedAndWhyTheRestWasLeftOut() {
        // Design chat 10:00 (0177 answer A): the words the second reading added are recorded in 0181's trace.
        List<DebugTrace.Entry> recorded = new ArrayList<>();
        DebugTrace.install((target, entries, images, boxes) -> recorded.addAll(entries), false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6d-04", "card.pdf"), true)) {
            List<String> first = tsv(
                    word(1, 1, 1034, 600, 41, 22, "87", "Soc."), word(1, 2, 1247, 585, 129, 27, "87", "310-47-7106"));
            List<String> sparse = tsv(
                    word(1, 1, 1250, 586, 120, 26, "60", "310-47-7106"),
                    word(2, 1, 1199, 576, 62, 102, "18", "a"),
                    word(3, 1, 300, 900, 60, 22, "4", "ete"),
                    word(4, 1, 300, 1200, 78, 20, "14", "4aISs"));
            adapter.parseTsv(first, sparse, W, H, 3);
        } finally {
            DebugTrace.uninstall();
        }
        assertEquals(1, recorded.size());
        DebugTrace.Entry entry = recorded.getFirst();
        assertEquals(3, entry.page());
        assertEquals("ocr.sparseReading", entry.step());
        assertEquals(1L, entry.data().get("added"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> words = (List<Map<String, Object>>) entry.data().get("words");
        assertEquals(List.of("310-47-7106:FIRST_READING_HAS_A_WORD_THERE", "a:TOO_TALL", "ete:UNSURE", "4aISs:ADDED"),
                words.stream().map(w -> w.get("text") + ":" + w.get("outcome")).toList());
        assertEquals(List.of(300, 1200, 78, 20), words.get(3).get("boxPx"));
    }

    @Test
    void traceOffTheSparseReadingRecordsNothing() {
        assertFalse(DebugTrace.on());
        OcrPort.OcrPageOutput page = adapter.parseTsv(tsv(word(1, 1, 824, 412, 209, 21, "90", "DJ6634960")),
                tsv(word(1, 1, 660, 418, 29, 19, "96", "4d")), W, H, 3);
        assertEquals("4d DJ6634960", page.text());
    }

    private static List<String> tsv(String... words) {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        lines.addAll(List.of(words));
        return lines;
    }

    private static String word(int line, int n, int left, int top, int width, int height, String conf, String text) {
        return "5\t1\t1\t1\t" + line + "\t" + n + "\t" + left + "\t" + top + "\t" + width + "\t" + height + "\t" + conf + "\t" + text;
    }
}
