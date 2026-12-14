package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0164 (owner D7, E12): a page goes to the vision model as handwriting only for ink that has the shape of writing;
 * signatures are found by whole label words and by the PDF's own signature fields. Scenarios DET-18 to DET-20.
 */
class PageRouting0164Test {

    private static final int W = 1275, H = 1650; // a letter page at 150 dpi
    private static final int LINE_TOP = 200, LINE_GAP = 60, LINES = 12;
    private static final int ROW_LEFT = 100;
    private static final String ROW = "Borrower agrees to repay the loan as written";
    /**
     * The typed rows' font. {@code Font.SERIF} is a logical font: Times New Roman on Windows (the row 467 px wide),
     * DejaVu Serif on Ubuntu (591 px). What OCR "read" is placed by measuring the row in this font on this machine, as
     * real OCR places its words where the glyphs are; a fixed 560 px box left a Linux row's last 36 px outside every
     * word (PR #78 CI: unexplained ink, so handwriting).
     */
    private static final Font TYPED = new Font(Font.SERIF, Font.PLAIN, 26);
    private static final FontMetrics TYPED_METRICS = metrics();

    private static FontMetrics metrics() {
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        try {
            return g.getFontMetrics(TYPED);
        } finally {
            g.dispose();
        }
    }

    /** A scanned page: typed rows, and what the scan added. */
    private static BufferedImage scan(boolean faxTexture, boolean handwriting) {
        BufferedImage page = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, W, H);
        g.setColor(Color.BLACK);
        g.setFont(TYPED);
        for (int i = 0; i < LINES; i++) g.drawString(ROW, ROW_LEFT, LINE_TOP + i * LINE_GAP);
        if (faxTexture) {
            Random random = new Random(164);
            for (int i = 0; i < W * H / 120; i++) page.setRGB(random.nextInt(W), random.nextInt(H), 0x202020);
            for (int i = 0; i < 3; i++) g.fillRect(0, 300 + i * 400, W, 2);              // scan lines
            g.setStroke(new BasicStroke(2));
            g.drawLine(100, 1000, 1150, 1050);                                           // a slanted table rule
            g.drawRect(900, 1200, 260, 120);                                             // a box
            g.setColor(new Color(90, 90, 90));
            g.fillRect(0, 1450, 40, 200);                                                // shading at the edge
        }
        if (handwriting) {
            g.setColor(new Color(20, 30, 90));
            g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int[] xs = new int[40], ys = new int[40];
            for (int word = 0; word < 3; word++) {
                for (int i = 0; i < xs.length; i++) {
                    xs[i] = 150 + word * 260 + i * 5;
                    ys[i] = 1150 + (int) (14 * Math.sin(i * 1.3)) + (i % 7 == 0 ? -12 : 0);
                }
                g.drawPolyline(xs, ys, xs.length);                                       // a written word
            }
        }
        g.dispose();
        return page;
    }

    /**
     * What OCR read of the typed rows: every row's words, here read unsurely (as on a fax): 0.55, under the 0.6 that
     * used to leave a word's ink unexplained and over {@link PageRouter#UNREAD_WORD}.
     */
    private static OcrPort.OcrPageOutput typedRowsReadUnsurely() {
        return rows(0.55, -1, null);
    }

    /**
     * The typed rows read at {@code confidence}; row {@code odd} (if any) read as {@code oddText} at confidence 0. Each
     * word box is where its row was drawn (measured in {@link #TYPED}), with a 5 px margin, as Tesseract places a word.
     */
    private static OcrPort.OcrPageOutput rows(double confidence, int odd, String oddText) {
        StringBuilder text = new StringBuilder();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        int margin = 5;
        double left = (ROW_LEFT - margin) / (double) W;
        double width = (TYPED_METRICS.stringWidth(ROW) + 2 * margin) / (double) W;
        double height = (TYPED_METRICS.getAscent() + TYPED_METRICS.getDescent() + 2 * margin) / (double) H;
        for (int i = 0; i < LINES; i++) {
            if (i > 0) text.append('\n');
            int start = text.length();
            text.append(i == odd ? oddText : ROW);
            double top = (LINE_TOP + i * LINE_GAP - TYPED_METRICS.getAscent() - margin) / (double) H;
            spans.add(new OcrPort.OcrTextSpan(start, text.length(), left, top, width, height,
                    i == odd ? 0.0 : confidence));
        }
        return new OcrPort.OcrPageOutput(text.toString(), spans, 0.9);
    }

    private static PageRoute routeScan(BufferedImage image, OcrPort.OcrPageOutput read) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            PDImageXObject scan = LosslessFactory.createFromImage(document, image);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(scan, 0, 0, PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight());
            }
            PageRouter router = new PageRouter(input -> read, new TesseractOcrProperties());
            return router.route(document, new PDFRenderer(document), 0, read, true, 0.85);
        }
    }

    /** DET-18: a scanned statement with fax texture and no handwriting is not sent to vision as handwriting. */
    @Test
    void faxTextureScanLinesBoxesAndTypedWordsReadUnsurelyAreNoHandwriting() throws Exception {
        PageRoute route = routeScan(scan(true, false), typedRowsReadUnsurely());
        assertFalse(route.reasons().contains(PageRoute.Reason.HANDWRITING), "reasons " + route.reasons());
        assertEquals(PageRoute.Path.FAST, route.path());
    }

    /** DET-19: real handwriting OCR could not read is sent to vision. */
    @Test
    void writtenWordsOcrCouldNotReadAreHandwriting() throws Exception {
        PageRoute route = routeScan(scan(true, true), typedRowsReadUnsurely());
        assertTrue(route.reasons().contains(PageRoute.Reason.HANDWRITING), "reasons " + route.reasons());
        assertEquals(PageRoute.Path.VISION, route.path());
    }

    /**
     * Task 0164 benchmark (v6 {@code 465903253765-02}): OCR read a printed date of birth on a scanned form as "Loess"
     * at confidence 0.00. A word OCR could not read may be a value it garbled: the page goes to the vision model
     * (LOW_OCR_CONFIDENCE, not HANDWRITING), even when the page's mean is high. The same page read clearly goes fast.
     */
    @Test
    void aWordOcrCouldNotReadSendsTheScanToVision() throws Exception {
        PageRoute garbled = routeScan(scan(false, false), rows(0.95, 4, "Loess"));
        assertEquals(PageRoute.Path.VISION, garbled.path(), "reasons " + garbled.reasons());
        assertTrue(garbled.reasons().contains(PageRoute.Reason.LOW_OCR_CONFIDENCE), "reasons " + garbled.reasons());
        assertFalse(garbled.reasons().contains(PageRoute.Reason.HANDWRITING), "reasons " + garbled.reasons());
        PageRoute clear = routeScan(scan(false, false), rows(0.95, -1, null));
        assertEquals(PageRoute.Path.FAST, clear.path(), "reasons " + clear.reasons());
        assertTrue(PageRouter.unread(new PageRouter.Word("777-867-0933", 0, 0, 0.1, 0.01, 0.22)));
        assertFalse(PageRouter.unread(new PageRouter.Word("|", 0, 0, 0.01, 0.01, 0.0)), "a bare symbol is no word");
        assertFalse(PageRouter.unread(new PageRouter.Word("Borrower", 0, 0, 0.1, 0.01, 0.55)));
    }

    /**
     * Task 0164 benchmark (v6b {@code 585382294439-02}): OCR read no word at all over a credit score in a table cell,
     * and the digits were a small share of their region's ink (19 of 220 px). Letter-sized marks OCR left unread send
     * the page to vision however much other ink touches them; the same page without the digits goes fast.
     */
    @Test
    void digitsOcrReadNoWordOfSendTheScanToVisionWhateverInkTouchesThem() throws Exception {
        PageRoute withDigits = routeScan(cell(true), rows(0.95, -1, null));
        assertEquals(PageRoute.Path.VISION, withDigits.path(), "reasons " + withDigits.reasons());
        assertTrue(withDigits.reasons().contains(PageRoute.Reason.HANDWRITING), "reasons " + withDigits.reasons());
        PageRoute without = routeScan(cell(false), rows(0.95, -1, null));
        assertEquals(PageRoute.Path.FAST, without.path(), "reasons " + without.reasons());
    }

    /** The typed rows, and a table cell lower down: a filled block, with "789" printed beside it when asked. */
    private static BufferedImage cell(boolean digits) {
        BufferedImage page = scan(false, false);
        Graphics2D g = page.createGraphics();
        g.setColor(Color.BLACK);
        g.fillRect(346, 1128, 50, 40);                                           // under 40 px at 100 dpi: no "long line"
        if (digits) {
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 26));
            g.drawString("789", 300, 1160);
        }
        g.dispose();
        return page;
    }

    /** Owner D7 (audit R18): "design" and "assign" are no signature labels; "Signature", "Initials" and "Sign" are. */
    @Test
    void signatureLabelsAreWholeWords() {
        for (String label : List.of("Signature:", "SIGNATURE", "Initials", "Sign", "signed", "DocuSigned")) {
            assertTrue(PageRouter.signatureWord(label), label);
        }
        for (String other : List.of("Design:", "assign", "Assignee", "consignment", "initially", "Signal")) {
            assertFalse(PageRouter.signatureWord(other), other);
        }
        double[] ink = {0.30, 0.80, 0.20, 0.03};
        assertFalse(PageRouter.nearSignatureLabel(ink, List.of(new PageRouter.Word("Design:", 0.1, 0.81, 0.1, 0.015, 1))));
        assertTrue(PageRouter.nearSignatureLabel(ink, List.of(new PageRouter.Word("Signature:", 0.1, 0.81, 0.1, 0.015, 1))));
        assertTrue(PageRouter.nearSignatureLabel(ink, List.of(new PageRouter.Word("DocuSigned", 0.3, 0.78, 0.1, 0.015, 1))),
                "DocuSign prints its label above the signature");
        assertFalse(PageRouter.nearSignatureLabel(ink, List.of(new PageRouter.Word("Signature:", 0.3, 0.70, 0.1, 0.015, 1))),
                "only DocuSign's label counts above");
    }

    /**
     * DET-20: a DocuSign-style contract: a signature under "DocuSigned by:" and initials in the PDF's own signature field
     * with no label beside them. Both are signatures and the page takes the fast path.
     */
    @Test
    void aDocuSignPageWithSignaturesAndAnUnlabelledSignatureFieldGoesTheFastPath() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            PDAcroForm form = new PDAcroForm(document);
            document.getDocumentCatalog().setAcroForm(form);
            PDSignatureField initials = new PDSignatureField(form);
            PDAnnotationWidget widget = initials.getWidgets().get(0);
            PDRectangle place = new PDRectangle(420, 150, 90, 40);
            widget.setRectangle(place);
            widget.setPage(page);
            page.getAnnotations().add(widget);
            form.getFields().add(initials);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(font, 11);
                content.newLineAtOffset(72, 700);
                content.showText("The buyer agrees to the terms of this purchase agreement and its schedules.");
                content.newLineAtOffset(0, -300);
                content.showText("DocuSigned by:");
                content.endText();
                content.drawImage(LosslessFactory.createFromImage(document, scribble(200, 50)), 72, 340, 200, 50);
                content.drawImage(LosslessFactory.createFromImage(document, scribble(90, 40)), 420, 150, 90, 40);
            }
            AtomicInteger ocr = new AtomicInteger();
            PageRouter router = new PageRouter(input -> {
                ocr.incrementAndGet();
                return new OcrPort.OcrPageOutput("", List.of(), 0);
            }, new TesseractOcrProperties());
            PageRoute route = router.route(document, new PDFRenderer(document), 0, null, true, 0.85);
            assertEquals(PageRoute.Path.FAST_SIGNATURE, route.path(), "reasons " + route.reasons());
            assertEquals(2, route.signatures().size());
            assertEquals(0, ocr.get(), "a digital page is not OCR'd");
        }
    }

    /** Audit R10: the router takes "enough stored text" from the same setting as the text reading. */
    @Test
    void theRoutersStoredTextNumberIsTheSetting() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                content.newLineAtOffset(72, 700);
                content.showText("Twenty letters here");
                content.endText();
            }
            for (int setting : new int[]{10, 32}) {
                TesseractOcrProperties properties = new TesseractOcrProperties();
                properties.setMinNativeCharacters(setting);
                AtomicInteger ocr = new AtomicInteger();
                new PageRouter(input -> {
                    ocr.incrementAndGet();
                    return new OcrPort.OcrPageOutput("Twenty letters here", List.of(), 0.95);
                }, properties).route(document, new PDFRenderer(document), 0, null, true, 0.85);
                assertEquals(setting == 10 ? 0 : 1, ocr.get(), "setting " + setting);
            }
        }
    }

    private static BufferedImage scribble(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(10, 20, 80));
        g.setStroke(new BasicStroke(2.5f));
        int[] xs = new int[30], ys = new int[30];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = 5 + i * (w - 10) / xs.length;
            ys[i] = h / 2 + (int) (h / 3.0 * Math.sin(i * 1.1));
        }
        g.drawPolyline(xs, ys, xs.length);
        g.dispose();
        return image;
    }
}
