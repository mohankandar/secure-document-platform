package com.securedoc.platform.infrastructure.redaction;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOptions;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0155: a page with several content streams and more than 16 KB of drawing. PDFBox 3.0.2's
 * {@code PDPage.getContents()} stops at 16384 bytes on such a page; every place that reads a page's drawing must see
 * all of it. Each test below draws the thing that matters after the first 16 KB. Task 0157 moved to PDFBox 3.0.8,
 * which fixes it at the source; the workaround stays as a guard.
 */
class PageContentAcrossStreamsTest {

    private static final String VALUE = "412-55-7531";

    private final PdfBoxBurnFlatRedactionAdapter redaction = new PdfBoxBurnFlatRedactionAdapter();
    private Logger pdfboxRead;
    private ListAppender<ILoggingEvent> readErrors;

    @BeforeEach
    void captureReadErrors() {
        pdfboxRead = (Logger) LoggerFactory.getLogger("org.apache.pdfbox.io.RandomAccessInputStream");
        readErrors = new ListAppender<>();
        readErrors.start();
        pdfboxRead.addAppender(readErrors);
    }

    @AfterEach
    void noReadErrors() {
        pdfboxRead.detachAppender(readErrors);
        assertTrue(readErrors.list.isEmpty(), "PDFBox read a page's drawing short: " + readErrors.list);
    }

    @Test
    void pageContentReadsEveryStream() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            String after = "BT /F1 12 Tf 72 700 Td (AFTER) Tj ET";
            page.setContents(List.of(stream(document, filler()), stream(document, after)));

            byte[] all = PageContent.bytes(page);

            assertEquals(filler().length() + 1 + after.length(), all.length);
            assertTrue(new String(all, StandardCharsets.ISO_8859_1).endsWith(after));
            assertEquals("ET", ((Operator) last(PageContent.tokens(page))).getName());
        }
    }

    /**
     * Task 0157: PDFBox 3.0.8 itself joins a page's streams past 16 KB (3.0.2 stopped at 16384 bytes). Our code still
     * reads each stream on its own ({@link PageContent}); this test only shows a downgrade of PDFBox.
     */
    @Test
    void pdfboxItselfJoinsEveryStreamPast16Kb() throws Exception {
        String after = "BT /F1 12 Tf 72 700 Td (AFTER) Tj ET";
        try (PDDocument document = Loader.loadPDF(sourcePdf(after));
             var in = document.getPage(0).getContents()) {
            String joined = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertTrue(joined.length() > 16_384, "PDFBox stopped at " + joined.length() + " bytes: downgraded below 3.0.8?");
            assertTrue(joined.length() >= filler().length() + after.length(), "joined " + joined.length() + " bytes");
            assertTrue(joined.stripTrailing().endsWith(after), "the second stream is read to its end");
        }
    }

    @Test
    void pageWithoutContentHasNoDrawing() throws Exception {
        PDPage page = new PDPage();
        assertEquals(0, PageContent.bytes(page).length);
        assertTrue(PageContent.tokens(page).isEmpty());
    }

    /**
     * The final check ({@link PdfWholeFileCheck}) reads each stream on its own and the page as a whole. A value whose
     * text is split over two streams after the first 16 KB is only seen in the whole page.
     */
    @Test
    void finalCheckSeesAValueSplitOverTwoStreamsAfterTheFirst16Kb() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage page = page(document);
            page.setContents(List.of(
                    stream(document, filler() + "BT /F1 12 Tf 72 700 Td (412-55-) Tj"),
                    stream(document, "(7531) Tj ET")));
            pdf = bytes(document);
        }
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertEquals(PdfWholeFileCheck.Result.REDACTED_VALUE,
                    PdfWholeFileCheck.run(document, RedactedValues.of(List.of(VALUE))));
        }
    }

    /** A copied page keeps a picture it draws after the first 16 KB. */
    @Test
    void copiedPageKeepsAPictureDrawnAfterTheFirst16Kb() throws Exception {
        byte[] pdf = sourcePdf("q 100 0 0 100 300 300 cm /Im1 Do Q BT /F1 12 Tf 72 650 Td (KEEP-AFTER) Tj ET");

        try (PDDocument output = redacted(pdf, RedactionOptions.IMAGE_ONLY)) {
            PDPage page = output.getPage(0);
            assertTrue(text(output).contains("KEEP-AFTER"), "the page is copied, not drawn as a picture");
            PDResources resources = page.getResources();
            assertTrue(resources.getXObject(COSName.getPDFName("Im1")) instanceof PDImageXObject,
                    "the picture drawn after 16 KB is still in the page's resources");
        }
    }

    /** Marked-content properties after the first 16 KB are removed like the ones before. */
    @Test
    void cleanerRemovesMarkedPropertiesAfterTheFirst16Kb() throws Exception {
        byte[] pdf = sourcePdf("/Span <</ActualText (HIDDEN-AFTER)>> BDC BT /F1 12 Tf 72 600 Td (SHOWN-AFTER) Tj ET EMC");

        try (PDDocument output = redacted(pdf, RedactionOptions.IMAGE_ONLY)) {
            String drawing = new String(PageContent.bytes(output.getPage(0)), StandardCharsets.ISO_8859_1);
            assertFalse(drawing.contains("HIDDEN-AFTER"), "marked-content properties are removed from the whole page");
            assertTrue(text(output).contains("SHOWN-AFTER"));
        }
    }

    /** When the cleaner rewrites a page, the rewritten page still has everything after the first 16 KB. */
    @Test
    void cleanerKeepsTheDrawingAfterTheFirst16KbWhenItRewritesThePage() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage page = page(document);
            page.setContents(List.of(
                    stream(document, "/Span <</ActualText (EARLY)>> BDC EMC\n" + filler()),
                    stream(document, "BT /F1 12 Tf 72 600 Td (SHOWN-AFTER) Tj ET")));
            pdf = bytes(document);
        }

        try (PDDocument output = redacted(pdf, RedactionOptions.IMAGE_ONLY)) {
            String drawing = new String(PageContent.bytes(output.getPage(0)), StandardCharsets.ISO_8859_1);
            assertFalse(drawing.contains("EARLY"));
            assertTrue(text(output).contains("SHOWN-AFTER"), "nothing after 16 KB is lost when the page is rewritten");
        }
    }

    /** The test mark closes every state the page leaves open, also one opened after the first 16 KB. */
    @Test
    void markClosesAStateOpenedAfterTheFirst16Kb() throws Exception {
        byte[] pdf = sourcePdf("q 1 0 0 1 0 0 cm");

        try (PDDocument output = redacted(pdf, new RedactionOptions(false, true))) {
            int depth = 0;
            int lowest = 0;
            for (Object token : PageContent.tokens(output.getPage(0))) {
                if (!(token instanceof Operator operator)) continue;
                if (operator.getName().equals("q")) depth++;
                if (operator.getName().equals("Q")) lowest = Math.min(lowest, --depth);
            }
            assertEquals(0, lowest, "no Q without its q");
            assertEquals(0, depth, "every q is closed");
        }
    }

    private PDDocument redacted(byte[] pdf, RedactionOptions options) throws Exception {
        RedactionOutput output = redaction.redact(new ByteArrayInputStream(pdf), List.of(), options);
        try (var content = output.redactedPdfContent(); var in = content.openStream()) {
            return Loader.loadPDF(in.readAllBytes());
        }
    }

    /** One page: 20 KB of plain lines in a first stream, then {@code after} in a second. */
    private static byte[] sourcePdf(String after) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = page(document);
            page.setContents(List.of(stream(document, filler()), stream(document, after)));
            return bytes(document);
        }
    }

    private static PDPage page(PDDocument document) throws Exception {
        PDPage page = new PDPage();
        document.addPage(page);
        PDResources resources = new PDResources();
        resources.put(COSName.getPDFName("F1"), new PDType1Font(Standard14Fonts.FontName.HELVETICA));
        BufferedImage picture = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        resources.put(COSName.getPDFName("Im1"), LosslessFactory.createFromImage(document, picture));
        page.setResources(resources);
        return page;
    }

    /** About 20 KB of thin grey lines: more than PDFBox 3.0.2's 16384 bytes. */
    private static String filler() {
        StringBuilder lines = new StringBuilder("0.9 G 0.1 w\n");
        for (int i = 0; lines.length() < 20_000; i++) {
            int y = 20 + (i % 700);
            lines.append("20 ").append(y).append(" m 40 ").append(y).append(" l S\n");
        }
        return lines.toString();
    }

    private static PDStream stream(PDDocument document, String drawing) throws Exception {
        PDStream stream = new PDStream(document);
        try (OutputStream out = stream.createOutputStream(COSName.FLATE_DECODE)) {
            out.write(drawing.getBytes(StandardCharsets.ISO_8859_1));
        }
        return stream;
    }

    private static byte[] bytes(PDDocument document) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    private static String text(PDDocument document) throws Exception {
        return new PDFTextStripper().getText(document);
    }

    private static Object last(List<Object> tokens) {
        return new ArrayList<>(tokens).get(tokens.size() - 1);
    }
}
