package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TesseractOcrAdapterSpatialReadingOrderTest {

    @Test
    void reconstructsFormRowsAcrossTesseractBlocksSoSensitiveLabelsStayWithValues() {
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(new TesseractOcrProperties());

        List<String> tsv = new ArrayList<>();
        tsv.add("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext");

        // Tesseract commonly places all left-column labels in one block...
        addWords(tsv, 1, 1, 100, 90, "Applicant", "Name:");
        addWords(tsv, 1, 2, 130, 90, "Contract", "Number:");
        addWords(tsv, 1, 3, 160, 90, "Social", "Security", "Number:");
        addWords(tsv, 1, 4, 190, 90, "Date", "of", "Birth:");
        addWords(tsv, 1, 5, 220, 90, "Credit", "Card", "Number:");
        addWords(tsv, 1, 6, 250, 90, "Credit", "Score:");
        addWords(tsv, 1, 7, 280, 90, "Issue", "Date:");
        addWords(tsv, 1, 8, 310, 90, "Reference", "Number:");

        // ...and all right-column values in a later block even though they share visual rows.
        addWords(tsv, 2, 1, 100, 430, "Casey", "Rowan");
        addWords(tsv, 2, 2, 130, 430, "00042-2601234");
        addWords(tsv, 2, 3, 160, 430, "487-65-4323"); // task 0188: a 9xx value would be an ITIN
        addWords(tsv, 2, 4, 190, 430, "02/21/1974");
        addWords(tsv, 2, 5, 220, 430, "6011", "111111111117");
        addWords(tsv, 2, 6, 250, 430, "768");
        addWords(tsv, 2, 7, 280, 430, "04/19/2026");
        addWords(tsv, 2, 8, 310, 430, "402199001177");

        var output = adapter.parseTsv(tsv, 1000, 1400);

        assertTrue(output.text().contains("Social Security Number: 487-65-4323"));
        assertTrue(output.text().contains("Date of Birth: 02/21/1974"));
        assertTrue(output.text().contains("Credit Card Number: 6011 111111111117"));
        assertTrue(output.text().contains("Credit Score: 768"));
        assertTrue(output.text().contains("Reference Number: 402199001177"));

        var detected = new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(15, output.text())));
        Set<String> types = detected.entities().stream()
                .map(entity -> entity.entityType())
                .collect(Collectors.toSet());

        assertEquals(Set.of("SSN", "DATE_OF_BIRTH", "CREDIT_CARD_NUMBER", "CREDIT_SCORE"), types);
    }

    /**
     * Task 0168: v6's sloping credit authorisations (made-up words). The consent paragraph's rows slope down by about 3
     * degrees, so one row ends lower than the next row starts. The earlier rebuild let a row's band grow with each word
     * and interleaved the rows into one line; "born <date>" and "ending in <four>" were then never side by side.
     */
    @Test
    void aSlopingParagraphKeepsEachRowWholeSoItsLabelsStayWithTheirValues() {
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(new TesseractOcrProperties());
        List<String> tsv = new ArrayList<>();
        tsv.add("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext");
        double slope = 0.052;
        addSloped(tsv, 1, 1, 1, 120, 400, slope, "I,", "Jane", "Q.", "Sample,", "born", "March", "3,", "1970,", "Social",
                "Security", "number", "ending", "in", "4321,", "authorize", "Example", "Savings", "Bank");
        addSloped(tsv, 1, 1, 2, 120, 430, slope, "and", "its", "agents", "to", "obtain", "a", "consumer", "report", "from",
                "any", "consumer", "reporting", "agency", "in", "connection", "with", "my", "loan");
        addSloped(tsv, 1, 1, 3, 120, 460, slope, "application", "and", "any", "later", "review", "of", "that", "credit",
                "under", "the", "Fair", "Credit", "Reporting", "Act", "as", "it", "applies", "here.");

        var output = adapter.parseTsv(tsv, 2000, 2600);

        List<String> lines = List.of(output.text().split("\n"));
        assertEquals(3, lines.size(), "three rows stay three lines");
        assertEquals("I, Jane Q. Sample, born March 3, 1970, Social Security number ending in 4321, authorize Example"
                + " Savings Bank", lines.get(0));
        assertTrue(lines.get(1).startsWith("and its agents"));
        assertTrue(lines.get(2).startsWith("application and"));

        var spans = output.spans().stream().map(s -> new com.securedoc.platform.application.port.out.TextExtractionPort
                .TextSpan(s.startOffset(), s.endOffset(), s.left(), s.top(), s.width(), s.height(), s.confidence()))
                .toList();
        var found = new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(1, output.text(), spans))).entities();
        Set<String> covered = found.stream().filter(e -> e.reasonCode() == null)
                .map(e -> e.entityType() + "=" + output.text().substring(e.startOffset(), e.endOffset()))
                .collect(Collectors.toSet());
        assertTrue(covered.contains("DATE_OF_BIRTH=March 3, 1970"), covered.toString());
        assertTrue(covered.contains("SSN=4321"), covered.toString());
    }

    /** Task 0168: a label in one block and its value in another still make one row when the row slopes. */
    @Test
    void aLabelAndItsValueInTwoBlocksStayOneRowOnASlope() {
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(new TesseractOcrProperties());
        List<String> tsv = new ArrayList<>();
        tsv.add("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext");
        double slope = 0.052;
        addSloped(tsv, 1, 1, 1, 100, 300, slope, "Social", "Security", "Number:");
        addSloped(tsv, 1, 1, 2, 100, 340, slope, "Date", "of", "Birth:");
        // The values, read later as their own block, start 700 px to the right: 36 px lower on the slope, which is
        // nearer the next row's label than their own by height alone.
        addSloped(tsv, 2, 1, 1, 800, 300 + (int) Math.round(slope * 700), slope, "987-65-4323");
        addSloped(tsv, 2, 1, 2, 800, 340 + (int) Math.round(slope * 700), slope, "02/21/1974");

        var output = adapter.parseTsv(tsv, 1700, 2200);

        assertEquals(List.of("Social Security Number: 987-65-4323", "Date of Birth: 02/21/1974"),
                List.of(output.text().split("\n")));
    }

    /** Task 0168: two rows of one column never join, however close a slope brings them. */
    @Test
    void twoRowsOfOneColumnNeverJoin() {
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(new TesseractOcrProperties());
        List<String> tsv = new ArrayList<>();
        tsv.add("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext");
        addWords(tsv, 1, 1, 100, 100, "Account", "holder");
        addWords(tsv, 2, 1, 108, 100, "Routing", "number");

        var output = adapter.parseTsv(tsv, 1000, 1400);

        assertEquals(2, output.text().split("\n").length, output.text());
    }

    /** Words of one Tesseract line along a slope (pixels down per pixel across). */
    private static void addSloped(List<String> tsv, int block, int paragraph, int line, int startLeft, int top,
                                  double slope, String... words) {
        int left = startLeft;
        for (int i = 0; i < words.length; i++) {
            String text = words[i];
            int width = Math.max(24, text.length() * 14);
            int wordTop = top + (int) Math.round(slope * (left - startLeft));
            tsv.add(String.join("\t", "5", "1", Integer.toString(block), Integer.toString(paragraph),
                    Integer.toString(line), Integer.toString(i + 1), Integer.toString(left), Integer.toString(wordTop),
                    Integer.toString(width), "22", "93.0", text));
            left += width + 12;
        }
    }

    private static void addWords(List<String> tsv,
                                 int block,
                                 int line,
                                 int top,
                                 int startLeft,
                                 String... words) {
        int left = startLeft;
        for (int i = 0; i < words.length; i++) {
            String text = words[i];
            int width = Math.max(30, text.length() * 9);
            tsv.add(String.join("\t",
                    "5", "1", Integer.toString(block), "1", Integer.toString(line), Integer.toString(i + 1),
                    Integer.toString(left), Integer.toString(top), Integer.toString(width), "18", "96.0", text));
            left += width + 10;
        }
    }
}
