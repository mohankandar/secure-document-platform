package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0224, opt-in: a test set's pages read the standard way and through the reading service (any engine, e.g.
 * docTR), each counted for the set's expected and must-not values found in the page's text. Unlike
 * {@link ReadingServiceComparisonTest}, the readings may differ word for word; this test only measures.
 *
 * <pre>
 *   python reading-service\reading_service.py --engine doctr      (in another window)
 *   set RUN_READING_SERVICE_TESTS=true
 *   set LEXAVAULT_READING_SETS=&lt;pdf folder&gt;=&lt;expected json&gt;;&lt;pdf folder&gt;=&lt;expected json&gt;
 *   rem optional: LEXAVAULT_READING_URL (default http://127.0.0.1:8765), LEXAVAULT_READING_ENGINE (default doctr, task C1)
 *   mvn -o -Pdev-build test -pl securedoc-api -am -Dtest=ReadingEngineValueComparisonTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * It prints counts only ({@code READING_VALUES ...}), never a value or page text. It fails only where a page fell back
 * to the standard reading (that page would compare the standard reading with itself).
 */
@EnabledIfEnvironmentVariable(named = "RUN_READING_SERVICE_TESTS", matches = "true")
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_READING_SETS", matches = ".+")
class ReadingEngineValueComparisonTest {

    @Test
    void theSetsValuesFoundEachWay() throws IOException {
        TesseractOcrProperties properties = new TesseractOcrProperties();
        ReadingServiceProperties reading = new ReadingServiceProperties();
        String url = System.getenv("LEXAVAULT_READING_URL");
        reading.setUrl(url == null || url.isBlank() ? "http://127.0.0.1:8765" : url);
        String engine = System.getenv("LEXAVAULT_READING_ENGINE"); // task C1: the engine the running service has
        reading.setEngine(engine == null || engine.isBlank() ? "doctr" : engine);
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(properties, reading);
        ObjectMapper json = JsonMapper.builderWithJackson2Defaults().build();

        Count standard = new Count();
        Count service = new Count();
        int pages = 0;
        int onlyStandard = 0;
        int onlyService = 0;
        ListAppender<ILoggingEvent> logs = capture();
        try {
            for (String set : System.getenv("LEXAVAULT_READING_SETS").split(";")) {
                String[] parts = set.split("=", 2);
                Path folder = Path.of(parts[0].strip());
                JsonNode documents = json.readTree(Files.readString(Path.of(parts[1].strip()))).get("documents");
                for (JsonNode document : documents) {
                    Path pdf = folder.resolve(document.get("folder").asString()).resolve(document.get("file").asString());
                    try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
                        PDFRenderer renderer = new PDFRenderer(doc);
                        for (int i = 0; i < doc.getNumberOfPages(); i++) {
                            OcrPort.OcrPageInput page = page(renderer, i, properties.getRenderDpi());
                            long t0 = System.nanoTime();
                            String a = norm(adapter.recognize(page).text());
                            long t1 = System.nanoTime();
                            String b = norm(ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(page)).text());
                            long t2 = System.nanoTime();
                            standard.ms += (t1 - t0) / 1_000_000;
                            service.ms += (t2 - t1) / 1_000_000;
                            for (JsonNode value : document.get("expected")) {
                                if (value.get(2).asInt() != i + 1) continue;
                                String v = norm(value.get(1).asString());
                                boolean inA = !v.isEmpty() && a.contains(v);
                                boolean inB = !v.isEmpty() && b.contains(v);
                                standard.expected++;
                                standard.read += inA ? 1 : 0;
                                service.read += inB ? 1 : 0;
                                onlyStandard += inA && !inB ? 1 : 0;
                                onlyService += inB && !inA ? 1 : 0;
                            }
                            JsonNode mustNot = document.get("must_not");
                            if (mustNot != null) {
                                for (JsonNode value : mustNot) {
                                    if (value.get(2).asInt() != i + 1) continue;
                                    String v = norm(value.get(1).asString());
                                    standard.mustNot++;
                                    standard.mustNotRead += !v.isEmpty() && a.contains(v) ? 1 : 0;
                                    service.mustNotRead += !v.isEmpty() && b.contains(v) ? 1 : 0;
                                }
                            }
                            pages++;
                        }
                    }
                }
            }
        } finally {
            release(logs);
        }
        long fallbacks = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(m -> m.startsWith("READING_FALLBACK")).count();
        // Counts only, never what was read.
        System.out.printf(Locale.ROOT, "READING_VALUES pages=%d expected=%d standardRead=%d serviceRead=%d "
                        + "onlyStandard=%d onlyService=%d mustNot=%d standardMustNotRead=%d serviceMustNotRead=%d "
                        + "standardMs=%d serviceMs=%d fallbacks=%d%n", pages, standard.expected, standard.read,
                service.read, onlyStandard, onlyService, standard.mustNot, standard.mustNotRead, service.mustNotRead,
                standard.ms, service.ms, fallbacks);
        assertTrue(pages > 0, "no pages read");
        assertEquals(0, fallbacks, "every page must be read by the service");
    }

    /** Letters and digits only, lower case: a value's characters as they appear in the page's text. */
    static String norm(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^0-9a-z]", "");
    }

    private static final class Count {
        int expected;
        int read;
        int mustNot;
        int mustNotRead;
        long ms;
    }

    private static OcrPort.OcrPageInput page(PDFRenderer renderer, int index, int dpi) throws IOException {
        BufferedImage image = renderer.renderImageWithDPI(index, dpi, ImageType.RGB);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        return new OcrPort.OcrPageInput(index + 1, png.toByteArray(), "image/png", image.getWidth(), image.getHeight());
    }

    private static ListAppender<ILoggingEvent> capture() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(TesseractOcrAdapter.class)).addAppender(appender);
        return appender;
    }

    private static void release(ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(TesseractOcrAdapter.class)).detachAppender(appender);
    }
}
