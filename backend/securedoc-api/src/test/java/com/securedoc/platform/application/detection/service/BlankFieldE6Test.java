package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.infrastructure.extraction.HybridPdfTextExtractionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * E6 (owner, after task 0164): a scanned page through the app's own text reading (its OCR answer given) and the OCR
 * field guard. A strong label whose field is truly blank raises nothing; marks in the field that no reader read go to a
 * person as {@code UNREADABLE_AFTER_LABEL}; a value OCR read (garbled) but put on another text line is still held.
 */
class BlankFieldE6Test {

    private static final int W = 1275, H = 1650; // a letter page at 150 dpi
    private static final String LABEL = "Social Security Number:";
    private static final int LABEL_X = 150, LABEL_BASE = 420;

    private final OcrSensitiveFieldSafetyPolicy policy = new OcrSensitiveFieldSafetyPolicy();

    /** The scanned page: the label, a short line under the field, and (marks) a written scribble in the field. */
    private static BufferedImage scan(boolean marks, boolean typedValue) {
        BufferedImage page = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, W, H);
        g.setColor(Color.BLACK);
        g.setFont(labelFont());
        g.drawString(LABEL, LABEL_X, LABEL_BASE);
        g.setStroke(new BasicStroke(2));
        g.drawLine(560, LABEL_BASE + 6, 1000, LABEL_BASE + 6); // the field's line: a form line, not marks
        if (typedValue) g.drawString("412-55-7531", 600, LABEL_BASE);
        if (marks) {
            g.setColor(new Color(20, 30, 90));
            g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int[] xs = new int[40], ys = new int[40];
            for (int i = 0; i < xs.length; i++) {
                xs[i] = 600 + i * 5;
                ys[i] = LABEL_BASE - 12 + (int) (12 * Math.sin(i * 1.3)) + (i % 7 == 0 ? -10 : 0);
            }
            g.drawPolyline(xs, ys, xs.length);
        }
        g.dispose();
        return page;
    }

    private static Font labelFont() {
        return new Font(Font.SANS_SERIF, Font.PLAIN, 28);
    }

    /** What OCR read: the label (and, when given, the value on a text line of its own), with their page boxes. */
    private static OcrPort ocr(boolean valueOnAnotherLine) {
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = probe.createGraphics();
        FontMetrics fm = g.getFontMetrics(labelFont());
        g.dispose();
        double top = (LABEL_BASE - fm.getAscent()) / (double) H, height = (fm.getAscent() + fm.getDescent()) / (double) H;
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        int x = LABEL_X;
        for (String word : LABEL.split(" ")) {
            if (!text.isEmpty()) {
                text.append(' ');
                x += fm.charWidth(' ');
            }
            int w = fm.stringWidth(word);
            spans.add(new OcrPort.OcrTextSpan(text.length(), text.length() + word.length(), (x - 2) / (double) W,
                    top, (w + 4) / (double) W, height, 0.95));
            text.append(word);
            x += w;
        }
        if (valueOnAnotherLine) {
            // Garbled, so no reader can take it for a number; a readable one is bound to its label (task 0131).
            String value = "4l2-5S-7S3l";
            text.append('\n');
            spans.add(new OcrPort.OcrTextSpan(text.length(), text.length() + value.length(), 598 / (double) W, top,
                    (fm.stringWidth(value) + 4) / (double) W, height, 0.40));
            text.append(value);
        }
        String read = text.toString();
        return input -> new OcrPort.OcrPageOutput(read, spans, 0.95);
    }

    private static PageText read(BufferedImage image, OcrPort ocr) throws Exception {
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            PDImageXObject picture = LosslessFactory.createFromImage(document, image);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(picture, 0, 0, PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight());
            }
            document.save(pdf);
        }
        var adapter = new HybridPdfTextExtractionAdapter(new PdfBoxTextExtractionAdapter(), ocr,
                new TesseractOcrProperties());
        return adapter.extract(new ByteArrayInputStream(pdf.toByteArray()), "application/pdf").pages().getFirst();
    }

    private OcrSensitiveFieldSafetyPolicy.Evaluation guard(PageText page) {
        return policy.evaluate(Map.of(page.pageNumber(), page), List.of(), Set.of(EntityType.SSN));
    }

    @Test
    void aTrulyBlankFieldRaisesNothing() throws Exception {
        PageText page = read(scan(false, false), ocr(false));
        assertTrue(page.visualRegions().stream().anyMatch(r -> r.type() == VisualRegionType.INK_CHECKED));

        var result = guard(page);

        assertEquals(List.of(), result.reviewSignals());
        assertEquals(1, result.blankFields());
    }

    @Test
    void marksInTheFieldThatNoReaderReadGoToAPersonAsUnreadableAfterLabel() throws Exception {
        PageText page = read(scan(true, false), ocr(false));

        var result = guard(page);

        assertEquals(1, result.reviewSignals().size());
        var signal = result.reviewSignals().getFirst();
        assertNotNull(signal.marks(), "the box covers the field and the marks");
        var placed = FindingPlacements.ofUnsureField(page, page.pageNumber(), signal.valueStart(), signal.valueEnd(),
                signal.labelStart(), signal.labelEnd(), signal.marks());
        assertEquals(FindingPlacement.UNREADABLE_AFTER_LABEL, placed.placement().reason());
        var box = placed.location().boundingBox();
        assertTrue(box.left() <= 600.0 / W && box.left() + box.width() >= 795.0 / W, box.toString());
        assertEquals(0, result.blankFields());
    }

    @Test
    void aValueOcrReadOnAnotherTextLineIsStillHeld() throws Exception {
        PageText page = read(scan(false, true), ocr(true));

        var result = guard(page);

        assertEquals(1, result.reviewSignals().size());
        var signal = result.reviewSignals().getFirst();
        assertNull(signal.marks());
        var placed = FindingPlacements.ofUnsureField(page, page.pageNumber(), signal.valueStart(), signal.valueEnd(),
                signal.labelStart(), signal.labelEnd(), signal.marks());
        assertEquals(FindingPlacement.LABEL_WITHOUT_VALUE, placed.placement().reason());
    }
}
