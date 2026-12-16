package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.TextExtractionPort;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Local/demo PDF text extraction using Apache PDFBox.
 * Extracts embedded text from digital PDFs, including per-glyph positional data
 * so detected character ranges can later be mapped to page coordinates automatically.
 *
 * <p>Limitations:
 * <ul>
 *   <li>Only extracts embedded/digital text (not scanned images)</li>
 *   <li>If a PDF has no embedded text, returns empty result with hasEmbeddedText=false</li>
 *   <li>Scanned pages are read by OCR elsewhere ({@code HybridPdfTextExtractionAdapter} with Tesseract), not here</li>
 * </ul>
 *
 * <p>PDFBox types are NOT exposed outside this class.
 * Extracted text is NOT written to logs.
 */
@Component
public class PdfBoxTextExtractionAdapter implements TextExtractionPort {

    private static final Logger log = LoggerFactory.getLogger(PdfBoxTextExtractionAdapter.class);

    /** Task 0300: turned text (a margin note at 90°) is read again as words and added to the page (switch). */
    private boolean turnedText = true;

    @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.TURNED_TEXT_VALUE)
    void setTurnedText(boolean enabled) {
        this.turnedText = enabled;
    }

    /** Task 0300: the same reader with turned text read as words, or not. */
    public PdfBoxTextExtractionAdapter withTurnedText(boolean enabled) {
        this.turnedText = enabled;
        return this;
    }

    @Override
    public TextExtractionOutput extract(InputStream content, String mimeType) {
        if (!"application/pdf".equals(mimeType)) {
            log.warn("Unsupported MIME type for text extraction: {}. Only application/pdf is supported.", mimeType);
            return new TextExtractionOutput(List.of(), 0, false);
        }

        try (PdfBoxTempFileSupport.StagedPdf staged = stageForProcessing(content, "lexavault-native-text-")) {
            refuseUnreadableForm(staged.document());
            TextExtractionOutput pages = extractDocument(staged.document());
            return withFields(staged.document(), pages);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to extract text from PDF", e);
        }
    }

    /**
     * Task 0026 (#113): stages the PDF for processing; a PDF that can't be opened is {@code LV-PRC-001}
     * ({@link PdfUnreadableException}). Shared with the hybrid adapter.
     */
    static PdfBoxTempFileSupport.StagedPdf stageForProcessing(InputStream content, String prefix) {
        try {
            return PdfBoxTempFileSupport.stage(content, prefix);
        } catch (IOException e) {
            throw com.securedoc.platform.infrastructure.pdf.PdfUnreadableException.forStageFailure(e,
                    "Failed to extract text from PDF");
        }
    }

    /** Package-private reuse for the hybrid adapter so a large PDF is staged only once. */
    TextExtractionOutput extractDocument(PDDocument document) throws IOException {
        int pageCount = document.getNumberOfPages();

        if (pageCount == 0) {
            return new TextExtractionOutput(List.of(), 0, false);
        }

        List<PageText> pages = new ArrayList<>(pageCount);
        long totalChars = 0;

        for (int i = 1; i <= pageCount; i++) {
            PageText page = extractPage(document, i);
            pages.add(page);
            totalChars += page.text().length();
        }

        boolean hasEmbeddedText = totalChars > 0;
        if (!hasEmbeddedText) {
            log.info("PDF has no extractable embedded text ({} pages). OCR provider required for scanned documents.", pageCount);
        }
        return new TextExtractionOutput(pages, totalChars, hasEmbeddedText);
    }

    /** Task 0047: only the given pages, each exactly as {@link #extract} gives it. */
    @Override
    public TextExtractionOutput extractPages(InputStream content, String mimeType, Set<Integer> pageNumbers) {
        if (!"application/pdf".equals(mimeType)) {
            return extract(content, mimeType);
        }
        try (PdfBoxTempFileSupport.StagedPdf staged = stageForProcessing(content, "lexavault-native-text-")) {
            PDDocument document = staged.document();
            refuseUnreadableForm(document);
            List<PageText> pages = new ArrayList<>();
            long totalChars = 0;
            for (int i : new TreeSet<>(pageNumbers)) {
                if (i < 1 || i > document.getNumberOfPages()) continue;
                PageText page = extractPage(document, i);
                pages.add(page);
                totalChars += page.text().length();
            }
            return withFields(document, new TextExtractionOutput(pages, totalChars, totalChars > 0));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to extract text from PDF", e);
        }
    }

    /** Task 0053: the same pages with their form fields' text (the routing to OCR looks at the page's own text only). */
    private static TextExtractionOutput withFields(PDDocument document, TextExtractionOutput output) throws IOException {
        List<PageText> pages = new ArrayList<>(output.pages().size());
        long totalChars = 0;
        for (PageText page : output.pages()) {
            PageText withFields = PdfFormFieldText.with(document, document.getPage(page.pageNumber() - 1), page);
            pages.add(withFields);
            totalChars += withFields.text().length();
        }
        return new TextExtractionOutput(pages, totalChars, totalChars > 0, output.usedOcr());
    }

    /**
     * Task 0053: a form that exists only as XFA (made by the viewer, not drawn on the pages) can't be read here: the
     * document stops with LV-PRC-010. A form that has both XFA and ordinary fields is read by its fields; its XFA part
     * is not shown on a page and never reaches the output.
     */
    static void refuseUnreadableForm(PDDocument document) {
        var catalog = document.getDocumentCatalog();
        var form = catalog.getAcroForm(null);
        if (form == null || form.getXFA() == null) return;
        boolean shownField = false;
        for (PDPage page : document.getPages()) {
            try {
                shownField |= page.getAnnotations().stream().anyMatch(
                        org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget.class::isInstance);
            } catch (IOException unreadable) {
                throw new com.securedoc.platform.infrastructure.pdf.PdfFormUnreadableException();
            }
        }
        boolean madeByTheViewer = catalog.getCOSObject().getBoolean(
                org.apache.pdfbox.cos.COSName.getPDFName("NeedsRendering"), false);
        if (madeByTheViewer || !shownField) {
            throw new com.securedoc.platform.infrastructure.pdf.PdfFormUnreadableException();
        }
    }

    /** One page's embedded text and spans (1-based page number); package-private reuse for the hybrid adapter. */
    PageText extractPage(PDDocument document, int i) throws IOException {
        PDPage pdPage = document.getPage(i - 1);
        PDRectangle mediaBox = pdPage.getMediaBox();
        float pageWidth = mediaBox.getWidth();
        float pageHeight = mediaBox.getHeight();

        // Task 0324 part 2: with turned text on, the turned glyphs are read once, by TurnedText, as lines; the ordinary
        // reading (one or two characters a line, or pieces at 270°) leaves them out, so no unlabelled copy of a value stays.
        PositionCapturingStripper stripper = new PositionCapturingStripper(pageWidth, pageHeight, turnedText);
        stripper.setStartPage(i);
        stripper.setEndPage(i);
        stripper.getText(document);

        String pageText = stripper.getCapturedText();
        List<TextSpan> spans = stripper.getSpans();
        if (turnedText) {
            // Task 0300: the turned lines after the page's own text, each character with its box where it is printed.
            TurnedText.Lines turned = TurnedText.read(document, i);
            if (!turned.isEmpty()) {
                int base = pageText.length() + 1;
                pageText = pageText + "\n" + turned.text();
                spans = new ArrayList<>(spans);
                for (TextSpan span : turned.spans()) {
                    spans.add(span.shifted(base));
                }
            }
        }
        return new PageText(
                i,
                Math.round(pageWidth),
                Math.round(pageHeight),
                pageText,
                spans);
    }

    /**
     * PDFTextStripper subclass that records per-glyph-run positional data alongside
     * the character offsets in the emitted page text. Coordinates are normalized to
     * a top-left origin (matching the redaction adapter's coordinate space).
     */
    private static final class PositionCapturingStripper extends PDFTextStripper {

        private final float pageWidth;
        private final float pageHeight;
        private final List<TextSpan> spans = new ArrayList<>();
        private final StringBuilder captured = new StringBuilder();

        private final boolean leaveTurned;
        private int pageTurn;

        PositionCapturingStripper(float pageWidth, float pageHeight, boolean leaveTurned) throws IOException {
            this.pageWidth = pageWidth;
            this.pageHeight = pageHeight;
            this.leaveTurned = leaveTurned;
        }

        @Override
        protected void startPage(org.apache.pdfbox.pdmodel.PDPage page) throws IOException {
            pageTurn = page.getRotation();
            super.startPage(page);
        }

        @Override
        protected void processTextPosition(TextPosition text) {
            // Task 0324 part 2: a turned glyph is TurnedText's (read there as a line, its box where it is printed).
            if (leaveTurned && TurnedText.turned(text, pageTurn)) return;
            super.processTextPosition(text);
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
            for (TextPosition tp : textPositions) {
                int charStart = captured.length();
                String unicode = tp.getUnicode();
                if (unicode == null) {
                    unicode = "";
                }
                captured.append(unicode);
                int charEnd = captured.length();

                if (unicode.isBlank() || pageWidth <= 0 || pageHeight <= 0) {
                    continue;
                }

                // TextPosition getXDirAdj/getYDirAdj use a top-left origin.
                float x = tp.getXDirAdj();
                float y = tp.getYDirAdj();
                float w = tp.getWidthDirAdj();
                float h = tp.getHeightDir();

                double left = clamp(x / pageWidth);
                double top = clamp((y - h) / pageHeight);
                double width = clamp(w / pageWidth);
                double height = clamp(h / pageHeight);

                if (width <= 0 || height <= 0) {
                    continue;
                }
                if (left + width > 1.0) width = 1.0 - left;
                if (top + height > 1.0) height = 1.0 - top;
                if (width <= 0 || height <= 0) {
                    continue;
                }

                double[] glyph = glyphExtent(tp, y);
                spans.add(new TextSpan(charStart, charEnd, left, top, width, height, 1.0, false,
                        Double.isNaN(glyph[0]) ? Double.NaN : clamp(glyph[0] / pageHeight),
                        Double.isNaN(glyph[1]) ? Double.NaN : clamp(glyph[1] / pageHeight)));
            }
        }

        /**
         * The character's full printed height, from the font's own box at its size: the height above ({@code
         * getHeightDir}) is the PDF library's shorter estimate, and a cover that stops there leaves the characters'
         * tops readable. NaN, NaN when the font gives no usable box, or a Type 3 font, whose box is in its own units.
         */
        private static double[] glyphExtent(TextPosition tp, float baseline) {
            double[] unknown = {Double.NaN, Double.NaN};
            org.apache.pdfbox.pdmodel.font.PDFont font = tp.getFont();
            if (font == null || font instanceof org.apache.pdfbox.pdmodel.font.PDType3Font) return unknown;
            try {
                org.apache.fontbox.util.BoundingBox box = font.getBoundingBox();
                float size = tp.getFontSizeInPt();
                if (box == null || size <= 0 || box.getUpperRightY() <= 0 || box.getLowerLeftY() > 0) return unknown;
                return new double[] {baseline - box.getUpperRightY() / 1000f * size,
                        baseline - box.getLowerLeftY() / 1000f * size};
            } catch (IOException | RuntimeException e) {
                return unknown;
            }
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            captured.append('\n');
        }

        @Override
        protected void writeWordSeparator() throws IOException {
            captured.append(' ');
        }

        String getCapturedText() {
            return captured.toString();
        }

        List<TextSpan> getSpans() {
            return spans;
        }

        private static double clamp(double v) {
            if (v < 0.0) return 0.0;
            if (v > 1.0) return 1.0;
            return v;
        }
    }
}
