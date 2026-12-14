package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TurnedLinesPort.Word;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0358 (trial): a note printed sideways in a margin is read and added after the page's text, so Find reads it.
 * Made-up values only.
 */
class Task0358SidewaysTextTest {

    private static final String UPRIGHT = "Payment authorisation for a test buyer";

    @AfterEach
    void off() {
        SidewaysText.enabled(false);
    }

    @Test
    void aTurnedLineTheUprightReadingMissedIsAddedAfterTheTextWithEachWordAtItsPlace() {
        PageText page = new PageText(1, 612, 792, UPRIGHT, List.of(new TextSpan(0, UPRIGHT.length(), 0.1, 0.1, 0.6, 0.02, 0.9)));
        List<List<Word>> lines = List.of(List.of(new Word("Card", 0.03, 0.6, 0.02, 0.05),
                new Word("4111-1111-1111-1111", 0.03, 0.3, 0.02, 0.25)));

        PageText with = SidewaysText.with(page, lines);

        assertEquals(UPRIGHT + "\nCard 4111-1111-1111-1111\n", with.text());
        assertEquals(3, with.spans().size(), "the page's span and one per turned word");
        TextSpan value = with.spans().get(2);
        assertEquals("4111-1111-1111-1111", with.text().substring(value.startOffset(), value.endOffset()));
        assertEquals(0.03, value.left(), 1e-9);
        assertEquals(0.3, value.top(), 1e-9);
        assertEquals(0.25, value.height(), 1e-9);
        assertEquals(1, SidewaysText.added(page, with));
    }

    @Test
    void theSameValuePrintedUprightElsewhereStillAddsTheMarginCopy() {
        // C's second look (15:47): the skip looks at the line's own place, not the whole page's text.
        String text = UPRIGHT + "\nCard: 4111 1111 1111 1111";
        PageText page = new PageText(1, 612, 792, text, List.of(
                new TextSpan(UPRIGHT.length() + 1, text.length(), 0.2, 0.5, 0.5, 0.02, 0.9)));
        List<List<Word>> lines = List.of(List.of(new Word("Card", 0.03, 0.6, 0.02, 0.05),
                new Word("4111-1111-1111-1111", 0.03, 0.3, 0.02, 0.25)));

        PageText with = SidewaysText.with(page, lines);

        assertEquals(text + "\nCard 4111-1111-1111-1111\n", with.text(), "the margin copy is added");
    }

    @Test
    void aTurnedLineTheUprightReadingAlreadyReadIsNotAddedTwice() {
        // The upright reading read the turned note at its own place (its span lies over the margin).
        String text = UPRIGHT + "\nCard: 4111 1111 1111 1111";
        PageText page = new PageText(1, 612, 792, text, List.of(
                new TextSpan(UPRIGHT.length() + 1, text.length(), 0.03, 0.3, 0.02, 0.35, 0.9)));
        List<List<Word>> lines = List.of(List.of(new Word("Card", 0.03, 0.6, 0.02, 0.05),
                new Word("4111-1111-1111-1111", 0.03, 0.3, 0.02, 0.25)));

        assertSame(page, SidewaysText.with(page, lines));
        assertSame(page, SidewaysText.with(page, List.of()));
        assertSame(page, SidewaysText.with(page, List.of(List.of(new Word(" - ", 0.03, 0.3, 0.02, 0.05)))),
                "a line with no letter or digit adds nothing");
    }

    @Test
    void onAScannedPageTheMarginNoteIsReadOnlyWhenTheTrialIsOnAndNeverForTheFinalChecksReading() throws Exception {
        byte[] pdf = scanWithAMarginNote();
        HybridPdfTextExtractionAdapter adapter = adapter();

        String off = adapter.extract(new ByteArrayInputStream(pdf), "application/pdf").pages().get(0).text();
        assertFalse(SidewaysText.letters(off).contains("4111111111111111"), "off: the upright reading only");

        adapter.sidewaysText(true);
        String on = adapter.extract(new ByteArrayInputStream(pdf), "application/pdf").pages().get(0).text();
        assertTrue(on.startsWith(UPRIGHT), "the page's own text first, unchanged");
        assertTrue(SidewaysText.letters(on).contains("4111111111111111"), "on: the turned note is read: " + on);
        String again = adapter.extractPages(new ByteArrayInputStream(pdf), "application/pdf", Set.of(1)).pages().get(0)
                .text();
        assertEquals(on, again, "Find's re-reading of page places reads the same text (the same offsets)");

        String check = adapter.extractByOcr(new ByteArrayInputStream(pdf), "application/pdf", Set.of(1)).pages().get(0)
                .text();
        assertFalse(SidewaysText.letters(check).contains("4111111111111111"), "the final check's reading is unchanged");
    }

    /** The upright line is what the stub OCR returns; the margin note is only in the picture. */
    private static HybridPdfTextExtractionAdapter adapter() {
        OcrPort.OcrPageOutput output = new OcrPort.OcrPageOutput(UPRIGHT,
                List.of(new OcrPort.OcrTextSpan(0, UPRIGHT.length(), 0.2, 0.1, 0.6, 0.03, 0.95)), 0.95);
        OcrPort ocr = input -> output;
        return new HybridPdfTextExtractionAdapter(new PdfBoxTextExtractionAdapter(), ocr, new TesseractOcrProperties());
    }

    private static byte[] scanWithAMarginNote() throws Exception {
        BufferedImage scan = new BufferedImage(1224, 1584, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scan.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 1224, 1584);
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 34));
            g.drawString(UPRIGHT, 220, 200);
            // A note up the left margin, read from the bottom up.
            g.translate(90, 1300);
            g.rotate(-Math.PI / 2);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 34));
            g.drawString("Card 4111-1111-1111-1111 on file", 0, 0);
        } finally {
            g.dispose();
        }
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(612, 792));
            document.addPage(page);
            PDImageXObject image = LosslessFactory.createFromImage(document, scan);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(image, 0, 0, 612, 792);
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }
}
