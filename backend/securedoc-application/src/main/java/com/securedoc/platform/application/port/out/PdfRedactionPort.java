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
            CoveredCharacters covered,
            Quad turned
    ) {
        /**
         * Turned covers (T37, design chat 14 Dec 19:27): {@code turned}, when set, is the cover's real shape, a rectangle
         * along a sloping line (four corners in page fractions); the upright box ({@code left .. height}) is then the
         * smallest box around it. Null: the cover is the upright box, as always before.
         */
        public RedactionTarget(int pageNumber, double left, double top, double width, double height, KeptDigits kept,
                               CoveredCharacters covered) {
            this(pageNumber, left, top, width, height, kept, covered, null);
        }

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

        /** Task 0062: the same area, with the last four digits drawn on the cover. Never on a turned cover (T37). */
        public RedactionTarget keeping(KeptDigits digits) {
            if (digits != null && turned != null) throw new IllegalStateException("A turned cover keeps no digits");
            return new RedactionTarget(pageNumber, left, top, width, height, digits, covered, turned);
        }

        /** Task 0225 (c): the same area, with the characters of the value it covers (in memory only). */
        public RedactionTarget covering(CoveredCharacters characters) {
            return new RedactionTarget(pageNumber, left, top, width, height, kept, characters, turned);
        }

        /**
         * T37: the same cover as the turned shape {@code shape}, its upright box the smallest box around the shape (kept
         * inside the page). The covered characters stay; a cover that keeps digits is never turned.
         */
        public RedactionTarget turnedTo(Quad shape) {
            if (kept != null) throw new IllegalStateException("A cover that keeps digits is never turned");
            double l = Math.max(0.0, shape.minX()), t = Math.max(0.0, shape.minY());
            double r = Math.min(1.0, shape.maxX()), b = Math.min(1.0, shape.maxY());
            return new RedactionTarget(pageNumber, l, t, r - l, b - t, null, covered, shape);
        }

        /** T37: whether the cover is a turned shape, not its upright box. */
        public boolean isTurned() {
            return turned != null;
        }

        /** T37: the cover's own area (the turned shape's, or the upright box's), in page fractions squared. */
        public double area() {
            return turned != null ? turned.area() : width * height;
        }

        /**
         * T37: the part of the cover's own area (the turned shape, or the upright box) inside the box. Every "is it
         * under a cover" test uses this, never the upright box around a turned cover, whose corners are not black.
         */
        public double areaWithin(double boxLeft, double boxTop, double boxWidth, double boxHeight) {
            if (turned != null) return turned.areaWithin(boxLeft, boxTop, boxWidth, boxHeight);
            double w = Math.min(left + width, boxLeft + boxWidth) - Math.max(left, boxLeft);
            double h = Math.min(top + height, boxTop + boxHeight) - Math.max(top, boxTop);
            return w <= 0 || h <= 0 ? 0.0 : w * h;
        }

        /** T37: the share of the box's own area that lies under the cover's own area. */
        public double shareOf(double boxLeft, double boxTop, double boxWidth, double boxHeight) {
            double area = boxWidth * boxHeight;
            return area <= 0 ? 0.0 : areaWithin(boxLeft, boxTop, boxWidth, boxHeight) / area;
        }

        public boolean intersects(RedactionTarget other) {
            return pageNumber == other.pageNumber && left < other.left + other.width && other.left < left + width
                    && top < other.top + other.height && other.top < top + height;
        }

        /** The area that is solid in every case: all of it, or the part before the kept digits (a turned cover: all). */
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
     * T37 (turned covers): a convex four-cornered shape in page fractions, corners in order around it. Page fractions
     * scale x and y apart, which keeps a rectangle along a slope a convex quadrilateral and keeps area shares exact.
     */
    record Quad(double x1, double y1, double x2, double y2, double x3, double y3, double x4, double y4) {
        public Quad {
            for (double v : new double[] {x1, y1, x2, y2, x3, y3, x4, y4}) {
                if (!Double.isFinite(v)) throw new IllegalArgumentException("A corner must be a finite number");
            }
        }

        public double[] xs() { return new double[] {x1, x2, x3, x4}; }
        public double[] ys() { return new double[] {y1, y2, y3, y4}; }
        public double minX() { return Math.min(Math.min(x1, x2), Math.min(x3, x4)); }
        public double maxX() { return Math.max(Math.max(x1, x2), Math.max(x3, x4)); }
        public double minY() { return Math.min(Math.min(y1, y2), Math.min(y3, y4)); }
        public double maxY() { return Math.max(Math.max(y1, y2), Math.max(y3, y4)); }

        public double area() {
            return Math.abs(polygonArea(xs(), ys(), 4));
        }

        /** Whether the point lies inside the shape (its edge counts as inside). */
        public boolean contains(double x, double y) {
            double[] xs = xs(), ys = ys();
            int sign = 0;
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) % 4;
                double cross = (xs[j] - xs[i]) * (y - ys[i]) - (ys[j] - ys[i]) * (x - xs[i]);
                if (Math.abs(cross) < 1e-15) continue;
                int s = cross > 0 ? 1 : -1;
                if (sign == 0) sign = s;
                else if (s != sign) return false;
            }
            return true;
        }

        /** The shape's area inside the upright box (the shape clipped to the box, Sutherland-Hodgman). */
        public double areaWithin(double left, double top, double width, double height) {
            if (width <= 0 || height <= 0) return 0.0;
            double[][] poly = {xs(), ys()};
            int n = 4;
            double[] edges = {left, left + width, top, top + height};
            for (int e = 0; e < 4 && n > 0; e++) {
                double[] ox = new double[n * 2 + 2], oy = new double[n * 2 + 2];
                int m = 0;
                for (int i = 0; i < n; i++) {
                    double ax = poly[0][i], ay = poly[1][i];
                    double bx = poly[0][(i + 1) % n], by = poly[1][(i + 1) % n];
                    boolean ain = inside(e, edges[e], ax, ay), bin = inside(e, edges[e], bx, by);
                    if (ain) { ox[m] = ax; oy[m] = ay; m++; }
                    if (ain != bin) {
                        double t = e < 2 ? (edges[e] - ax) / (bx - ax) : (edges[e] - ay) / (by - ay);
                        ox[m] = ax + t * (bx - ax); oy[m] = ay + t * (by - ay); m++;
                    }
                }
                poly = new double[][] {ox, oy};
                n = m;
            }
            return n < 3 ? 0.0 : Math.abs(polygonArea(poly[0], poly[1], n));
        }

        private static boolean inside(int edge, double v, double x, double y) {
            return switch (edge) {
                case 0 -> x >= v;
                case 1 -> x <= v;
                case 2 -> y >= v;
                default -> y <= v;
            };
        }

        private static double polygonArea(double[] xs, double[] ys, int n) {
            double a = 0;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                a += xs[i] * ys[j] - xs[j] * ys[i];
            }
            return a / 2;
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
     * output is not. {@code redactionsApplied} counts the asked covers only (the service holds it to its targets);
     * {@code copiesCovered} counts the covers the burn added over another copy of a covered value still readable on the
     * page, so {@link #coversDrawn()} is what the copy carries.
     */
    record RedactionOutput(ReplayableContent redactedPdfContent, int pagesRendered, int redactionsApplied,
                           boolean signatureRemoved, int copiesCovered) {
        /** An input without a digital signature. */
        public RedactionOutput(ReplayableContent redactedPdfContent, int pagesRendered, int redactionsApplied) {
            this(redactedPdfContent, pagesRendered, redactionsApplied, false);
        }

        /** No copy covered. */
        public RedactionOutput(ReplayableContent redactedPdfContent, int pagesRendered, int redactionsApplied,
                               boolean signatureRemoved) {
            this(redactedPdfContent, pagesRendered, redactionsApplied, signatureRemoved, 0);
        }

        /** Every cover the copy carries: the asked ones and the copies'. */
        public int coversDrawn() {
            return redactionsApplied + copiesCovered;
        }

        public RedactionOutput {
            if (redactedPdfContent == null || redactedPdfContent.contentLength() <= 0) {
                throw new IllegalArgumentException("Redacted PDF content must not be empty");
            }
            if (copiesCovered < 0) throw new IllegalArgumentException("A count of covers is never negative");
        }
    }
}
