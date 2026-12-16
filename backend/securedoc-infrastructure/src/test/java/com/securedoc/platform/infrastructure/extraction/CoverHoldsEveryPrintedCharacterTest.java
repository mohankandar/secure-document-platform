package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.detection.service.FindingLocationMapper;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDTrueTypeFont;
import org.apache.pdfbox.pdmodel.font.encoding.WinAnsiEncoding;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * On a page that carries its own text, a value's cover holds every pixel of its printed characters: the PDF library's
 * own character height comes from the font's description, which can state less than the printed height, and a cover
 * built on it left the digits' tops readable. Made-up
 * value, in a TrueType font embedded in the page (the product's own IBM Plex Mono, a simple TrueType font as typed forms use), at 9 and 10 points.
 */
class CoverHoldsEveryPrintedCharacterTest {

    private static final String VALUE = "412-55-7531";
    private static final float DPI = 300;

    @Test
    void theCoverHoldsEveryInkPixelOfTheValue() throws Exception {
        for (float size : new float[] {9, 10}) {
            byte[] pdf = pageWith("SSN: " + VALUE, size);
            PageText page = read(pdf);
            int start = page.text().indexOf(VALUE);
            BoundingBox cover = FindingLocationMapper.resolveBoundingBox(page, start, start + VALUE.length()).orElseThrow();
            assertEquals(0, inkOutside(pdf, cover), "ink of the value outside its cover at " + size + " pt");
        }
    }

    @Test
    void theRulesStillMeasureInTheLibrarysCharacterBox() throws Exception {
        PageText page = read(pageWith("SSN: " + VALUE, 10));
        int start = page.text().indexOf(VALUE);
        for (TextSpan span : page.spans()) {
            if (span.startOffset() < start || span.endOffset() > start + VALUE.length()) continue;
            assertTrue(span.glyphHeightKnown(), "a character with its font's full height");
            assertTrue(span.glyphTop() < span.top(), "the full height starts above the box the rules use");
            assertTrue(span.glyphBottom() > span.top() + span.height(), "and ends below it");
        }
    }

    private static PageText read(byte[] pdf) {
        return new PdfBoxTextExtractionAdapter().extract(new ByteArrayInputStream(pdf), "application/pdf").pages().get(0);
    }

    private static byte[] pageWith(String line, float size) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.beginText();
                try (var ttf = CoverHoldsEveryPrintedCharacterTest.class.getResourceAsStream(
                        "/fonts/ibm-plex/IBMPlexMono-Regular.ttf")) {
                    PDTrueTypeFont font = PDTrueTypeFont.load(doc, ttf, WinAnsiEncoding.INSTANCE);
                    // As in the typed forms that showed it: the font's description states a cap height well below the
                    // printed digits', and the PDF library takes its character height from it.
                    font.getFontDescriptor().setCapHeight(400);
                    content.setFont(font, size);
                }
                content.newLineAtOffset(100, 600);
                content.showText(line);
                content.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** Dark pixels in the cover's columns, within 20 points of it, that lie above or below it. */
    private static int inkOutside(byte[] pdf, BoundingBox cover) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            BufferedImage img = new PDFRenderer(doc).renderImage(0, DPI / 72, ImageType.GRAY);
            int w = img.getWidth();
            int h = img.getHeight();
            int x0 = (int) Math.ceil(cover.left() * w);
            int x1 = (int) Math.floor((cover.left() + cover.width()) * w) - 1;
            int top = (int) Math.floor(cover.top() * h);
            int bottom = (int) Math.ceil((cover.top() + cover.height()) * h);
            int reach = (int) (20 * DPI / 72);
            int outside = 0;
            for (int y = Math.max(0, top - reach); y < Math.min(h, bottom + reach); y++) {
                if (y >= top && y < bottom) continue;
                for (int x = x0; x <= x1; x++) if ((img.getRGB(x, y) & 0xff) < 128) outside++;
            }
            return outside;
        }
    }
}
