package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0164 (owner D7, audit: the page mean left out unreadable words): every word counts in the page's mean. */
class OcrPageMean0164Test {

    private static String word(int n, int left, String confidence, String text) {
        return "5\t1\t1\t1\t1\t" + n + "\t" + left + "\t10\t40\t12\t" + confidence + "\t" + text;
    }

    @Test
    void wordsTesseractCouldNotScoreCountAsZeroInThePagesMean() {
        List<String> tsv = List.of("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext",
                word(1, 10, "90", "Account"), word(2, 60, "90", "holder"), word(3, 110, "0", "x7#"), word(4, 160, "-1", "q;"));
        OcrPort.OcrPageOutput out = new TesseractOcrAdapter(new TesseractOcrProperties()).parseTsv(tsv, 400, 100);
        assertEquals(0.45, out.confidence(), 1e-9, "(0.9 + 0.9 + 0 + 0) / 4, not 0.9");
        assertEquals(4, out.spans().size(), "every word keeps its place");
    }
}
