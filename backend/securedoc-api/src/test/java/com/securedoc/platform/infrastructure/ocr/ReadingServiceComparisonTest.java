package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.application.reading.ReadingEngine;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0218, opt-in: with the reading service running its pass-through engine, every page reads the same both ways,
 * word for word (text, every word's place and confidence, the page confidence), with and without the sparse reading.
 *
 * <pre>
 *   python reading-service\reading_service.py          (in another window)
 *   set RUN_READING_SERVICE_TESTS=true
 *   rem optional: LEXAVAULT_READING_URL (default http://127.0.0.1:8765), LEXAVAULT_READING_PDFS (a folder of PDFs)
 *   mvn -o -Pdev-build test -pl securedoc-api -am -Dtest=ReadingServiceComparisonTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * The pages are the repository's test-data PDFs, plus every PDF under LEXAVAULT_READING_PDFS. A page the service did not
 * read (READING_FALLBACK) fails the test: it would compare the standard reading with itself.
 */
@EnabledIfEnvironmentVariable(named = "RUN_READING_SERVICE_TESTS", matches = "true")
class ReadingServiceComparisonTest {

    @Test
    void everyPageReadsTheSameBothWays() throws IOException {
        TesseractOcrProperties properties = new TesseractOcrProperties();
        ReadingServiceProperties reading = new ReadingServiceProperties();
        String url = System.getenv("LEXAVAULT_READING_URL");
        reading.setUrl(url == null || url.isBlank() ? "http://127.0.0.1:8765" : url);
        reading.setEngine("tesseract-passthrough"); // task C1: this comparison needs the pass-through engine
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(properties, reading);

        List<Path> pdfs = new ArrayList<>(pdfsUnder(repositoryRoot().resolve("test-data")));
        String more = System.getenv("LEXAVAULT_READING_PDFS");
        if (more != null && !more.isBlank()) pdfs.addAll(pdfsUnder(Path.of(more)));
        assertTrue(!pdfs.isEmpty(), "no PDFs to read");

        ListAppender<ILoggingEvent> logs = capture();
        int pages = 0;
        long standardMs = 0, serviceMs = 0;
        List<String> different = new ArrayList<>();
        try {
            for (Path pdf : pdfs) {
                try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
                    PDFRenderer renderer = new PDFRenderer(doc);
                    for (int i = 0; i < doc.getNumberOfPages(); i++) {
                        OcrPort.OcrPageInput page = page(renderer, i, properties.getRenderDpi());
                        for (boolean sparse : new boolean[]{false, true}) {
                            long t0 = System.nanoTime();
                            OcrPort.OcrPageOutput standard = read(adapter, page, sparse);
                            long t1 = System.nanoTime();
                            OcrPort.OcrPageOutput service = ReadingScope.using(ReadingEngine.PYTHON,
                                    () -> read(adapter, page, sparse));
                            long t2 = System.nanoTime();
                            standardMs += (t1 - t0) / 1_000_000;
                            serviceMs += (t2 - t1) / 1_000_000;
                            if (!standard.equals(service)) {
                                different.add(pdf.getFileName() + " p" + (i + 1) + (sparse ? " sparse" : ""));
                            }
                        }
                        pages++;
                    }
                }
            }
        } finally {
            release(logs);
        }
        List<String> fallbacks = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(m -> m.startsWith("READING_FALLBACK")).toList();
        // Page names and counts only, never what was read.
        System.out.printf("READING_COMPARISON pages=%d readings=%d different=%d standardMs=%d serviceMs=%d%n",
                pages, pages * 2, different.size(), standardMs, serviceMs);
        assertEquals(List.of(), fallbacks, "every page must be read by the service");
        assertEquals(List.of(), different);
    }

    private static OcrPort.OcrPageOutput read(TesseractOcrAdapter adapter, OcrPort.OcrPageInput page, boolean sparse) {
        return sparse ? adapter.recognizeWithSparseText(page) : adapter.recognize(page);
    }

    private static OcrPort.OcrPageInput page(PDFRenderer renderer, int index, int dpi) throws IOException {
        BufferedImage image = renderer.renderImageWithDPI(index, dpi, ImageType.RGB);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        return new OcrPort.OcrPageInput(index + 1, png.toByteArray(), "image/png", image.getWidth(), image.getHeight());
    }

    private static List<Path> pdfsUnder(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".pdf")).sorted().toList();
        }
    }

    private static Path repositoryRoot() {
        Path here = Path.of("").toAbsolutePath();
        while (here != null && !Files.isDirectory(here.resolve("test-data"))) here = here.getParent();
        if (here == null) throw new IllegalStateException("repository root not found");
        return here;
    }

    private static ListAppender<ILoggingEvent> capture() {
        Logger logger = (Logger) LoggerFactory.getLogger(TesseractOcrAdapter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void release(ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(TesseractOcrAdapter.class)).detachAppender(appender);
    }
}
