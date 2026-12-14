package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.infrastructure.extraction.TurnedText;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (3b, NV "Savings"): the burn's hidden text writes a turned OCR word turned, a short word stacked with it too, so the
 * finished page's turned-text reading (task 0300) sees the note as one turned line. Made-up words and values.
 */
class BurnTurnedWordsTest {

    /** {word, left, top, width, height} in page fractions, in the OCR's order. */
    private static OcrPort.OcrPageOutput ocr(Object[]... words) {
        StringBuilder text = new StringBuilder();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append('\n');
            int start = text.length();
            text.append((String) w[0]);
            spans.add(new OcrPort.OcrTextSpan(start, text.length(), (double) w[1], (double) w[2], (double) w[3],
                    (double) w[4], 0.9));
        }
        return new OcrPort.OcrPageOutput(text.toString(), spans, 0.9);
    }

    /** An upright label, then a note turned to read down the right margin: "ROUTE", "TO" (two characters), "FILE". */
    private static final OcrPort.OcrPageOutput PAGE = ocr(
            new Object[]{"Savings", 0.10, 0.25, 0.08, 0.012},
            new Object[]{"ROUTE", 0.90, 0.30, 0.015, 0.050},
            new Object[]{"TO", 0.90, 0.355, 0.015, 0.018},
            new Object[]{"FILE", 0.90, 0.378, 0.015, 0.040});

    private static String[] burn(boolean on) throws Exception {
        PdfBoxBurnFlatRedactionAdapter burn = new PdfBoxBurnFlatRedactionAdapter();
        burn.burnTurnedWords(on);
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            burn.addInvisibleText(doc, page, PAGE);
            return new String[]{TurnedText.textOf(doc, 1), new PDFTextStripper().getText(doc)};
        }
    }

    @Test
    void offEveryWordIsWrittenUprightAsBefore() throws Exception {
        String[] read = burn(false);
        assertEquals("", read[0].strip());
        assertTrue(read[1].contains("Savings") && read[1].contains("ROUTE"), "all upright");
    }

    @Test
    void onTheTurnedNoteReadsAsOneTurnedLineInOrderAndTheLabelStaysUpright() throws Exception {
        String[] read = burn(true);
        assertEquals("ROUTE TO FILE", read[0].strip().replaceAll("\\s+", " "));
        assertFalse(read[0].contains("Savings"), "the upright label is not turned");
        assertTrue(read[1].contains("Savings"));
    }

    @Test
    void aLoneTallWordStaysUpright() throws Exception {
        PdfBoxBurnFlatRedactionAdapter burn = new PdfBoxBurnFlatRedactionAdapter();
        burn.burnTurnedWords(true);
        OcrPort.OcrPageOutput lone = ocr(new Object[]{"iss", 0.10, 0.10, 0.012, 0.030},
                new Object[]{"03/11/2021", 0.20, 0.10, 0.08, 0.012});
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            burn.addInvisibleText(doc, page, lone);
            assertEquals("", TurnedText.textOf(doc, 1).strip());
        }
    }

    @Test
    void anUprightShortWordNextToNothingTurnedStaysUpright() throws Exception {
        PdfBoxBurnFlatRedactionAdapter burn = new PdfBoxBurnFlatRedactionAdapter();
        burn.burnTurnedWords(true);
        OcrPort.OcrPageOutput upright = ocr(new Object[]{"No", 0.10, 0.10, 0.02, 0.012},
                new Object[]{"12", 0.10, 0.115, 0.02, 0.012});
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            burn.addInvisibleText(doc, page, upright);
            assertEquals("", TurnedText.textOf(doc, 1).strip());
        }
    }

    // C's look 15:46, change 1: one direction per column, so a turned value of several words reads back as one line.

    private static String turnedRead(PdfBoxBurnFlatRedactionAdapter burn, OcrPort.OcrPageOutput words) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            burn.addInvisibleText(doc, page, words);
            return TurnedText.textOf(doc, 1);
        }
    }

    /** A made-up SSN of three words turned down the margin, its middle word of two characters. */
    private static final OcrPort.OcrPageOutput TURNED_SSN_DOWN = ocr(
            new Object[]{"123", 0.90, 0.30, 0.015, 0.030},
            new Object[]{"45", 0.90, 0.335, 0.015, 0.018},
            new Object[]{"6789", 0.90, 0.358, 0.015, 0.040});

    /** The same value read bottom to top (the OCR's order up the column). */
    private static final OcrPort.OcrPageOutput TURNED_SSN_UP = ocr(
            new Object[]{"123", 0.90, 0.368, 0.015, 0.030},
            new Object[]{"45", 0.90, 0.345, 0.015, 0.018},
            new Object[]{"6789", 0.90, 0.300, 0.015, 0.040});

    @Test
    void aTurnedValueOfSeveralWordsReadsBackAsOneLineInOrderAndTheFinalCheckFindsIt() throws Exception {
        PdfBoxBurnFlatRedactionAdapter burn = new PdfBoxBurnFlatRedactionAdapter();
        burn.burnTurnedWords(true);
        for (OcrPort.OcrPageOutput page : List.of(TURNED_SSN_DOWN, TURNED_SSN_UP)) {
            String read = turnedRead(burn, page);
            assertEquals("123 45 6789", read.strip().replaceAll("\\s+", " "));
            assertTrue(com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues
                    .of(List.of("123-45-6789")).find(read) != null, "the final check's value match sees it");
        }
    }

    @Test
    void everyWordOfOneColumnTakesTheColumnsDirection() {
        java.util.Map<OcrPort.OcrTextSpan, Boolean> down = PdfBoxBurnFlatRedactionAdapter.turnedWords(TURNED_SSN_DOWN, 612, 792);
        assertEquals(3, down.size());
        assertEquals(java.util.Set.of(false), java.util.Set.copyOf(down.values()));
        java.util.Map<OcrPort.OcrTextSpan, Boolean> up = PdfBoxBurnFlatRedactionAdapter.turnedWords(TURNED_SSN_UP, 612, 792);
        assertEquals(java.util.Set.of(true), java.util.Set.copyOf(up.values()));
    }

    // Change 2: with the turned-text reading off, every word is written upright, as before.

    @Test
    void withTheTurnedTextReadingOffNothingIsWrittenTurned() throws Exception {
        PdfBoxBurnFlatRedactionAdapter burn = new PdfBoxBurnFlatRedactionAdapter();
        burn.burnTurnedWords(true);
        burn.turnedText(false);
        assertFalse(burn.writesTurned());
        assertEquals("", turnedRead(burn, PAGE).strip());
    }
}
