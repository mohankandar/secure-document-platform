package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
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
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0208 (F1, A's 0207 audit; L1): at the final check's second reading by OCR, a finished file's own text (the burn
 * step's searchable layer) was added under the OCR words wherever OCR had not read one of its words (task 0099's
 * hidden text). Each such row was read twice, on top of itself, and a label of several words ("Date of Birth") was no
 * longer found, so a readable value of a weak shape was dropped: the final check held less. That reading now has the
 * OCR words only; the file's own text is searched on its own (the final check's stored text layer). Made-up values.
 */
class Task0208FinalCheckReadsOnceTest {

    /** Each line of the finished page; its last word ("ok") is in the layer but not read by OCR (so it is added). */
    private static final List<String> LINES = List.of(
            "Date of Birth 03/14/1985 ok",
            "Social Security Number 412557531 ok",
            "Driver License Number D1234567 ok",
            "Credit Score 742 ok");

    @Test
    void theFinalChecksReadingByOcrReadsEachRowOnce() throws Exception {
        byte[] pdf = finishedPage();
        PageText read = adapter(pdf).extractByOcr(new ByteArrayInputStream(pdf), "application/pdf", Set.of(1))
                .pages().get(0);
        for (String line : LINES) {
            String withoutOk = line.substring(0, line.length() - 3);
            assertEquals(1, count(read.text(), withoutOk), "read once: " + withoutOk.replaceAll("\\d", "#"));
        }
    }

    @Test
    void labelledValuesOfAWeakShapeAreStillHeld() throws Exception {
        byte[] pdf = finishedPage();
        PageText read = adapter(pdf).extractByOcr(new ByteArrayInputStream(pdf), "application/pdf", Set.of(1))
                .pages().get(0);
        Map<String, Integer> found = kinds(read);
        assertEquals(1, found.getOrDefault("DATE_OF_BIRTH", 0), "under \"Date of Birth\": " + found);
        assertEquals(1, found.getOrDefault("SSN", 0), "nine digits under \"Social Security Number\": " + found);
        assertEquals(1, found.getOrDefault("DRIVERS_LICENSE_NUMBER", 0), "under \"Driver License Number\": " + found);
        assertEquals(1, found.getOrDefault("CREDIT_SCORE", 0), "under \"Credit Score\": " + found);
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) n++;
        return n;
    }

    private static Map<String, Integer> kinds(PageText page) {
        Map<String, Integer> kinds = new TreeMap<>();
        for (DetectedEntity e : new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(1, page.text(), page.spans()))).entities()) {
            kinds.merge(e.entityType(), 1, Integer::sum);
        }
        return kinds;
    }

    /** A page whose text stands for a finished file's searchable layer: the four lines, typed. */
    private static byte[] finishedPage() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                int y = 700;
                for (String line : LINES) {
                    content.beginText();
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
     * The adapter with an OCR that reads every word of the page at its own place except each line's last ("ok"), as the
     * burn's layer and a new OCR reading differ on a word or two.
     */
    private static HybridPdfTextExtractionAdapter adapter(byte[] pdf) throws Exception {
        PageText layer;
        PdfBoxTextExtractionAdapter nativeExtractor = new PdfBoxTextExtractionAdapter();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            layer = nativeExtractor.extractPage(doc, 1);
        }
        StringBuilder text = new StringBuilder();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        String t = layer.text();
        int i = 0;
        while (i < t.length()) {
            if (Character.isWhitespace(t.charAt(i))) {
                if (t.charAt(i) == '\n' && !text.isEmpty() && text.charAt(text.length() - 1) != '\n') {
                    text.setLength(text.length() - (text.charAt(text.length() - 1) == ' ' ? 1 : 0));
                    text.append('\n');
                }
                i++;
                continue;
            }
            int j = i;
            while (j < t.length() && !Character.isWhitespace(t.charAt(j))) j++;
            String word = t.substring(i, j);
            if (!word.equals("ok")) {
                double l = 1, top = 1, r = 0, b = 0;
                for (TextSpan s : layer.spans()) {
                    if (s.startOffset() >= i && s.endOffset() <= j) {
                        l = Math.min(l, s.left());
                        top = Math.min(top, s.top());
                        r = Math.max(r, s.left() + s.width());
                        b = Math.max(b, s.top() + s.height());
                    }
                }
                int at = text.length();
                text.append(word).append(' ');
                // A new reading's box sits a hair off the layer's own (as two readings do), so the two are not one on the other.
                spans.add(new OcrPort.OcrTextSpan(at, at + word.length(), l - 0.0005, top - 0.0003, r - l, b - top, 0.95));
            }
            i = j;
        }
        OcrPort.OcrPageOutput output = new OcrPort.OcrPageOutput(text.toString().strip(), spans, 0.95);
        OcrPort ocr = input -> output;
        return new HybridPdfTextExtractionAdapter(nativeExtractor, ocr, new TesseractOcrProperties());
    }
}
