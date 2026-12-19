package com.securedoc.platform.application.port.out;

import java.io.InputStream;
import java.util.List;

/**
 * Outbound port for extracting normalized page text and trusted page coordinates.
 * Implementations may use native PDF text, OCR, or a hybrid of both.
 *
 * <p>The application layer depends only on this interface — never on PDFBox,
 * Tesseract, cloud OCR SDKs, or other framework-specific libraries.
 */
public interface TextExtractionPort {

    /**
     * Extracts normalized text from the given content stream.
     *
     * @param content  the document content (e.g., PDF binary)
     * @param mimeType the MIME type of the content (e.g., "application/pdf")
     * @return extraction result with per-page text and positions
     */
    TextExtractionOutput extract(InputStream content, String mimeType);

    /**
     * Task 0047: extracts only the given pages (1-based; numbers outside the document are ignored). Each returned page
     * is exactly what {@link #extract} returns for that page (same text, so the same offsets), because every page is
     * normalized on its own. This default extracts everything and keeps the given pages; an adapter that can skip pages
     * (and their OCR) overrides it.
     */
    default TextExtractionOutput extractPages(InputStream content, String mimeType, java.util.Set<Integer> pageNumbers) {
        TextExtractionOutput all = extract(content, mimeType);
        List<PageText> kept = all.pages().stream().filter(page -> pageNumbers.contains(page.pageNumber())).toList();
        long characters = kept.stream().mapToLong(page -> page.text().length()).sum();
        return new TextExtractionOutput(kept, characters, all.hasEmbeddedText(),
                kept.stream().anyMatch(page -> page.source() == ExtractionSource.OCR));
    }

    /**
     * Task 0064: the same pages ({@code null}: all), and how each is to be read (see {@link
     * com.securedoc.platform.domain.vision.PageRoute}). A page the text reader cannot read (no text, or too poor) does
     * not fail the document: it comes back with what was read and is routed to vision. This default routes nothing.
     */
    default RoutedOutput extractRouted(InputStream content, String mimeType, java.util.Set<Integer> pageNumbers,
                                       double ocrThreshold) {
        return new RoutedOutput(pageNumbers == null ? extract(content, mimeType)
                : extractPages(content, mimeType, pageNumbers), List.of());
    }

    /** Task 0064: as {@link #extractRouted}, without the routing checks. This default reads as {@link #extract} does. */
    default TextExtractionOutput extractReadable(InputStream content, String mimeType,
                                                 java.util.Set<Integer> pageNumbers) {
        return pageNumbers == null ? extract(content, mimeType) : extractPages(content, mimeType, pageNumbers);
    }

    /**
     * Task 0209: as {@link #extractReadable}, for our own finished file. A page drawn as a picture with invisible text
     * over it is read from that text, which is our own reading of the redacted page; a sender's file with such pages is
     * read by OCR instead ({@link #extractReadable}). This default reads as {@link #extractReadable} does.
     */
    default TextExtractionOutput extractFinished(InputStream content, String mimeType,
                                                 java.util.Set<Integer> pageNumbers) {
        return extractReadable(content, mimeType, pageNumbers);
    }

    /**
     * Task 0194: as {@link #extractReadable}, every page read by OCR even when it carries a text layer (the final check's
     * second reading of a picture page). This default reads as {@link #extractReadable} does.
     */
    default TextExtractionOutput extractByOcr(InputStream content, String mimeType, java.util.Set<Integer> pageNumbers) {
        return extractReadable(content, mimeType, pageNumbers);
    }

    /**
     * Task 0119: every page's own text (and its form fields) as stored in the file, without OCR: the final check's quick
     * search. This default reads as {@link #extract} does (more, never less); an adapter that can skip OCR overrides it.
     */
    default TextExtractionOutput extractTextLayer(InputStream content, String mimeType) {
        return extract(content, mimeType);
    }

    /** Task 0064: the pages' text and their routes. */
    record RoutedOutput(TextExtractionOutput text, List<com.securedoc.platform.domain.vision.PageRoute> routes) {
        public RoutedOutput {
            routes = List.copyOf(routes);
        }
    }

    /** Source used to normalize a page into text + coordinates. */
    enum ExtractionSource {
        NATIVE_PDF_TEXT,
        OCR
    }

    /** Provider-neutral non-text page evidence used only for safe spatial reasoning. */
    enum VisualRegionType {
        SOLID_DARK_RECTANGLE,
        /**
         * E6 (owner, after task 0164): ink on an OCR page that no OCR word with a letter or digit explains, form lines
         * and table rules apart. Marks a reader could not read.
         */
        UNEXPLAINED_INK,
        /**
         * E6: the whole page; says the page's ink was checked, so a field with neither a word nor unexplained ink in it
         * is truly blank. Without it nothing is known about the ink, and a blank field stays held (fail closed).
         */
        INK_CHECKED,
        /**
         * Text set at a slant: a word box much taller than the page's usual line whose ink runs along a slanted axis (a
         * stamp, a value written across the page). Made only while slanted text is looked for.
         */
        SLANTED_TEXT
    }

    /**
     * Result of a text extraction operation.
     * Contains per-page text and safe metadata — never stored in events or audit.
     */
    record TextExtractionOutput(
            List<PageText> pages,
            long totalCharacterCount,
            boolean hasEmbeddedText,
            boolean usedOcr
    ) {
        public TextExtractionOutput {
            if (pages == null) {
                pages = List.of();
            } else {
                pages = List.copyOf(pages);
            }
        }

        /** Compatibility constructor for native-only implementations. */
        public TextExtractionOutput(List<PageText> pages,
                                    long totalCharacterCount,
                                    boolean hasEmbeddedText) {
            this(pages, totalCharacterCount, hasEmbeddedText, false);
        }

        public int pageCount() {
            return pages.size();
        }

        /** True when native extraction and/or OCR produced usable text. */
        public boolean hasUsableText() {
            return totalCharacterCount > 0 && pages.stream().anyMatch(page -> !page.text().isBlank());
        }

        public long ocrPageCount() {
            return pages.stream().filter(page -> page.source() == ExtractionSource.OCR).count();
        }

        public long nativePageCount() {
            return pages.stream().filter(page -> page.source() == ExtractionSource.NATIVE_PDF_TEXT).count();
        }
    }

    /**
     * Text normalized from a single page.
     *
     * <p>{@code spans} carry positional data used to map detected character ranges
     * back to normalized page coordinates. Native PDF extraction and OCR populate
     * the same model so downstream AI/detection/redaction does not care where the
     * text came from.
     */
    record PageText(
            int pageNumber,
            int width,
            int height,
            String text,
            List<TextSpan> spans,
            List<VisualRegion> visualRegions,
            ExtractionSource source,
            double sourceConfidence,
            /* The reader that read the page's words: the standard reader, or the reading service. Null for a page read
               from its text layer. Each reader grades its words on its own scale, so its lines are its own. */
            com.securedoc.platform.application.reading.ReadingEngine reader,
            /* How much of the page's letter ink no read word explains, from 0 to 1 (letter-shaped ink only, form lines
               and rules apart). Null when the page's ink was not checked; always null for a page read from its text layer. */
            Double unreadLetterShare
    ) {
        public PageText {
            if (pageNumber < 1) {
                throw new IllegalArgumentException("Page number must be >= 1");
            }
            if (text == null) {
                text = "";
            }
            if (spans == null) {
                spans = List.of();
            } else {
                spans = List.copyOf(spans);
            }
            if (visualRegions == null) {
                visualRegions = List.of();
            } else {
                visualRegions = List.copyOf(visualRegions);
            }
            if (source == null) {
                source = ExtractionSource.NATIVE_PDF_TEXT;
            }
            if (Double.isNaN(sourceConfidence) || sourceConfidence < 0.0 || sourceConfidence > 1.0) {
                throw new IllegalArgumentException("Source confidence must be between 0.0 and 1.0");
            }
            if (source != ExtractionSource.OCR) {
                reader = null;
            } else if (reader == null) {
                reader = com.securedoc.platform.application.reading.ReadingEngine.STANDARD;
            }
            if (source != ExtractionSource.OCR || unreadLetterShare != null && unreadLetterShare.isNaN()) {
                unreadLetterShare = null;
            } else if (unreadLetterShare != null && (unreadLetterShare < 0.0 || unreadLetterShare > 1.0)) {
                throw new IllegalArgumentException("Unread letter share must be between 0.0 and 1.0");
            }
        }

        /** A page whose ink was not checked. */
        public PageText(int pageNumber, int width, int height, String text, List<TextSpan> spans,
                        List<VisualRegion> visualRegions, ExtractionSource source, double sourceConfidence,
                        com.securedoc.platform.application.reading.ReadingEngine reader) {
            this(pageNumber, width, height, text, spans, visualRegions, source, sourceConfidence, reader, null);
        }

        /** A page whose reader is the standard one when read by OCR. */
        public PageText(int pageNumber, int width, int height, String text, List<TextSpan> spans,
                        List<VisualRegion> visualRegions, ExtractionSource source, double sourceConfidence) {
            this(pageNumber, width, height, text, spans, visualRegions, source, sourceConfidence, null);
        }

        public PageText(int pageNumber, int width, int height, String text, List<TextSpan> spans,
                        ExtractionSource source, double sourceConfidence) {
            this(pageNumber, width, height, text, spans, List.of(), source, sourceConfidence);
        }

        public PageText(int pageNumber, int width, int height, String text, List<TextSpan> spans) {
            this(pageNumber, width, height, text, spans, List.of(), ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        }

        public PageText(int pageNumber, int width, int height, String text) {
            this(pageNumber, width, height, text, List.of());
        }

        /** No page text: it holds the values being redacted (task 0015). */
        @Override
        public String toString() {
            return "PageText[pageNumber=" + pageNumber + ", source=" + source
                    + ", characters=" + text.length() + ", spans=" + spans.size() + "]";
        }
    }

    /**
     * Trusted visual evidence recovered from the rendered page without storing page pixels.
     * Coordinates use the same normalized top-left coordinate system as {@link TextSpan}.
     */
    record VisualRegion(
            VisualRegionType type,
            double left,
            double top,
            double width,
            double height,
            double confidence
    ) {
        public VisualRegion {
            if (type == null) {
                throw new IllegalArgumentException("Visual region type is required");
            }
            if (left < 0.0 || top < 0.0 || width <= 0.0 || height <= 0.0
                    || left > 1.0 || top > 1.0 || left + width > 1.000001 || top + height > 1.000001) {
                throw new IllegalArgumentException("Visual region coordinates must be normalized to the page");
            }
            if (Double.isNaN(confidence) || confidence < 0.0 || confidence > 1.0) {
                throw new IllegalArgumentException("Visual region confidence must be between 0.0 and 1.0");
            }
        }
    }

    /**
     * Positional data for a run of characters within a page.
     * Character range is [startOffset, endOffset) into the page text.
     * Coordinates are normalized (0.0-1.0) with a top-left origin, matching the
     * coordinate space used by the redaction adapter.
     * <p>
     * {@code glyphTop} and {@code glyphBottom}: on a page that carries its own text, the full height its characters
     * may be printed at, from the font's own box. The box above ({@code top}, {@code height}) is shorter (the PDF
     * library's estimate) and every rule measures in it; only a cover reaches to the full height, so no character's
     * top shows above it. NaN when unknown: an OCR reading's box is already the ink.
     */
    record TextSpan(
            int startOffset,
            int endOffset,
            double left,
            double top,
            double width,
            double height,
            double confidence,
            boolean fromField,
            double glyphTop,
            double glyphBottom
    ) {
        /** Task 0105: {@code fromField} true for a form field's or annotation's value, placed by its box (task 0053). */
        public TextSpan(int startOffset, int endOffset, double left, double top, double width, double height,
                        double confidence, boolean fromField) {
            this(startOffset, endOffset, left, top, width, height, confidence, fromField, Double.NaN, Double.NaN);
        }

        public TextSpan(int startOffset, int endOffset, double left, double top, double width, double height,
                        double confidence) {
            this(startOffset, endOffset, left, top, width, height, confidence, false);
        }

        /** The same span, its offsets moved by {@code by}: where a page's text is joined to other text. */
        public TextSpan shifted(int by) {
            return new TextSpan(startOffset + by, endOffset + by, left, top, width, height, confidence, fromField,
                    glyphTop, glyphBottom);
        }

        /** The top a cover must reach: the font's full height where known, else the box's. */
        public double coverTop() {
            return Double.isNaN(glyphTop) ? top : Math.min(top, glyphTop);
        }

        /** The bottom a cover must reach: the font's full depth where known, else the box's. */
        public double coverBottom() {
            return Double.isNaN(glyphBottom) ? top + height : Math.max(top + height, glyphBottom);
        }

        /** Whether the font's full height is known (a page that carries its own text). */
        public boolean glyphHeightKnown() {
            return !Double.isNaN(glyphTop) && !Double.isNaN(glyphBottom);
        }

        public TextSpan {
            if (startOffset < 0 || endOffset < startOffset) {
                throw new IllegalArgumentException("Invalid span offsets");
            }
            if (Double.isNaN(confidence) || confidence < 0.0 || confidence > 1.0) {
                throw new IllegalArgumentException("Span confidence must be between 0.0 and 1.0");
            }
        }

        /** Compatibility constructor for trusted native PDF spans. */
        public TextSpan(int startOffset, int endOffset,
                        double left, double top, double width, double height) {
            this(startOffset, endOffset, left, top, width, height, 1.0);
        }
    }
}
