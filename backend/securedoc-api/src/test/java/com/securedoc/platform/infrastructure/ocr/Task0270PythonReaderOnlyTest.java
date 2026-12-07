package com.securedoc.platform.infrastructure.ocr;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.processing.service.ReadingOutage;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0270 (owner 6 Dec 23:43, "Python reader only"): with the switch {@code securedoc.reading.standard-fallback} off
 * (the product's default), a page the Python reading does not read is not read the standard way: it fails as
 * READING_SERVICE_UNAVAILABLE (never retried here), which makes the case wait while the service is down. On, it is read
 * the standard way, as before. The standard reading's own uses (the burn, the final check) are unchanged.
 */
class Task0270PythonReaderOnlyTest {

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @Test
    void fallbackOff_aPageTheServiceDoesNotReadIsNotReadAtAll_andTheCaseWaits() throws Exception {
        TesseractOcrAdapter adapter = adapter(busyService(), false);
        ListAppender<ILoggingEvent> logs = capture();
        OcrProcessingException failure;
        try {
            failure = assertThrows(OcrProcessingException.class,
                    () -> ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(page(7))));
        } finally {
            release(logs);
        }
        // The command is not installed here: had it been used, the failure would be OCR_UNAVAILABLE.
        assertEquals(TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, failure.failureCode(), "no standard reading");
        assertFalse(failure.retryable(), "not retried page by page: the step waits as a whole");
        assertEquals(7, failure.page());
        assertTrue(ReadingOutage.outageKind(failure), "the worker sees it as the reading outage's kind");
        assertTrue(messages(logs).contains("READING_NOT_READ page=7 reason=HTTP_503_BUSY cause=- reading=NONE"),
                messages(logs).toString());
        assertTrue(messages(logs).stream().noneMatch(m -> m.startsWith("READING_FALLBACK")), messages(logs).toString());
    }

    @Test
    void fallbackOff_noServiceSetUp_isNotReadEither() {
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(properties(), new ReadingServiceProperties(), false);
        OcrProcessingException failure = assertThrows(OcrProcessingException.class,
                () -> ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(page(2))));
        assertEquals(TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, failure.failureCode());
    }

    @Test
    void fallbackOn_thePageIsReadTheStandardWay_asBefore() throws Exception {
        TesseractOcrAdapter adapter = adapter(busyService(), true);
        ListAppender<ILoggingEvent> logs = capture();
        try {
            OcrProcessingException standard = assertThrows(OcrProcessingException.class,
                    () -> ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(page(7))));
            assertEquals(TechnicalFailureCode.OCR_UNAVAILABLE, standard.failureCode(), "the command was used");
            assertFalse(ReadingOutage.outageKind(standard));
        } finally {
            release(logs);
        }
        assertTrue(messages(logs).contains("READING_FALLBACK page=7 reason=HTTP_503_BUSY cause=- reading=STANDARD"),
                messages(logs).toString());
    }

    @Test
    void fallbackOff_theStandardReadingsOwnUsesAreUnchanged_theServiceIsNeverAsked() throws Exception {
        TesseractOcrAdapter adapter = adapter(busyService(), false);
        // The burn's check and the final check read standard inside a Python step (ReadingScope.standard).
        OcrProcessingException standard = assertThrows(OcrProcessingException.class,
                () -> ReadingScope.using(ReadingEngine.PYTHON, () -> ReadingScope.standard(() -> adapter.recognize(page(3)))));
        assertEquals(TechnicalFailureCode.OCR_UNAVAILABLE, standard.failureCode(), "the command was used");
        assertTrue(asked.isEmpty(), "asked: " + asked);
    }

    @Test
    void theProductsDefaultIsOff_theTestSeamsKeepTheFallback() throws Exception {
        // Spring's constructor takes the switch (default false in application settings); the two-argument one keeps the
        // fallback for tools and older tests.
        TesseractOcrAdapter seam = new TesseractOcrAdapter(properties(), reading(busyService()));
        OcrProcessingException standard = assertThrows(OcrProcessingException.class,
                () -> ReadingScope.using(ReadingEngine.PYTHON, () -> seam.recognize(page(1))));
        assertEquals(TechnicalFailureCode.OCR_UNAVAILABLE, standard.failureCode());
        var constructor = TesseractOcrAdapter.class.getConstructor(TesseractOcrProperties.class,
                ReadingServiceProperties.class, boolean.class);
        assertTrue(constructor.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class));
        var value = constructor.getParameters()[2].getAnnotation(org.springframework.beans.factory.annotation.Value.class);
        assertEquals("${securedoc.reading.standard-fallback:false}", value.value());
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private String busyService() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/read", exchange -> {
            exchange.getRequestBody().readAllBytes();
            asked.add(exchange.getRequestURI().getRawQuery());
            byte[] body = "{\"contract\":\"1\",\"error\":\"BUSY\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static TesseractOcrProperties properties() {
        TesseractOcrProperties properties = new TesseractOcrProperties();
        properties.setExecutable("definitely-not-installed-ocr-" + System.nanoTime());
        return properties;
    }

    private static ReadingServiceProperties reading(String url) {
        ReadingServiceProperties reading = new ReadingServiceProperties();
        reading.setUrl(url);
        return reading;
    }

    private static TesseractOcrAdapter adapter(String url, boolean standardFallback) {
        return new TesseractOcrAdapter(properties(), reading(url), standardFallback);
    }

    /** Not a picture the adapter can open, so it is read as given (no straightening or turn). */
    private static OcrPort.OcrPageInput page(int number) {
        return new OcrPort.OcrPageInput(number, new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4}, "image/png", 200, 100);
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

    private static List<String> messages(ListAppender<ILoggingEvent> logs) {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }
}
