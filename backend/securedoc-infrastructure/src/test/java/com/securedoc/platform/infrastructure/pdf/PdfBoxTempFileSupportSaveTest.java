package com.securedoc.platform.infrastructure.pdf;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0155: a PDF is saved into its pre-created work file through a stream, so PDFBox has nothing to warn about. */
class PdfBoxTempFileSupportSaveTest {

    @TempDir
    Path temp;

    @AfterEach
    void forget() {
        WorkFolder.reset();
    }

    @Test
    void savesIntoThePreCreatedFileWithoutTheOverwriteWarning() throws Exception {
        WorkFolder.configure(temp.resolve("work"), "node");
        Logger pdfbox = (Logger) LoggerFactory.getLogger(PDDocument.class);
        ListAppender<ILoggingEvent> warnings = new ListAppender<>();
        warnings.start();
        pdfbox.addAppender(warnings);
        try {
            Path output = PdfBoxTempFileSupport.newOutputPath("lexavault-test-output-");
            assertTrue(Files.exists(output), "the safe empty file is made first");
            String rightsBefore = rights(output);
            try (PDDocument document = new PDDocument()) {
                document.addPage(new PDPage());
                document.addPage(new PDPage());
                PdfBoxTempFileSupport.saveInto(document, output);
            }

            assertEquals(WorkFolder.current(), output.getParent(), "the same file in the work folder");
            assertEquals(rightsBefore, rights(output), "the file keeps its owner-only rights");
            try (PDDocument saved = Loader.loadPDF(output.toFile())) {
                assertEquals(2, saved.getNumberOfPages());
            }
            assertTrue(warnings.list.isEmpty(), "PDFBox warned: " + warnings.list);
        } finally {
            pdfbox.detachAppender(warnings);
        }
    }

    @Test
    void aSecondSaveReplacesTheWholeFile() throws Exception {
        WorkFolder.configure(temp.resolve("work"), "node");
        Path output = PdfBoxTempFileSupport.newOutputPath("lexavault-test-output-");
        Files.write(output, new byte[200_000]);
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            PdfBoxTempFileSupport.saveInto(document, output);
        }
        assertTrue(Files.size(output) < 200_000, "nothing of the earlier content is left at the end");
        try (PDDocument saved = Loader.loadPDF(output.toFile())) {
            assertEquals(1, saved.getNumberOfPages());
        }
    }

    private static String rights(Path file) throws Exception {
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return PosixFilePermissions.toString(Files.getPosixFilePermissions(file));
        }
        return String.valueOf(Files.getFileAttributeView(file, java.nio.file.attribute.AclFileAttributeView.class)
                .getAcl());
    }
}
