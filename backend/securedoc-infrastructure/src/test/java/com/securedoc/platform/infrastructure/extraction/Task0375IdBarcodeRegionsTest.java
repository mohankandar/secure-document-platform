package com.securedoc.platform.infrastructure.extraction;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.securedoc.platform.application.port.out.IdBarcodePort.Region;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0375: the two-dimensional barcodes of an ID page are placed whole, a PDF417 even where it does not decode; text
 * and one-dimensional codes are not taken for barcodes. Every code here is made up (ZXing's own writers), with no
 * person's data.
 */
class Task0375IdBarcodeRegionsTest {

    private static final int PAGE_W = 2550;
    private static final int PAGE_H = 3300;
    /** Made up, in the shape of a licence barcode's header; no person's data. */
    private static final String CONTENT = "@\n\u001e\rANSI 636000090002DL00410278ZV03190008DLDAQ000000000\nDCSSAMPLE\n";

    @Test
    void aPdf417IsPlacedWholeWithItsQuietZone() {
        BufferedImage page = blankPage();
        int x = 660, y = 1450;
        BitMatrix code = draw(page, BarcodeFormat.PDF_417, 1000, 240, x, y);

        List<Region> found = IdBarcodeRegions.find(page);

        assertEquals(1, found.size(), found.toString());
        Region r = found.get(0);
        assertEquals("PDF_417", r.format());
        assertTrue(r.whole());
        // The box holds the whole symbol as drawn, with room around it.
        assertTrue(r.left() * PAGE_W <= x && r.top() * PAGE_H <= y, r.toString());
        assertTrue((r.left() + r.width()) * PAGE_W >= x + code.getWidth(), r.toString());
        assertTrue((r.top() + r.height()) * PAGE_H >= y + code.getHeight(), r.toString());
        // And not much more than it: under a tenth of the page's width beside it.
        assertTrue(r.width() * PAGE_W <= code.getWidth() + 0.1 * PAGE_W, r.toString());
    }

    @Test
    void aPdf417ThatNoLongerDecodesIsStillPlaced() {
        BufferedImage page = blankPage();
        int x = 660, y = 1450;
        BitMatrix code = draw(page, BarcodeFormat.PDF_417, 1000, 240, x, y);
        // Wipe a band through the data columns (not the start or stop patterns): it no longer decodes.
        Graphics2D g = page.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(x + code.getWidth() / 3, y, code.getWidth() / 4, code.getHeight());
        g.dispose();
        assertTrue(BarcodeFormatsProbe.decodes(page).isEmpty(), "the wiped code must not decode");

        List<Region> found = IdBarcodeRegions.find(page);

        assertEquals(1, found.size(), found.toString());
        assertTrue(found.get(0).whole());
        assertTrue(found.get(0).left() * PAGE_W <= x, found.toString());
        assertTrue((found.get(0).left() + found.get(0).width()) * PAGE_W >= x + code.getWidth(), found.toString());
    }

    @Test
    void aQrCodeIsPlacedWhole() {
        BufferedImage page = blankPage();
        int x = 1800, y = 400;
        BitMatrix code = draw(page, BarcodeFormat.QR_CODE, 400, 400, x, y);

        List<Region> found = IdBarcodeRegions.find(page);

        assertEquals(1, found.size(), found.toString());
        Region r = found.get(0);
        assertEquals("QR_CODE", r.format());
        assertTrue(r.left() * PAGE_W <= x + 10 && r.top() * PAGE_H <= y + 10, r.toString());
        assertTrue((r.left() + r.width()) * PAGE_W >= x + code.getWidth() - 10, r.toString());
        assertTrue((r.top() + r.height()) * PAGE_H >= y + code.getHeight() - 10, r.toString());
    }

    @Test
    void textAndOneDimensionalCodesAreNotTaken() {
        BufferedImage page = blankPage();
        draw(page, BarcodeFormat.CODE_128, 900, 160, 600, 2400);
        Graphics2D g = page.createGraphics();
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 40));
        for (int line = 0; line < 30; line++) {
            g.drawString("Federal disclosure 12 0451 330 9981 MEMBER 00011 LICENCE 9 4 2", 200, 300 + line * 60);
        }
        g.dispose();

        assertTrue(IdBarcodeRegions.find(page).isEmpty());
    }

    @Test
    void aBoxPastThePageEdgeIsNotWhole() {
        com.google.zxing.ResultPoint[] points = {
                new com.google.zxing.ResultPoint(2400, 100), new com.google.zxing.ResultPoint(2400, 300),
                new com.google.zxing.ResultPoint(2700, 100), new com.google.zxing.ResultPoint(2700, 300)};

        Region r = IdBarcodeRegions.box(points, PAGE_W, PAGE_H, IdBarcodeRegions.PDF417_MARGIN, "PDF_417", true, false);

        assertFalse(r.whole());
        assertTrue(r.left() + r.width() <= 1.0 + 1e-9);
    }

    @Test
    void aTinyPartFoundByTheDetectorIsNoiseButALargePartIsKept() {
        // The size of the 6 strays the detector found on ts1w and fs1w statement pages (no PDF417 there), at 3300 px.
        Region tiny = new Region("PDF_417", false, 0.78, 0.286, 0.0118 + 0.01, 0.0039 + 0.01);
        Region large = new Region("PDF_417", false, 0.26, 0.43, 0.40, 0.08);
        Region tinyButWhole = new Region("PDF_417", true, 0.78, 0.286, 0.02, 0.008);

        assertTrue(IdBarcodeRegions.noise(tiny));
        assertFalse(IdBarcodeRegions.noise(large));
        assertFalse(IdBarcodeRegions.noise(tinyButWhole), "a whole symbol is always covered, whatever its size");
    }

    @Test
    void theAdapterLooksOnlyAtTheAskedPagesAndRefusesAPageThatIsNotThere() throws IOException {
        BufferedImage page = blankPage();
        draw(page, BarcodeFormat.PDF_417, 1000, 240, 660, 1450);
        byte[] pdf = pdf(page, blankPage());
        PdfIdBarcodeAdapter adapter = new PdfIdBarcodeAdapter();

        Map<Integer, List<Region>> found = adapter.regions(new ByteArrayInputStream(pdf), Set.of(1, 2));

        assertEquals(Set.of(1, 2), found.keySet());
        assertEquals(1, found.get(1).size());
        assertTrue(found.get(1).get(0).whole());
        assertTrue(found.get(2).isEmpty());
        assertEquals(Set.of(2), adapter.regions(new ByteArrayInputStream(pdf), Set.of(2)).keySet());
        assertThrows(IOException.class, () -> adapter.regions(new ByteArrayInputStream(pdf), Set.of(3)));
    }

    private static BufferedImage blankPage() {
        BufferedImage page = new BufferedImage(PAGE_W, PAGE_H, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = page.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, PAGE_W, PAGE_H);
        g.dispose();
        return page;
    }

    private static BitMatrix draw(BufferedImage page, BarcodeFormat format, int w, int h, int x, int y) {
        try {
            BitMatrix m = new MultiFormatWriter().encode(format == BarcodeFormat.CODE_128 ? "SAMPLE0375" : CONTENT,
                    format, w, h, Map.of(com.google.zxing.EncodeHintType.MARGIN, 0));
            for (int i = 0; i < m.getWidth(); i++) {
                for (int j = 0; j < m.getHeight(); j++) {
                    page.setRGB(x + i, y + j, m.get(i, j) ? 0xFF000000 : 0xFFFFFFFF);
                }
            }
            return m;
        } catch (com.google.zxing.WriterException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] pdf(BufferedImage... pages) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (BufferedImage image : pages) {
                PDPage p = new PDPage(PDRectangle.LETTER);
                doc.addPage(p);
                PDImageXObject x = LosslessFactory.createFromImage(doc, image);
                try (PDPageContentStream cs = new PDPageContentStream(doc, p)) {
                    cs.drawImage(x, 0, 0, PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight());
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** The test's own decode, to show a wiped code no longer decodes (every format, trying harder). */
    static final class BarcodeFormatsProbe {
        static List<String> decodes(BufferedImage image) {
            try {
                var bitmap = new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(
                        new com.google.zxing.client.j2se.BufferedImageLuminanceSource(image)));
                var hints = Map.<com.google.zxing.DecodeHintType, Object>of(
                        com.google.zxing.DecodeHintType.TRY_HARDER, Boolean.TRUE);
                var reader = new com.google.zxing.MultiFormatReader();
                return java.util.Arrays.stream(new com.google.zxing.multi.GenericMultipleBarcodeReader(reader)
                        .decodeMultiple(bitmap, hints)).map(r -> r.getBarcodeFormat().name()).toList();
            } catch (com.google.zxing.NotFoundException none) {
                return List.of();
            }
        }
    }
}
