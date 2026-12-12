package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.TurnedLinesPort.Word;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0328: the turned lines of a page, read as the final check reads a burned page. Made-up values only. */
class TesseractTurnedLinesTest {

    private static final String HEADER = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext";

    private static String word(int block, int line, int word, int l, int t, int w, int h, String text) {
        return "5\t1\t" + block + "\t1\t" + line + "\t" + word + "\t" + l + "\t" + t + "\t" + w + "\t" + h + "\t90\t" + text;
    }

    @Test
    void aLineTallerThanTwoAndAHalfTimesItsWidthIsTurnedAndKeepsItsWordsInOrder() {
        List<String> tsv = List.of(HEADER,
                "4\t1\t1\t1\t1\t0\t100\t100\t400\t30\t-1\t", // a line row: not a word
                word(1, 1, 1, 100, 100, 150, 30, "Borrower"),
                word(1, 1, 2, 260, 100, 200, 30, "412-55-7531"),
                word(2, 1, 1, 20, 400, 30, 120, "copy"),
                word(2, 1, 2, 20, 530, 30, 260, "412-55-7531"),
                word(2, 1, 3, 20, 800, 30, 90, "kept"));

        List<List<Word>> lines = TesseractTurnedLines.turned(tsv, 1000, 2000);

        assertEquals(1, lines.size(), "only the turned line");
        List<Word> turned = lines.get(0);
        assertEquals(List.of("copy", "412-55-7531", "kept"), turned.stream().map(Word::text).toList());
        assertEquals(0.02, turned.get(1).left(), 1e-9);
        assertEquals(0.265, turned.get(1).top(), 1e-9);
        assertEquals(0.03, turned.get(1).width(), 1e-9);
        assertEquals(0.13, turned.get(1).height(), 1e-9);
    }

    @Test
    void aLineOnlyTwiceAsTallAsWideIsNotTurned() {
        List<String> tsv = List.of(HEADER, word(1, 1, 1, 20, 400, 50, 100, "x7"));
        assertTrue(TesseractTurnedLines.turned(tsv, 1000, 1000).isEmpty());
    }

    @Test
    void blankAndMalformedRowsAreSkipped() {
        List<String> tsv = List.of(HEADER, "5\t1\t1\t1\t1\t1\t20\t400\t30\t120\t-1\t ", "5\t1\t1\t1\t1\t2\tx\t400\t30\t120\t90\tword",
                "garbage");
        assertTrue(TesseractTurnedLines.turned(tsv, 1000, 1000).isEmpty());
    }

    @Test
    void onAPageWithANotePrintedAt90DegreesItsWordsAreReadAndTheUprightLinesAreNot() throws Exception {
        byte[] pdf = pageWithATurnedNote();

        Map<Integer, List<List<Word>>> lines = new TesseractTurnedLines(new TesseractOcrProperties())
                .turnedLines(new ByteArrayInputStream(pdf), Set.of(1));

        assertEquals(Set.of(1), lines.keySet());
        String turned = lines.get(1).stream().flatMap(List::stream).map(Word::text)
                .reduce("", (a, b) -> a + RedactedValues.comparable(b));
        assertTrue(turned.contains("412557531"), "the turned note's value is read");
        assertFalse(turned.contains("borrower"), "an upright line is never a turned line");
        for (List<Word> line : lines.get(1)) {
            for (Word w : line) assertTrue(w.left() < 0.15, "every turned word lies in the left margin");
        }
    }

    @Test
    void aPageNotAskedForIsNotReadAndNothingThrows() throws Exception {
        var reader = new TesseractTurnedLines(new TesseractOcrProperties());
        assertTrue(reader.turnedLines(new ByteArrayInputStream(pageWithATurnedNote()), Set.of(5)).isEmpty());
        assertTrue(reader.turnedLines(new ByteArrayInputStream(new byte[]{1, 2, 3}), Set.of(1)).isEmpty(),
                "not a PDF: nothing, never an exception");
    }

    private static byte[] pageWithATurnedNote() throws Exception {
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(612, 792));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = 700;
                for (String line : List.of("State disclosure for a test buyer", "Borrower SSN: 412-55-7531",
                        "The buyer has read this disclosure in full")) {
                    cs.beginText();
                    cs.setFont(font, 14);
                    cs.newLineAtOffset(90, y);
                    cs.showText(line);
                    cs.endText();
                    y -= 40;
                }
                // A note printed up the left margin, read from the bottom up.
                cs.beginText();
                cs.setFont(font, 12);
                cs.setTextMatrix(Matrix.getRotateInstance(Math.PI / 2, 40, 180));
                cs.showText("File copy for buyer 412-55-7531 kept with this disclosure");
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
