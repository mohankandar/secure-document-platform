package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOptions;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.application.secondcheck.FinalPatternCheck;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import com.securedoc.platform.infrastructure.redaction.PdfBoxBurnFlatRedactionAdapter;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0218: the reading service's Java side. The client turns contract-1 answers into Tesseract word rows and every
 * other answer into a reason; the OCR adapter uses the service only when the thread's reading is Python, builds the page
 * from its words exactly as from the command's, and reads a page the standard way (logged) when the service does not
 * give a whole reading. The burn check and the final check read standard inside a Python step.
 */
class Task0218ReadingServiceTest {

    private static final String WORDS = """
            {"contract":"1","engine":"stub","engineVersion":"stub 1","mode":"page","width":200,"height":100,"words":[
             {"block":1,"paragraph":1,"line":1,"word":1,"left":10,"top":20,"width":30,"height":12,"confidence":96.5,"text":"SSN"},
             {"block":1,"paragraph":1,"line":1,"word":2,"left":45,"top":20,"width":90,"height":12,"confidence":91.25,"text":"123-45-6789"},
             {"block":2,"paragraph":1,"line":1,"word":1,"left":10,"top":60,"width":40,"height":12,"confidence":88,"text":"Name"}]}""";

    private HttpServer server;
    private final List<String> asked = new CopyOnWriteArrayList<>();

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    // ------------------------------------------------------------------------------------------------ the client

    @Test
    void aContractOneAnswerBecomesTesseractWordRows() throws Exception {
        ReadingServiceClient.Reading reading = client(serve(q -> answer(200, WORDS))).read(png(), "image/png", 200, 100,
                "eng", 3, false);
        assertEquals(List.of(ReadingServiceClient.TSV_HEADER,
                "5\t1\t1\t1\t1\t1\t10\t20\t30\t12\t96.5\tSSN",
                "5\t1\t1\t1\t1\t2\t45\t20\t90\t12\t91.25\t123-45-6789",
                "5\t1\t2\t1\t1\t1\t10\t60\t40\t12\t88.0\tName"), reading.tsv());
        assertEquals(List.of("mode=page&language=eng&psm=3"), asked);
        assertEquals("stub", reading.engine());
        assertEquals(3, reading.words());
    }

    @Test
    void everyAnswerThatIsNotAWholeReadingIsAReason() throws Exception {
        assertEquals("HTTP_503_BUSY", reason(answer(503, "{\"contract\":\"1\",\"error\":\"BUSY\"}")));
        assertEquals("HTTP_500", reason(answer(500, "{\"error\":\"SSN 123-45-6789\"}")), "a code that is not a code is dropped");
        assertEquals("HTTP_404", reason(answer(404, "not json")));
        assertEquals("BAD_ANSWER", reason(answer(200, "not json")));
        assertEquals("BAD_ANSWER", reason(answer(200, "[]")));
        assertEquals("OTHER_CONTRACT", reason(answer(200, WORDS.replace("\"contract\":\"1\"", "\"contract\":\"2\""))));
        assertEquals("OTHER_IMAGE_SIZE", reason(answer(200, WORDS.replace("\"width\":200", "\"width\":201"))));
        assertEquals("BAD_ANSWER", reason(answer(200, WORDS.replace("\"left\":10,\"top\":20", "\"left\":-1,\"top\":20"))));
        assertEquals("BAD_ANSWER", reason(answer(200, WORDS.replace("\"confidence\":88", "\"confidence\":\"88\""))));
        assertEquals("BAD_ANSWER", reason(answer(200, WORDS.replace("\"confidence\":88", "\"confidence\":101"))));
        assertEquals("BAD_ANSWER", reason(answer(200, WORDS.replace("\"text\":\"Name\"", "\"text\":7"))));
        assertEquals("BAD_ANSWER", reason(answer(200, WORDS.replace("\"words\":[", "\"words\":{\"x\":[").replace("]}", "]}}"))));
    }

    @Test
    void notConfiguredNotListeningAndTooSlowAreReasons() throws Exception {
        assertEquals("NOT_CONFIGURED", reasonOf(new ReadingServiceClient("", Duration.ofSeconds(1), Duration.ofSeconds(1))));
        int closed;
        try (ServerSocket socket = new ServerSocket(0)) {
            closed = socket.getLocalPort();
        }
        assertEquals("CONNECT_FAILED", reasonOf(new ReadingServiceClient("http://127.0.0.1:" + closed,
                Duration.ofSeconds(1), Duration.ofSeconds(1))));
        // Task 0235 (5): the exception's class comes with it (a refused connect), never its message.
        ReadingServiceClient refused = new ReadingServiceClient("http://127.0.0.1:" + closed, Duration.ofSeconds(1),
                Duration.ofSeconds(1));
        String cause = assertThrows(ReadingServiceClient.Unavailable.class,
                () -> refused.read(png(), "image/png", 200, 100, "eng", 3, false)).causeName();
        assertTrue(cause.startsWith("ConnectException"), cause);
        String url = serve(q -> {
            sleep(3000);
            return answer(200, WORDS);
        });
        assertEquals("TIMEOUT", reasonOf(new ReadingServiceClient(url, Duration.ofSeconds(1), Duration.ofMillis(500))));
    }

    @Test
    void aTabOrLineBreakInAWordCannotBreakItsRow() throws Exception {
        List<String> tsv = client(serve(q -> answer(200, WORDS.replace("\"text\":\"Name\"", "\"text\":\"Na\\tm\\ne\""))))
                .read(png(), "image/png", 200, 100, "eng", 3, false).tsv();
        assertEquals("5\t1\t2\t1\t1\t1\t10\t60\t40\t12\t88.0\tNa m e", tsv.get(3));
    }

    // ------------------------------------------------------------------------------------------------ the adapter

    @Test
    void underPythonThePageIsBuiltFromTheServicesWordsExactlyAsFromTheCommands() throws Exception {
        TesseractOcrAdapter adapter = adapter(serve(q -> answer(200, WORDS)));
        OcrPort.OcrPageOutput byService = ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(page(7)));
        OcrPort.OcrPageOutput sameRows = adapter.parseTsv(client(serve(q -> answer(200, WORDS)))
                .read(png(), "image/png", 200, 100, "eng", 3, false).tsv(), 200, 100);
        assertEquals("SSN 123-45-6789\nName", byService.text());
        assertEquals(sameRows.readBy(ReadingEngine.PYTHON), byService, "the same rows, credited to the reading service");
        assertEquals(ReadingEngine.PYTHON, byService.reader());
        assertEquals(ReadingEngine.STANDARD, sameRows.reader());
        assertEquals(3, byService.spans().size());
    }

    @Test
    void underStandardTheServiceIsNeverAsked() throws Exception {
        TesseractOcrAdapter adapter = adapter(serve(q -> answer(200, WORDS)));
        // The command is not installed here, so the standard reading fails: that is how the test sees it was used.
        OcrProcessingException standard = assertThrows(OcrProcessingException.class, () -> adapter.recognize(page(1)));
        assertEquals(TechnicalFailureCode.OCR_UNAVAILABLE, standard.failureCode());
        assertTrue(asked.isEmpty(), "asked: " + asked);
    }

    @Test
    void aPageTheServiceDoesNotReadIsNotRead_andLogged() throws Exception {
        // Task 0270 (owner 7 Dec 07:13): no longer read the standard way instead.
        TesseractOcrAdapter adapter = adapter(serve(q -> answer(503, "{\"contract\":\"1\",\"error\":\"BUSY\"}")));
        ListAppender<ILoggingEvent> logs = capture();
        try {
            OcrProcessingException notRead = assertThrows(OcrProcessingException.class,
                    () -> ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(page(7))));
            assertEquals(TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, notRead.failureCode(), "the command was not used");
        } finally {
            release(logs);
        }
        assertTrue(messages(logs).contains("READING_NOT_READ page=7 reason=HTTP_503_BUSY cause=- reading=NONE"), messages(logs).toString());
    }

    /**
     * Task 0264 with task 0270 (merge of round 10): under the Python reading nothing falls back any more. A page the service
     * does not read is not read, so the field check is never told of a fallback and no fallback is counted; a page the
     * service reads is counted as read by it.
     */
    @Test
    void aPageTheServiceDoesNotReadIsNeitherToldNorCountedAsAFallback() throws Exception {
        TesseractOcrAdapter busy = adapter(serve(q -> answer(503, "{\"contract\":\"1\",\"error\":\"BUSY\"}")));
        java.util.concurrent.atomic.AtomicReference<ReadingScope.Tally> tally = new java.util.concurrent.atomic.AtomicReference<>();
        ListAppender<ILoggingEvent> logs = capture();
        try {
            ReadingScope.Tracked<Boolean> told = ReadingScope.tracked(ReadingEngine.PYTHON, () -> ReadingScope.counting(
                    ReadingEngine.PYTHON, () -> {
                        OcrProcessingException notRead = assertThrows(OcrProcessingException.class, () -> busy.recognize(page(4)));
                        assertEquals(TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, notRead.failureCode());
                        return true;
                    }, tally::set));
            assertFalse(told.fellBack(), "nothing was read the standard way");
        } finally {
            release(logs);
        }
        assertEquals(new ReadingScope.Tally(0, 0, 0), tally.get(), "no page read, none fell back");
        TesseractOcrAdapter reads = adapter(serve(q -> answer(200, WORDS)));
        ReadingScope.Tracked<Boolean> read = ReadingScope.tracked(ReadingEngine.PYTHON, () -> ReadingScope.counting(
                ReadingEngine.PYTHON, () -> { reads.recognize(page(7)); return true; }, tally::set));
        assertFalse(read.fellBack());
        assertEquals(new ReadingScope.Tally(1, 0, 0), tally.get());
    }

    @Test
    void pythonWithNoServiceSetUpIsNotRead_andLogged() {
        // Task 0270 (owner 7 Dec 07:13): no longer read the standard way instead (and the app does not start so).
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(properties(), new ReadingServiceProperties());
        ListAppender<ILoggingEvent> logs = capture();
        try {
            assertThrows(OcrProcessingException.class,
                    () -> ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(page(2))));
        } finally {
            release(logs);
        }
        assertTrue(messages(logs).contains("READING_NOT_READ page=2 reason=NOT_CONFIGURED cause=- reading=NONE"));
    }

    @Test
    void theSparseReadingComesFromTheServiceToo_andIfItFailsThePageIsNotRead() throws Exception {
        String sparseWord = WORDS.replace("\"mode\":\"page\"", "\"mode\":\"sparse\"");
        TesseractOcrAdapter adapter = adapter(serve(q -> answer(200, q.contains("mode=sparse") ? sparseWord : WORDS)));
        OcrPort.OcrPageOutput both = ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognizeWithSparseText(page(1)));
        // M1 batch 3: the page reading asks for turned text too (securedoc.reading.python.turned-text, default on);
        // the sparse reading never does.
        assertEquals(List.of("mode=page&language=eng&psm=3&turned=on", "mode=sparse&language=eng&psm=11"), asked);
        assertEquals("SSN 123-45-6789\nName", both.text(), "the sparse words stand where the first reading has words");

        asked.clear();
        TesseractOcrAdapter half = adapter(serve(q -> q.contains("mode=sparse") ? answer(504, "{\"error\":\"ENGINE_TIMEOUT\"}")
                : answer(200, WORDS)));
        OcrProcessingException notRead = assertThrows(OcrProcessingException.class,
                () -> ReadingScope.using(ReadingEngine.PYTHON, () -> half.recognizeWithSparseText(page(1))));
        // Task 0270 (owner 7 Dec 07:13): the page is not read at all; never half by the service, half by the command.
        assertEquals(TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, notRead.failureCode());
        assertEquals(2, asked.size());
    }

    // ------------------------------------------------------------------------------------------------ the safety net

    @Test
    void theBurnReadsStandardInsideAPythonStep() throws Exception {
        List<ReadingEngine> seen = new ArrayList<>();
        OcrPort recording = input -> {
            seen.add(ReadingScope.current());
            return new OcrPort.OcrPageOutput("", List.of(), 0.9);
        };
        PdfBoxBurnFlatRedactionAdapter burn = new PdfBoxBurnFlatRedactionAdapter(recording);
        ReadingScope.using(ReadingEngine.PYTHON, () -> {
            try {
                return burn.redact(new ByteArrayInputStream(onePagePdf()), List.of(RedactionTarget.of(1, 0.1, 0.1, 0.2, 0.05)),
                        RedactionOptions.SEARCHABLE);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertFalse(seen.isEmpty(), "the burn read the page");
        assertTrue(seen.stream().allMatch(e -> e == ReadingEngine.STANDARD), seen.toString());
    }

    @Test
    void theFinalChecksReReadIsStandardInsideAPythonStep() {
        List<ReadingEngine> seen = new ArrayList<>();
        PageText picture = new PageText(1, 612, 792, "", List.of(), TextExtractionPort.ExtractionSource.OCR, 0.9);
        TextExtractionPort reading = new TextExtractionPort() {
            @Override
            public TextExtractionOutput extract(InputStream content, String mimeType) {
                return new TextExtractionOutput(List.of(picture), 0, false);
            }

            @Override
            public TextExtractionOutput extractByOcr(InputStream content, String mimeType, Set<Integer> pages) {
                seen.add(ReadingScope.current());
                return new TextExtractionOutput(List.of(picture), 0, false);
            }
        };
        TenantId tenant = TenantId.generate();
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        ReadingScope.using(ReadingEngine.PYTHON, () -> new FinalPatternCheck(reading, new LocalRuleBasedDetectionAdapter())
                .run(tenant, DocumentId.generate(), policy, InputStream::nullInputStream, List.of(), List.of(), List.of(),
                        Set.of(), List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null));
        assertEquals(List.of(ReadingEngine.STANDARD), seen);
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private record Answer(int status, String body) {
    }

    private static Answer answer(int status, String body) {
        return new Answer(status, body);
    }

    private String serve(Function<String, Answer> answers) throws IOException {
        if (server != null) server.stop(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.createContext("/v1/read", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String query = exchange.getRequestURI().getRawQuery();
            asked.add(query);
            Answer a = answers.apply(query);
            byte[] body = a.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(a.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static ReadingServiceClient client(String url) {
        return new ReadingServiceClient(url, Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    private String reason(Answer answer) throws Exception {
        return reasonOf(client(serve(q -> answer)));
    }

    private static String reasonOf(ReadingServiceClient client) {
        return assertThrows(ReadingServiceClient.Unavailable.class,
                () -> client.read(png(), "image/png", 200, 100, "eng", 3, false)).reason();
    }

    private static TesseractOcrProperties properties() {
        TesseractOcrProperties properties = new TesseractOcrProperties();
        properties.setExecutable("definitely-not-installed-ocr-" + System.nanoTime());
        return properties;
    }

    private static TesseractOcrAdapter adapter(String url) {
        ReadingServiceProperties reading = new ReadingServiceProperties();
        reading.setUrl(url);
        reading.setEngine("stub"); // task C1: the stub service names its engine "stub"
        return new TesseractOcrAdapter(properties(), reading);
    }

    /** Not a picture the adapter can open, so it is read as given (no straightening or turn). */
    private static byte[] png() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4};
    }

    private static OcrPort.OcrPageInput page(int number) {
        return new OcrPort.OcrPageInput(number, png(), "image/png", 200, 100);
    }

    private static byte[] onePagePdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(72, 700);
                cs.showText("Reference 4410");
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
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

    private static List<String> messages(ListAppender<ILoggingEvent> logs) {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }
}
