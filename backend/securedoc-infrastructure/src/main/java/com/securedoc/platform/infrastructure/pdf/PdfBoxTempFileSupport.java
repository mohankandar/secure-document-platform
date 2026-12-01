package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Shared bounded-memory PDFBox staging helpers for large PDF processing. PDFBox needs a plain file: the copy and the
 * scratch files go to the {@link WorkFolder} (task 0144), live only while the step runs, and are swept after a crash.
 */
public final class PdfBoxTempFileSupport {
    private PdfBoxTempFileSupport() {}

    public static StagedPdf stage(InputStream content, String prefix) throws IOException {
        if (content == null) {
            throw new IllegalArgumentException("PDF content is required");
        }
        Path path = WorkFolder.newFile(safePrefix(prefix), ".pdf");
        boolean success = false;
        try {
            Files.copy(content, path, StandardCopyOption.REPLACE_EXISTING);
            PDDocument document = Loader.loadPDF(path.toFile(), WorkFolder.pdfScratch());
            success = true;
            return new StagedPdf(path, document);
        } finally {
            if (!success) {
                // Task 0023 B9: never mask the load failure; a failed delete is logged with a temp id.
                TempFileCleanup.deleteQuietly(path, "PDF_STAGE");
            }
        }
    }

    public static PDDocument newDiskBackedDocument() {
        return new PDDocument(WorkFolder.pdfScratch());
    }

    public static Path newOutputPath(String prefix) throws IOException {
        return WorkFolder.newFile(safePrefix(prefix), ".pdf");
    }

    /**
     * Saves the document into a file from {@link #newOutputPath} (task 0155). The file already exists: it was made
     * empty, with a unique name and owner-only rights, and it stays that file. Writing through a stream keeps it, and
     * PDFBox's {@code save(File)} would warn about "overwriting the existing file" for every document.
     */
    public static void saveInto(PDDocument document, Path output) throws IOException {
        try (OutputStream out = new BufferedOutputStream(
                Files.newOutputStream(output, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))) {
            document.save(out);
        }
    }

    private static String safePrefix(String prefix) {
        String value = prefix == null ? "lexavault-pdf-" : prefix.replaceAll("[^A-Za-z0-9._-]", "-");
        while (value.length() < 3) value += "-";
        return value;
    }

    public static final class StagedPdf implements AutoCloseable {
        private final Path path;
        private final PDDocument document;

        private StagedPdf(Path path, PDDocument document) {
            this.path = path;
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
            IOException failure = null;
            try {
                document.close();
            } catch (IOException e) {
                failure = e;
            } finally {
                TempFileCleanup.deleteQuietly(path, "PDF_STAGE");
            }
            if (failure != null) throw failure;
        }

        /** Test seam: the staged copy's location. */
        Path path() {
            return path;
        }
    }
}
