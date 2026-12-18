package com.securedoc.platform.infrastructure.pdf;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A saved PDF is kept encrypted in the work folder, read back whole, and deleted when its content is closed. */
class PdfBoxTempFileSupportSaveTest {

    @TempDir
    Path temp;

    @AfterEach
    void forget() {
        WorkFolder.reset();
    }

    @Test
    void savesEncryptedInTheWorkFolderWithoutAWarningAndReadsBackWhole() throws Exception {
        WorkFolder.configure(temp.resolve("work"), "node");
        Logger pdfbox = (Logger) LoggerFactory.getLogger(PDDocument.class);
        ListAppender<ILoggingEvent> warnings = new ListAppender<>();
        warnings.start();
        pdfbox.addAppender(warnings);
        try {
            SealedReplayableContent content;
            try (PDDocument document = new PDDocument()) {
                document.addPage(new PDPage());
                document.addPage(new PDPage());
                content = PdfBoxTempFileSupport.save(document, "lexavault-test-output-");
            }
            Path onDisk = content.file().path();
            assertEquals(WorkFolder.current(), onDisk.getParent(), "in the work folder");
            assertFalse(new String(Files.readAllBytes(onDisk), StandardCharsets.ISO_8859_1).startsWith("%PDF"),
                    "never a plain PDF on disk");
            try (InputStream in = content.openStream();
                 PDDocument saved = Loader.loadPDF(new RandomAccessReadBuffer(in))) {
                assertEquals(2, saved.getNumberOfPages());
            }
            try (InputStream in = content.openStream()) {
                assertEquals(content.contentLength(), in.readAllBytes().length, "the length is the plain length");
            }
            content.close();
            assertFalse(Files.exists(onDisk), "closing deletes it");
            assertTrue(warnings.list.isEmpty(), "PDFBox warned: " + warnings.list);
        } finally {
            pdfbox.detachAppender(warnings);
        }
    }
}
