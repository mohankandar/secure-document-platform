package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0300: turned text read as words (made-up values only). */
class TurnedTextTest {

    private static final String BODY = "Purchaser acknowledges receipt of the disclosures.";
    private static final String NOTE = "ID chk - SSN 412-55-7531 ok";

    /** A typed page: one upright sentence and, if {@code angle} is given, a note turned by that angle at (x, y). */
    private static byte[] page(Float angle, float x, float y, int pageTurn) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            page.setRotation(pageTurn);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 11);
                cs.newLineAtOffset(72, 600);
                cs.showText(BODY);
                cs.endText();
                if (angle != null) {
                    cs.beginText();
                    cs.setFont(font, 8);
                    cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(angle), x, y));
                    cs.showText(NOTE);
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static PageText read(byte[] pdf, boolean turned) {
        return new PdfBoxTextExtractionAdapter().withTurnedText(turned)
                .extract(new ByteArrayInputStream(pdf), "application/pdf").pages().get(0);
    }

    private static boolean onOneLine(String text, String wanted) {
        return text.lines().anyMatch(line -> line.contains(wanted));
    }

    @ParameterizedTest
    @ValueSource(floats = {90f, 270f, 180f, 45f, 10f, -30f})
    void aTurnedNoteIsReadAsWordsOnOneLineWhenOn(float angle) throws Exception {
        byte[] pdf = page(angle, 300, 400, 0);
        PageText on = read(pdf, true);
        assertTrue(onOneLine(on.text(), "SSN 412-55-7531"), "turned " + angle + "°: the label and the number on one line");
        // Task 0324 part 2: the upright text first; the turned glyphs are read once, as the turned line, and no longer
        // also in pieces in the page's own text (before: "the page's own text first, unchanged").
        assertTrue(on.text().startsWith(BODY), "the upright text first");
        assertEquals(1, on.text().split("412-55-7531", -1).length - 1, "the turned number read once: " + on.text());
    }

    @Test
    void offTheMarginNoteAt90IsNotAWordOnALine_theLeakPath() throws Exception {
        PageText off = read(page(90f, 40, 200, 0), false);
        assertFalse(onOneLine(off.text(), "412-55-7531"), "as before 0300: the turned number is no word");
    }

    @Test
    void theBoxesOfTheTurnedNumberLieWhereItIsPrinted() throws Exception {
        // Turned 90° at the left margin, read upwards from (40, 200): a thin, tall strip near x = 40 above y = 200.
        PageText on = read(page(90f, 40, 200, 0), true);
        int start = on.text().indexOf("412-55-7531");
        List<TextSpan> number = on.spans().stream()
                .filter(s -> s.startOffset() >= start && s.endOffset() <= start + 11).toList();
        assertEquals(11, number.size(), "one box per printed character (9 digits, 2 dashes)");
        double width = PDRectangle.LETTER.getWidth();
        double height = PDRectangle.LETTER.getHeight();
        for (TextSpan s : number) {
            double centreX = (s.left() + s.width() / 2) * width;
            double centreYUp = height - (s.top() + s.height() / 2) * height;
            assertTrue(centreX > 30 && centreX < 42, "x " + centreX);
            assertTrue(centreYUp > 200 && centreYUp < 400, "y " + centreYUp);
            // Turned 90°: across the note the box is the glyph's height (8 pt font), along it the glyph's advance.
            double across = s.width() * width;
            double along = s.height() * height;
            assertTrue(across > 7 && across < 9, "across " + across);
            assertTrue(along > 0 && along < 5, "along " + along);
        }
        // Read upwards: each digit's box is above the one before it.
        for (int i = 1; i < number.size(); i++) assertTrue(number.get(i).top() < number.get(i - 1).top());
    }

    @Test
    void theRulesFindTheTurnedSsnUnderItsLabelOnlyWhenOn() throws Exception {
        byte[] pdf = page(90f, 40, 200, 0);
        var rules = new com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter();
        for (boolean turned : new boolean[] {false, true}) {
            PageText page = read(pdf, turned);
            var found = rules.detect(List.of(new com.securedoc.platform.application.port.out.SensitiveDataDetectionPort
                    .PageInput(1, page.text(), page.spans()))).entities().stream()
                    .filter(e -> "SSN".equals(e.entityType()))
                    .map(e -> page.text().substring(e.startOffset(), e.endOffset())).toList();
            assertEquals(turned ? List.of("412-55-7531") : List.of(), found, "turnedText=" + turned);
        }
    }

    @Test
    void anUprightPageIsUnchangedWhenOn() throws Exception {
        byte[] pdf = page(null, 0, 0, 0);
        PageText off = read(pdf, false);
        PageText on = read(pdf, true);
        assertEquals(off.text(), on.text());
        assertEquals(off.spans(), on.spans());
    }

    @Test
    void aSlightSkewIsLeftToTheOrdinaryReading() throws Exception {
        byte[] pdf = page(3f, 72, 300, 0);
        PageText off = read(pdf, false);
        assertTrue(onOneLine(off.text(), "SSN 412-55-7531"), "3°: the ordinary reading keeps the words together");
        assertEquals(off.text(), read(pdf, true).text(), "nothing added below " + TurnedText.TURNED_DEGREES + "°");
    }

    @ParameterizedTest
    @ValueSource(ints = {90, 180, 270})
    void onATurnedPageBothTheBodyAndTheNoteAreWordsWhenOn(int pageTurn) throws Exception {
        byte[] pdf = page(90f, 300, 100, pageTurn);
        PageText on = read(pdf, true);
        assertTrue(onOneLine(on.text(), "SSN 412-55-7531"), "page turned " + pageTurn + "°: the note");
        assertTrue(onOneLine(on.text(), "acknowledges receipt"), "page turned " + pageTurn + "°: the body");
    }

    @Test
    void theTurnedTextHelperGivesTheLinesOnly() throws Exception {
        try (PDDocument doc = Loader.loadPDF(page(270f, 560, 600, 0))) {
            String text = TurnedText.textOf(doc, 1);
            assertTrue(onOneLine(text, "SSN 412-55-7531"));
            assertFalse(text.contains("Purchaser"), "upright text is not in the turned lines");
        }
    }
}
