package com.securedoc.platform.infrastructure.routing;

import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PdfBoxDerivedPdfBuilderAdapterTest {
    @Test
    void buildsDistinctPagesInOriginalSourceOrder() throws Exception {
        byte[] source = pdfWithPages("PAGE-1", "PAGE-2", "PAGE-3");
        try (var derived = new PdfBoxDerivedPdfBuilderAdapter().build(new ByteArrayInputStream(source), List.of(3, 1, 3));
             var stream = derived.openStream();
             var staged = PdfBoxTempFileSupport.stage(stream, "test-derived-")) {
            PDDocument document = staged.document();
            assertEquals(2, document.getNumberOfPages());
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.indexOf("PAGE-1") >= 0);
            assertTrue(text.indexOf("PAGE-3") > text.indexOf("PAGE-1"));
            assertFalse(text.contains("PAGE-2"));
        }
    }

    @Test
    void savesWithoutPdfboxOverwriteWarning() throws Exception {
        // Task 0155: saved into the pre-created work file through a stream.
        var pdfbox = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(PDDocument.class);
        var warnings = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        warnings.start();
        pdfbox.addAppender(warnings);
        try (var derived = new PdfBoxDerivedPdfBuilderAdapter().build(new ByteArrayInputStream(pdfWithPages("A", "B")),
                List.of(1, 2))) {
            assertTrue(derived.contentLength() > 0);
        } finally {
            pdfbox.detachAppender(warnings);
        }
        assertTrue(warnings.list.isEmpty(), "PDFBox warned: " + warnings.list);
    }

    @Test
    void rejectsPageOutsideRedactedMaster() throws Exception {
        byte[] source = pdfWithPages("ONLY");
        assertThrows(IllegalArgumentException.class,
                () -> new PdfBoxDerivedPdfBuilderAdapter().build(new ByteArrayInputStream(source), List.of(2)));
    }

    private byte[] pdfWithPages(String... values) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (String value : values) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                    content.beginText();
                    content.setFont(font, 12);
                    content.newLineAtOffset(72, 700);
                    content.showText(value);
                    content.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
