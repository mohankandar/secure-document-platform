package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Task 0064: a page of a PDF as the image the vision model sees. In memory only. */
public interface PageImagePort {

    /** @param longSidePixels the image's longer side */
    PageImage render(InputStream pdf, int page, int longSidePixels) throws IOException;

    /**
     * Task 0092: the machine-readable lines of checks on the page, found by their shape. Places only: nothing is read. None
     * where this is not supported.
     */
    default List<CheckLine> checkLines(InputStream pdf, int page) throws IOException {
        return List.of();
    }

    record CheckLine(BoundingBox routing, BoundingBox account) { }

    /**
     * Task 0379 (stopgap for ADR-001 until 0376): the barcode formats (PDF417, QR, ...) that still decode to text on the
     * page, one entry per code. Formats only: the decoded text is never returned, kept or logged. Empty where nothing
     * decodes; an adapter that cannot look throws, so the caller holds the page rather than passing it.
     */
    default List<String> decodingBarcodes(InputStream pdf, int page) throws IOException {
        throw new IOException("Barcodes are not read by this adapter");
    }

    /**
     * @param turn task 0164: how the image was turned upright before the model sees it (null: not turned); the
     *             model's boxes are on the turned image and {@link #onPage} puts them back on the page
     */
    record PageImage(byte[] png, int width, int height, PageTurn turn) {

        public PageImage(byte[] png, int width, int height) {
            this(png, width, height, null);
        }

        /** A box on this image as a box on the page. */
        public BoundingBox onPage(BoundingBox onImage) {
            return turn == null ? onImage : turn.toPage(onImage);
        }

        /** No content. */
        @Override
        public String toString() {
            return "PageImage[" + width + "x" + height + "]";
        }
    }
}
