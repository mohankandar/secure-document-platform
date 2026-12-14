package com.securedoc.platform.application.port.out;

import java.io.InputStream;
import java.util.List;

/**
 * Outbound port for performing PDF redaction.
 * Implementations must permanently burn every target so original content is not recoverable
 * on a redacted page. Untouched pages may retain native PDF text/vector content when doing so
 * does not copy unsafe active content.
 *
 * <p>The application layer depends only on this interface — never on
 * PDFBox or other PDF manipulation libraries.
 */
public interface PdfRedactionPort {

    /**
     * Creates a redacted PDF from the original content.
     * The implementation must:
     * <ul>
     *   <li>Burn-flatten every page containing one or more redaction targets.</li>
     *   <li>Apply solid redaction rectangles over all target areas before output.</li>
     *   <li>Never preserve the source text layer or active annotations on a redacted page.</li>
     *   <li>May preserve untouched static pages losslessly to retain searchability and compact size.</li>
     *   <li>Must not copy document-level metadata or attachments into the finished artifact.</li>
     * </ul>
     *
     * @param originalPdf the original PDF content
     * @param targets     the areas to redact (page number + normalized bounding box); may be empty
     *                    when no sensitive findings exist
     * @return replayable redacted PDF content backed by bounded-memory infrastructure
     */
    RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets);

    /**
     * Task 0044 (R2 part 1, option B): as {@link #redact(InputStream, List)}, and when {@code options.searchableText()}
     * is on, every burned page also gets an invisible text layer made by OCR of the already-redacted image, so the
     * page is searchable while the boxes cannot leak into the text. Off is exactly {@link #redact(InputStream, List)}.
     * An implementation that cannot add the layer must refuse (fail closed), never silently return image-only pages.
     */
    default RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets, RedactionOptions options) {
        if (options != null && options.searchableText()) {
            throw new UnsupportedOperationException("This redaction engine cannot add a searchable text layer");
        }
        if (options != null && options.nonProductionMark()) {
            throw new UnsupportedOperationException("This redaction engine cannot mark a test output");
        }
        return redact(originalPdf, targets);
    }

    /**
     * Output options. {@link #IMAGE_ONLY} is today's output: redacted pages are images with no text. Task 0057:
     * {@code nonProductionMark} marks every page and the file (only under a licence for tests).
     */
    record RedactionOptions(boolean searchableText, boolean nonProductionMark) {
        public static final RedactionOptions IMAGE_ONLY = new RedactionOptions(false);
        public static final RedactionOptions SEARCHABLE = new RedactionOptions(true);

        public RedactionOptions(boolean searchableText) {
            this(searchableText, false);
        }
    }

    /**
     * A single area to redact on a specific page.
     * Coordinates are normalized (0.0-1.0) relative to page dimensions.
     */
    record RedactionTarget(
            int pageNumber,
            double left,
            double top,
            double width,
            double height,
            KeptDigits kept,
            CoveredCharacters covered
    ) {
        /** A value removed in full. */
        public RedactionTarget(int pageNumber, double left, double top, double width, double height) {
            this(pageNumber, left, top, width, height, null, null);
        }

        /** Task 0062: a value with its last four digits kept (or removed in full: {@code kept} null). */
        public RedactionTarget(int pageNumber, double left, double top, double width, double height, KeptDigits kept) {
            this(pageNumber, left, top, width, height, kept, null);
        }

        public RedactionTarget {
            if (pageNumber < 1) {
                throw new IllegalArgumentException("Page number must be >= 1");
            }
            if (left < 0.0 || left > 1.0) {
                throw new IllegalArgumentException("Left must be 0.0-1.0");
            }
            if (top < 0.0 || top > 1.0) {
                throw new IllegalArgumentException("Top must be 0.0-1.0");
            }
            if (width <= 0.0 || width > 1.0) {
                throw new IllegalArgumentException("Width must be > 0.0 and <= 1.0");
            }
            if (height <= 0.0 || height > 1.0) {
                throw new IllegalArgumentException("Height must be > 0.0 and <= 1.0");
            }
            if (left + width > 1.0) {
                throw new IllegalArgumentException("left + width must be <= 1.0");
            }
            if (top + height > 1.0) {
                throw new IllegalArgumentException("top + height must be <= 1.0");
            }
        }

        public static RedactionTarget of(int pageNumber, double left, double top,
                                           double width, double height) {
            return new RedactionTarget(pageNumber, left, top, width, height);
        }

        /** Task 0062: the same area, with the last four digits drawn on the cover. */
        public RedactionTarget keeping(KeptDigits digits) {
            return new RedactionTarget(pageNumber, left, top, width, height, digits, covered);
        }

        /** Task 0225 (c): the same area, with the characters of the value it covers (in memory only). */
        public RedactionTarget covering(CoveredCharacters characters) {
            return new RedactionTarget(pageNumber, left, top, width, height, kept, characters);
        }

        public boolean intersects(RedactionTarget other) {
            return pageNumber == other.pageNumber && left < other.left + other.width && other.left < left + width
                    && top < other.top + other.height && other.top < top + height;
        }

        /** The area that is solid in every case: all of it, or the part before the kept digits. */
        public RedactionTarget solidPart() {
            return kept == null ? this
                    : new RedactionTarget(pageNumber, left, top, width * (1 - kept.share()), height);
        }

        /** The area the kept digits are drawn in (the end of the cover); only with {@code kept}. */
        public RedactionTarget keptPart() {
            double start = left + width * (1 - kept.share());
            return new RedactionTarget(pageNumber, start, top, Math.min(width * kept.share(), 1.0 - start), height);
        }
    }

    /**
     * Task 0062, style "keep the last 4": the four digits, read from the original for one redaction and held in memory
     * only. Never saved or logged: {@link #toString()} shows none of them, and equality is by identity.
     */
    final class KeptDigits {
        private final String digits;
        private final double share;

        /** @param share the part of the cover the digits take, at its end (more than 0, at most a half) */
        public KeptDigits(String digits, double share) {
            if (digits == null || !digits.matches("[0-9]{4}")) {
                throw new IllegalArgumentException("Exactly four digits are kept");
            }
            if (!(share > 0.0 && share <= 0.5)) {
                throw new IllegalArgumentException("The kept part is at most half of the cover");
            }
            this.digits = digits;
            this.share = share;
        }

        /** For drawing them on the cover, nothing else. */
        public String digitsToDraw() {
            return digits;
        }

        /** Task 0083: the second check found exactly the digits that are kept on purpose. */
        public boolean are(String found) {
            return digits.equals(found);
        }

        public double share() {
            return share;
        }

        @Override
        public String toString() {
            return "KeptDigits[****]";
        }
    }

    /**
     * Task 0225 (c, design chat 5 Dec 12:20): the characters of the value a cover removes, read from the original for
     * one redaction and held in memory only, so the final check can tell whether a vision item on that cover is that
     * value. Never saved or logged: {@link #toString()} shows none of them, and equality is by identity.
     */
    final class CoveredCharacters {
        private final String characters;
        private final com.securedoc.platform.domain.finding.EntityType kind;

        public CoveredCharacters(String characters) {
            this(characters, null);
        }

        /** Task 0242: with the kind of the finding the cover removes (null: not known). */
        public CoveredCharacters(String characters, com.securedoc.platform.domain.finding.EntityType kind) {
            this(characters, kind, java.util.List.of());
        }

        /**
         * Task 0323: with the known lines of the confirmed machine-readable zone the value stands in
         * ({@code MrzZone.knownLines}; empty: none, or the zone check is off).
         */
        public CoveredCharacters(String characters, com.securedoc.platform.domain.finding.EntityType kind,
                                 java.util.List<String> zoneLines) {
            this.characters = characters == null ? "" : characters;
            this.kind = kind;
            this.zoneLines = zoneLines == null ? java.util.List.of() : java.util.List.copyOf(zoneLines);
        }

        private final java.util.List<String> zoneLines;

        /** Task 0323: the known lines of the confirmed zone the covered value stands in; empty: none. */
        public java.util.List<String> zoneLines() {
            return zoneLines;
        }

        /** Task 0242: the kind of the value the cover removes, or null. */
        public com.securedoc.platform.domain.finding.EntityType kind() {
            return kind;
        }

        /** For comparing with what a vision model read, nothing else. */
        public String toCompare() {
            return characters;
        }

        @Override
        public String toString() {
            return "CoveredCharacters[****]";
        }
    }

    /**
     * Result of the redaction operation. Task 0050: {@code signatureRemoved} says the input was digitally signed; the
     * output is not.
     */
    record RedactionOutput(ReplayableContent redactedPdfContent, int pagesRendered, int redactionsApplied,
                           boolean signatureRemoved) {
        /** An input without a digital signature. */
        public RedactionOutput(ReplayableContent redactedPdfContent, int pagesRendered, int redactionsApplied) {
            this(redactedPdfContent, pagesRendered, redactionsApplied, false);
        }

        public RedactionOutput {
            if (redactedPdfContent == null || redactedPdfContent.contentLength() <= 0) {
                throw new IllegalArgumentException("Redacted PDF content must not be empty");
            }
        }
    }
}
