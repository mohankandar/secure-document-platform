package com.securedoc.platform.api.config;

import com.documentplatform.monitoring.MonitoringCode;
import com.securedoc.platform.api.monitoring.ReadingServiceCheck;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task C1 (design chat 11 Dec 19:48, R4/R6): the reading service must run the engine every proof ran with
 * ({@code securedoc.reading.python.engine}, doctr by default). A page answered by another engine is not read, the
 * service counts as down for IT and the outage wait, and a service already up with another engine stops the start.
 */
class TaskC1ReadingEngineCheckTest {

    private static final String WORDS = """
            {"contract":"1","engine":"%s","engineVersion":"1","mode":"page","width":200,"height":100,"words":[
             {"block":1,"paragraph":1,"line":1,"word":1,"left":10,"top":20,"width":30,"height":12,"confidence":96.5,"text":"Name"}]}""";

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        server = null;
    }

    @Test
    void theDefaultEngineIsDoctr() {
        assertEquals("doctr", new ReadingServiceProperties().getEngine());
    }

    @Test
    void anEngineIsTheSameByNameOrByNameAndItsHelpers() {
        assertTrue(ReadingServiceClient.sameEngine("doctr", "doctr"));
        assertTrue(ReadingServiceClient.sameEngine("doctr", "doctr+tesseract-sparse"), "what --engine doctr answers");
        assertTrue(ReadingServiceClient.sameEngine("tesseract-passthrough", "tesseract-passthrough"));
        assertFalse(ReadingServiceClient.sameEngine("doctr", "tesseract-passthrough"));
        assertFalse(ReadingServiceClient.sameEngine("doctr", "doctrine"), "a longer name is another engine");
        assertFalse(ReadingServiceClient.sameEngine("doctr", "DOCTR"));
        assertFalse(ReadingServiceClient.sameEngine("doctr", ""));
        assertFalse(ReadingServiceClient.sameEngine("doctr", null));
        assertFalse(ReadingServiceClient.sameEngine("", "doctr"));
    }

    @Test
    void aPageAnsweredByAnotherEngineIsNotRead() throws Exception {
        String url = serve("tesseract-passthrough");
        ReadingServiceClient client = new ReadingServiceClient(url, Duration.ofSeconds(2), Duration.ofSeconds(5))
                .expectEngine("doctr");
        assertEquals("OTHER_ENGINE", assertThrows(ReadingServiceClient.Unavailable.class,
                () -> client.read(png(), "image/png", 200, 100, "eng", 3, false)).reason());
    }

    @Test
    void aPageAnsweredByTheExpectedEngineIsRead() throws Exception {
        String url = serve("doctr+tesseract-sparse");
        ReadingServiceClient.Reading reading = new ReadingServiceClient(url, Duration.ofSeconds(2), Duration.ofSeconds(5))
                .expectEngine("doctr").read(png(), "image/png", 200, 100, "eng", 3, false);
        assertEquals(1, reading.words());
        assertEquals("doctr+tesseract-sparse", reading.engine());
    }

    @Test
    void anEmptyEngineSettingIsRefused() {
        ReadingServiceClient client = new ReadingServiceClient("http://127.0.0.1:1", Duration.ofSeconds(1),
                Duration.ofSeconds(1));
        assertThrows(IllegalStateException.class, () -> client.expectEngine(" "));
        assertThrows(IllegalStateException.class,
                () -> com.securedoc.platform.api.config.roles.ReadersConfig.readingServiceEngine("http://127.0.0.1:1", " ", null));
    }

    @Test
    void theHealthCheckCountsAnotherEngineAsDown() throws Exception {
        String url = serve("tesseract-passthrough");
        assertEquals(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER, new ReadingServiceCheck(url, "doctr").check().code());
        assertEquals(MonitoringCode.MON_WORKING, new ReadingServiceCheck(url, "tesseract-passthrough").check().code());
        assertEquals(MonitoringCode.MON_WORKING, new ReadingServiceCheck(url).check().code(), "no engine: not checked");
        assertEquals("tesseract-passthrough", new ReadingServiceCheck(url).answeredEngine());
    }

    @Test
    void theStartStopsOnlyWhenTheServiceIsUpWithAnotherEngine() throws Exception {
        assertEquals("doctr", com.securedoc.platform.api.config.roles.ReadersConfig.readingServiceEngine("http://127.0.0.1:1", "doctr", null),
                "not answering yet: the app starts it, and every page is checked");
        assertEquals("doctr", com.securedoc.platform.api.config.roles.ReadersConfig.readingServiceEngine("http://127.0.0.1:1", " doctr ",
                "doctr+tesseract-sparse"));
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> com.securedoc.platform.api.config.roles.ReadersConfig.readingServiceEngine("http://127.0.0.1:1", "doctr", "tesseract-passthrough"));
        assertTrue(refused.getMessage().contains("--engine doctr"), refused.getMessage());
        assertNull(new ReadingServiceCheck("http://127.0.0.1:1").answeredEngine(), "nothing listening: none yet");
    }

    /** A reading service whose health and page answers both name {@code engine}. */
    private String serve(String engine) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/health", exchange -> {
            byte[] body = ("{\"status\":\"ok\",\"contract\":\"1\",\"engine\":\"" + engine + "\",\"engineVersion\":\"1\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/v1/read", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = WORDS.formatted(engine).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static byte[] png() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4};
    }
}
