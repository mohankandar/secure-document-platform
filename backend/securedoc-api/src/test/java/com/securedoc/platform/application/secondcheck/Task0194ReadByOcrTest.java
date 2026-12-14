package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.infrastructure.extraction.HybridPdfTextExtractionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0194 item 1: the final check reads a picture page again by OCR ({@code extractByOcr}), never by the finished
 * page's searchable layer (the burn step's own OCR, which lost a row on v6d-16). A page whose text layer is meaningful
 * is still read from that layer by {@code extractReadable}, as before. Made-up text.
 */
class Task0194ReadByOcrTest {

    private static final String LAYER = "Harborline Federal Savings Bank 200 Commerce St Charlotte NC "
            + "Authorization to Obtain Consumer Credit Report in connection with the application";
    private static final String OCR = "Bureau Equifax Report Ref. 9489-686669-36";

    @Test
    void byOcrReadsThePageByOcrEvenWithATextLayer() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        HybridPdfTextExtractionAdapter adapter = adapter(asked);
        PageText byOcr = adapter.extractByOcr(new ByteArrayInputStream(pdf()), "application/pdf", Set.of(1))
                .pages().getFirst();
        assertEquals(1, asked.get(), "OCR was asked");
        assertEquals(ExtractionSource.OCR, byOcr.source());
        assertTrue(byOcr.text().contains("Report Ref."), "the row OCR read is there");
    }

    @Test
    void readableStillTakesAMeaningfulTextLayer() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        PageText readable = adapter(asked).extractReadable(new ByteArrayInputStream(pdf()), "application/pdf", Set.of(1))
                .pages().getFirst();
        assertEquals(0, asked.get(), "no OCR: unchanged for every other reader");
        assertEquals(ExtractionSource.NATIVE_PDF_TEXT, readable.source());
    }

    private static HybridPdfTextExtractionAdapter adapter(AtomicInteger asked) {
        OcrPort ocr = input -> {
            asked.incrementAndGet();
            return new OcrPort.OcrPageOutput(OCR, List.of(new OcrPort.OcrTextSpan(0, OCR.length(), 0.1, 0.28, 0.6,
                    0.012, 0.95)), 0.95);
        };
        return new HybridPdfTextExtractionAdapter(new PdfBoxTextExtractionAdapter(), ocr, new TesseractOcrProperties());
    }

    /** One page with a searchable text layer of its own. */
    private static byte[] pdf() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                content.newLineAtOffset(50, 700);
                content.showText(LAYER);
                content.endText();
            }
            document.save(out);
        }
        return out.toByteArray();
    }
}
