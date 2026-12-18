package com.securedoc.platform.infrastructure.extraction;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0379: the barcodes that still decode on a page, by format only, through the real ZXing reader and the page as
 * PDFBox draws it. Made-up values only (no real licence data).
 */
class BarcodeFormatsTest {

    @Test
    void aPdf417AndAQrCodeDecodeAndABlankPageHasNone() throws Exception {
        BufferedImage page = white(1700, 2200);
        Graphics2D g = page.createGraphics();
        g.drawImage(code(BarcodeFormat.PDF_417, "ANSI 636000090002DL00410278ZV03190008DLDAQT64235789", 900, 300), 200, 300, null);
        g.drawImage(code(BarcodeFormat.QR_CODE, "MADE-UP-QR-0379", 400, 400), 200, 1200, null);
        g.dispose();
        List<com.securedoc.platform.application.port.out.PageImagePort.Barcode> codes = BarcodeFormats.decoding(page);
        List<String> formats = formats(codes);
        assertTrue(codes.stream().anyMatch(c -> c.text().equals("MADE-UP-QR-0379")), "the text comes back for the kind check");
        assertFalse(codes.toString().contains("MADE-UP"), "the text is never in a code's string (logs)");
        assertTrue(formats.contains("PDF_417"), formats.toString());
        assertTrue(formats.contains("QR_CODE"), formats.toString());
        assertEquals(List.of(), BarcodeFormats.decoding(white(850, 1100)));
    }

    @Test
    void theAdapterDrawsThePdfPageAndFindsThePdf417() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            BufferedImage code = code(BarcodeFormat.PDF_417, "MADE-UP DL D1234567 DOB 19700101", 900, 300);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(LosslessFactory.createFromImage(document, code), 72, 500, 300, 100);
            }
            document.save(out);
            pdf = out.toByteArray();
        }
        assertEquals(List.of("PDF_417"), formats(new PdfPageImageAdapter().decodingBarcodes(new ByteArrayInputStream(pdf), 1)));
    }

    /**
     * 0379 bar (id1w-22): a PDF417 whose page is grainy (here 10% speckle, seeded) doesn't decode at full size but does
     * at half size, where the grain averages out. Red before the half-size reading.
     */
    @Test
    void aGrainyPdf417ThatOnlyDecodesAtHalfSizeIsFound() throws Exception {
        BitMatrix matrix = new com.google.zxing.pdf417.PDF417Writer().encode(
                "ANSI 636000090002DL00410278ZV03190008DLDAQT64235789DCSSAMPLEDDEN", BarcodeFormat.PDF_417, 0, 0,
                java.util.Map.of(com.google.zxing.EncodeHintType.MARGIN, 2));
        int module = 3;
        BufferedImage page = white(2400, 1600);
        for (int y = 0; y < matrix.getHeight() * module * 3; y++) {
            for (int x = 0; x < matrix.getWidth() * module; x++) {
                if (matrix.get(x / module, y / (module * 3))) page.setRGB(200 + x, 400 + y, 0xff000000);
            }
        }
        BufferedImage grainy = new BufferedImage(page.getWidth() * 2, page.getHeight() * 2, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = grainy.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(page, 0, 0, grainy.getWidth(), grainy.getHeight(), null);
        g.dispose();
        Random grain = new Random(379);
        for (int y = 0; y < grainy.getHeight(); y++) {
            for (int x = 0; x < grainy.getWidth(); x++) {
                if (grain.nextFloat() < 0.1f) grainy.setRGB(x, y, grain.nextBoolean() ? 0xff000000 : 0xffffffff);
            }
        }
        assertTrue(formats(BarcodeFormats.decoding(grainy)).contains("PDF_417"));
    }

    private static BufferedImage code(BarcodeFormat format, String text, int width, int height) throws Exception {
        BitMatrix matrix = new MultiFormatWriter().encode(text, format, width, height);
        return MatrixToImageWriter.toBufferedImage(matrix);
    }

    private static BufferedImage white(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        return image;
    }

    private static List<String> formats(List<com.securedoc.platform.application.port.out.PageImagePort.Barcode> codes) {
        return codes.stream().map(com.securedoc.platform.application.port.out.PageImagePort.Barcode::format).toList();
    }
}
