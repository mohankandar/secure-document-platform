package com.securedoc.platform.application.port.out;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0375 (audit G1, whole-ID-barcode protection): where the two-dimensional barcodes (PDF417, QR, Data Matrix,
 * Aztec) stand on a document's ID pages, so detection covers each one whole. Places only: a barcode's content is never
 * decoded for its text, returned, kept or logged. One-dimensional formats are not looked for: on a page image they are
 * read out of plain text (the 0375 proof of concept).
 */
public interface IdBarcodePort {

    /**
     * The barcodes of {@code pages} (1-based) of the PDF; a page with none maps to an empty list. Throws when a page
     * cannot be looked at, so the caller holds it rather than passing it.
     */
    Map<Integer, List<Region>> regions(InputStream pdf, Set<Integer> pages) throws IOException;

    /**
     * One barcode. Coordinates are page fractions with a top-left origin (as {@link TextExtractionPort.TextSpan}'s), the
     * symbol's quiet zone included.
     *
     * @param format the barcode format's name (PDF417, QR_CODE, ...)
     * @param whole  the whole symbol was placed (both edges of a PDF417 found); false: only part of it was, so the box
     *               may not hold all of it and a person must look
     */
    record Region(String format, boolean whole, double left, double top, double width, double height) {
        public Region {
            if (!(width > 0) || !(height > 0)) throw new IllegalArgumentException("A barcode region needs an area");
        }
    }
}
