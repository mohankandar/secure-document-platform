package com.securedoc.platform.application.port.out;

import java.util.List;

/**
 * Provider-neutral OCR boundary for one rendered page image.
 * OCR is responsible only for recognizing text and page geometry; it does not
 * classify sensitive content and it never performs redaction.
 */
public interface OcrPort {

    OcrPageOutput recognize(OcrPageInput input);

    /**
     * Task 0177: as {@link #recognize}, plus the words a second, sparse-text reading finds where the first found none.
     * For pages with a picture (an ID card): a page-layout reading may leave out a column of small field codes and
     * labels ("3 DOB", "4d DLN") beside the photo. The page confidence stays the first reading's. A provider without a
     * second reading returns {@link #recognize}.
     */
    default OcrPageOutput recognizeWithSparseText(OcrPageInput input) {
        return recognize(input);
    }

    /**
     * One reading of a small image (part of a page) as a single block of text, as it lies: not straightened and not
     * turned, so text set at a slant is read only as far as a straight reading reads it. A provider without such a
     * reading throws: its page reading may straighten or turn the image, and so "read" slanted text a straight reading
     * misses; a reading that fails counts as unread, and the slanted text goes to a person.
     */
    default OcrPageOutput readBlock(OcrPageInput input) {
        throw new UnsupportedOperationException("no block reading as the image lies");
    }

    record OcrPageInput(
            int pageNumber,
            byte[] imageBytes,
            String imageMimeType,
            int pixelWidth,
            int pixelHeight
    ) {
        public OcrPageInput {
            if (pageNumber < 1) {
                throw new IllegalArgumentException("Page number must be >= 1");
            }
            if (imageBytes == null || imageBytes.length == 0) {
                throw new IllegalArgumentException("OCR image bytes must not be empty");
            }
            if (imageMimeType == null || imageMimeType.isBlank()) {
                throw new IllegalArgumentException("OCR image MIME type is required");
            }
            if (pixelWidth <= 0 || pixelHeight <= 0) {
                throw new IllegalArgumentException("OCR image dimensions must be positive");
            }
            imageBytes = imageBytes.clone();
        }

        @Override
        public byte[] imageBytes() {
            return imageBytes.clone();
        }
    }

    record OcrPageOutput(
            String text,
            List<OcrTextSpan> spans,
            double confidence,
            /* The reader that read the words: the standard reader, or the reading service. */
            com.securedoc.platform.application.reading.ReadingEngine reader
    ) {
        public OcrPageOutput {
            if (reader == null) {
                reader = com.securedoc.platform.application.reading.ReadingEngine.STANDARD;
            }
            if (text == null) {
                text = "";
            }
            if (spans == null) {
                spans = List.of();
            } else {
                spans = List.copyOf(spans);
            }
            if (Double.isNaN(confidence) || confidence < 0.0 || confidence > 1.0) {
                throw new IllegalArgumentException("OCR confidence must be between 0.0 and 1.0");
            }
        }

        /** A reading by the standard reader. */
        public OcrPageOutput(String text, List<OcrTextSpan> spans, double confidence) {
            this(text, spans, confidence, null);
        }

        /** The same reading, credited to {@code by}. */
        public OcrPageOutput readBy(com.securedoc.platform.application.reading.ReadingEngine by) {
            return new OcrPageOutput(text, spans, confidence, by);
        }

        /** No OCR text: it holds the values being redacted (task 0015). */
        @Override
        public String toString() {
            return "OcrPageOutput[characters=" + text.length() + ", spans=" + spans.size()
                    + ", confidence=" + confidence + "]";
        }
    }

    record OcrTextSpan(
            int startOffset,
            int endOffset,
            double left,
            double top,
            double width,
            double height,
            double confidence
    ) {
        public OcrTextSpan {
            if (startOffset < 0 || endOffset < startOffset) {
                throw new IllegalArgumentException("Invalid OCR span offsets");
            }
            if (Double.isNaN(confidence) || confidence < 0.0 || confidence > 1.0) {
                throw new IllegalArgumentException("OCR span confidence must be between 0.0 and 1.0");
            }
        }
    }
}
