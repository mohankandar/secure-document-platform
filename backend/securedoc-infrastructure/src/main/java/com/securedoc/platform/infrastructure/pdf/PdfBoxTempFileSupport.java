package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;

/**
 * Shared bounded-memory PDFBox staging helpers for large PDF processing. The staged copy, PDFBox's scratch files and a
 * saved output live in the {@link WorkFolder} (task 0144), encrypted with a key held only in memory
 * ({@link SealedRandomAccess}, {@link SealedWorkFile}); they live only while the step runs and are swept after a crash.
 */
public final class PdfBoxTempFileSupport {
    private PdfBoxTempFileSupport() {}

    public static StagedPdf stage(InputStream content, String prefix) throws IOException {
        if (content == null) {
            throw new IllegalArgumentException("PDF content is required");
        }
        SealedRandomAccess copy = SealedRandomAccess.of(content, safePrefix(prefix));
        boolean success = false;
        try {
            PDDocument document = Loader.loadPDF(copy, WorkFolder.pdfScratch());
            success = true;
            return new StagedPdf(copy, document);
        } finally {
            // Task 0023 B9: never mask the load failure; the copy is closed (and its file deleted) at once.
            if (!success) copy.close();
        }
    }

    public static PDDocument newDiskBackedDocument() {
        return new PDDocument(WorkFolder.pdfScratch());
    }

    /**
     * Saves the document into a new encrypted work file and returns it as content the caller owns (closing it deletes
     * the file). An empty save is refused, and its file deleted.
     */
    public static SealedReplayableContent save(PDDocument document, String prefix) throws IOException {
        SealedWorkFile file = SealedWorkFile.create(safePrefix(prefix));
        boolean success = false;
        try {
            long written;
            try (CountingOutputStream out = new CountingOutputStream(new BufferedOutputStream(file.openOutput()))) {
                document.save(out);
                written = out.count;
            }
            SealedReplayableContent content = SealedReplayableContent.owned(file, written);
            success = true;
            return content;
        } finally {
            if (!success) file.close();
        }
    }

    private static String safePrefix(String prefix) {
        String value = prefix == null ? "lexavault-pdf-" : prefix.replaceAll("[^A-Za-z0-9._-]", "-");
        while (value.length() < 3) value += "-";
        return value;
    }

    private static final class CountingOutputStream extends java.io.FilterOutputStream {
        private long count;

        CountingOutputStream(OutputStream out) {
            super(out);
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            count += len;
        }
    }

    public static final class StagedPdf implements AutoCloseable {
        private final SealedRandomAccess copy;
        private final PDDocument document;

        private StagedPdf(SealedRandomAccess copy, PDDocument document) {
            this.copy = copy;
            this.document = document;
        }

        public PDDocument document() {
            return document;
        }

        /**
         * Closes the document and deletes the staged copy. Task 0023 B9 (#372): a failed delete no
         * longer fails the document (the work already succeeded); it is logged with a temp id so IT
         * can remove the copy. A failure to close the PDF document itself is still reported.
         */
        @Override
        public void close() throws IOException {
            try {
                document.close();
            } finally {
                copy.close();
            }
        }

        /** Test seam: the staged copy's encrypted file (null while it fits in one page in memory). */
        Path path() {
            return copy.path();
        }
    }
}
