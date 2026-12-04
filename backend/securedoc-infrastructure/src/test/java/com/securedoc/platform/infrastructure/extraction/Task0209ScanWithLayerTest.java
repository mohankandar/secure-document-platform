package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0209 (design chat 4 Dec 14:57; B's layered v6d, QUEUE-B 14:11): a sender's scan that carries its own searchable
 * layer (invisible text over the page's picture, as scanners and ocrmypdf write it) was read from that layer alone, and
 * a poor layer lost its labels (v6d-18: "seciat seclicity number" for "Social Security number"). Such a page is now read
 * by our OCR, the layer added only where OCR read nothing, one reading per place; our own finished file is read as
 * before. Made-up values.
 */
class Task0209ScanWithLayerTest {

    /** What the page shows (and our OCR reads), line by line. */
    private static final List<String> PAGE = List.of(
            "Date of Birth 03/14/1985",
            "Social Security Number 412557531",
            "Credit Score 742");

    /** The sender's layer: the same lines read worse, and one word ("ok") our OCR does not read, so it is added. */
    private static final List<String> POOR_LAYER = List.of(
            "Date of Bkth 03/14/1985 ok",
            "Seciat Seclicity Nunber 412557531 ok",
            "Credlt Scere 742 ok");

    @Test
    void aScanWithItsOwnInvisibleLayerIsOneOfThem() throws Exception {
        assertTrue(scanRule(pdf(POOR_LAYER, 1.0, RenderingMode.NEITHER)), "invisible text over a whole-page picture");
        assertFalse(scanRule(pdf(POOR_LAYER, 1.0, RenderingMode.FILL)), "visible text: a typed page, read as before");
        assertFalse(scanRule(pdf(POOR_LAYER, 0.0, RenderingMode.NEITHER)), "no picture under the text");
        assertFalse(scanRule(pdf(POOR_LAYER, 0.4, RenderingMode.NEITHER)), "a picture over less than half the page");
    }

    @Test
    void aSendersScanIsReadByOurOcrAndItsLabelsAreFound() throws Exception {
        byte[] pdf = pdf(POOR_LAYER, 1.0, RenderingMode.NEITHER);
        PageText read = adapter(pdf, PAGE).extractReadable(new ByteArrayInputStream(pdf), "application/pdf", null)
                .pages().get(0);
        assertEquals(ExtractionSource.OCR, read.source());
        Map<String, Integer> found = kinds(read);
        assertEquals(1, found.getOrDefault("DATE_OF_BIRTH", 0), "under \"Date of Birth\": " + found);
        assertEquals(1, found.getOrDefault("SSN", 0), "nine digits under \"Social Security Number\": " + found);
        assertEquals(1, found.getOrDefault("CREDIT_SCORE", 0), "under \"Credit Score\": " + found);
    }

    @Test
    void aGoodLayerReadAgainOverOcrIsOneReading() throws Exception {
        // The layer reads as OCR does, but OCR misses each line's "ok": task 0099 adds the lines, each row twice over.
        List<String> good = PAGE.stream().map(line -> line + " ok").toList();
        byte[] pdf = pdf(good, 1.0, RenderingMode.NEITHER);
        PageText read = adapter(pdf, PAGE).extractReadable(new ByteArrayInputStream(pdf), "application/pdf", null)
                .pages().get(0);
        Map<String, Integer> found = kinds(read);
        assertEquals(1, found.getOrDefault("DATE_OF_BIRTH", 0), "under \"Date of Birth\": " + found);
        assertEquals(1, found.getOrDefault("SSN", 0), "nine digits under \"Social Security Number\": " + found);
        assertEquals(1, found.getOrDefault("CREDIT_SCORE", 0), "under \"Credit Score\": " + found);
    }

    @Test
    void ourOwnFinishedFileIsReadFromItsLayerAsBefore() throws Exception {
        byte[] pdf = pdf(POOR_LAYER, 1.0, RenderingMode.NEITHER);
        PageText read = adapter(pdf, PAGE).extractFinished(new ByteArrayInputStream(pdf), "application/pdf", null)
                .pages().get(0);
        assertEquals(ExtractionSource.NATIVE_PDF_TEXT, read.source());
        assertTrue(read.text().contains("Seciat"), "the layer itself");
    }

    @Test
    void aTypedPageIsReadAsBefore() throws Exception {
        byte[] pdf = pdf(POOR_LAYER, 1.0, RenderingMode.FILL);
        PageText read = adapter(pdf, PAGE).extractReadable(new ByteArrayInputStream(pdf), "application/pdf", null)
                .pages().get(0);
        assertEquals(ExtractionSource.NATIVE_PDF_TEXT, read.source());
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static boolean scanRule(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return ScanTextLayer.onlyInvisibleOverPicture(doc.getPage(0));
        }
    }

    private static Map<String, Integer> kinds(PageText page) {
        Map<String, Integer> kinds = new TreeMap<>();
        for (DetectedEntity e : new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(1, page.text(), page.spans()))).entities()) {
            kinds.merge(e.entityType(), 1, Integer::sum);
        }
        return kinds;
    }

    /**
     * A letter page: a white picture over {@code pictureShare} of it (0: none), then the lines as text drawn in
     * {@code mode} (NEITHER: invisible, a scan's layer).
     */
    private static byte[] pdf(List<String> lines, double pictureShare, RenderingMode mode) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                if (pictureShare > 0) {
                    BufferedImage white = new BufferedImage(85, 110, BufferedImage.TYPE_INT_RGB);
                    for (int x = 0; x < 85; x++) for (int y = 0; y < 110; y++) white.setRGB(x, y, 0xFFFFFF);
                    PDImageXObject image = LosslessFactory.createFromImage(doc, white);
                    float w = PDRectangle.LETTER.getWidth();
                    float h = (float) (PDRectangle.LETTER.getHeight() * pictureShare);
                    content.drawImage(image, 0, PDRectangle.LETTER.getHeight() - h, w, h);
                }
                int y = 700;
                for (String line : lines) {
                    content.beginText();
                    content.setRenderingMode(mode);
                    content.setFont(font, 11);
                    content.newLineAtOffset(72, y);
                    content.showText(line);
                    content.endText();
                    y -= 40;
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /**
     * The adapter with an OCR that reads {@code ocrLines} word by word at the places of the layer's words (the n-th word
     * of a line where the layer has its n-th word), a hair off them, as two readings are; it never reads "ok".
     */
    private static HybridPdfTextExtractionAdapter adapter(byte[] pdf, List<String> ocrLines) throws Exception {
        PageText layer;
        PdfBoxTextExtractionAdapter nativeExtractor = new PdfBoxTextExtractionAdapter();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            layer = nativeExtractor.extractPage(doc, 1);
        }
        List<List<double[]>> boxes = new ArrayList<>();
        for (String line : layer.text().split("\n")) {
            if (line.isBlank()) continue;
            boxes.add(new ArrayList<>());
        }
        String t = layer.text();
        int row = -1;
        boolean lineStarted = false;
        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (c == '\n') {
                lineStarted = false;
                i++;
                continue;
            }
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (!lineStarted) {
                row++;
                lineStarted = true;
            }
            int j = i;
            while (j < t.length() && !Character.isWhitespace(t.charAt(j))) j++;
            double l = 1, top = 1, r = 0, b = 0;
            for (TextSpan s : layer.spans()) {
                if (s.startOffset() >= i && s.endOffset() <= j) {
                    l = Math.min(l, s.left());
                    top = Math.min(top, s.top());
                    r = Math.max(r, s.left() + s.width());
                    b = Math.max(b, s.top() + s.height());
                }
            }
            boxes.get(row).add(new double[]{l, top, r - l, b - top});
            i = j;
        }
        StringBuilder text = new StringBuilder();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        for (int r = 0; r < ocrLines.size(); r++) {
            String[] words = ocrLines.get(r).split(" ");
            for (int w = 0; w < words.length; w++) {
                double[] box = boxes.get(r).get(w);
                int at = text.length();
                text.append(words[w]).append(w + 1 < words.length ? " " : "\n");
                spans.add(new OcrPort.OcrTextSpan(at, at + words[w].length(), box[0] - 0.0005, box[1] - 0.0003,
                        box[2], box[3], 0.95));
            }
        }
        OcrPort.OcrPageOutput output = new OcrPort.OcrPageOutput(text.toString().strip(), spans, 0.95);
        OcrPort ocr = input -> output;
        return new HybridPdfTextExtractionAdapter(nativeExtractor, ocr, new TesseractOcrProperties());
    }
}
