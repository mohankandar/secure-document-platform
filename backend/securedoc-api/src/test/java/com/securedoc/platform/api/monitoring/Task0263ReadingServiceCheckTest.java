package com.securedoc.platform.api.monitoring;

import com.documentplatform.monitoring.CheckResult;
import com.documentplatform.monitoring.MonitoringCode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0263 (owner 6 Dec 18:13): the reading service's health in the checks (Support status, start-up): working when
 * {@code /v1/health} answers 200 with contract 1, down otherwise; never required at start (the app reads every page the
 * standard way without it).
 */
class Task0263ReadingServiceCheckTest {

    private HttpServer server;

    private String serve(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/health", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        server = null;
    }

    @Test
    void aServiceThatAnswersItsContractIsWorking() throws Exception {
        String url = serve(200, "{\"status\":\"ok\",\"contract\":\"1\"}");
        assertEquals(MonitoringCode.MON_WORKING, new ReadingServiceCheck(url).check().code());
        assertEquals(MonitoringCode.MON_WORKING, new ReadingServiceCheck(url + "/").check().code());
    }

    @Test
    void aServiceNotRunningIsDownAndNeverRequiredAtStart() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        ReadingServiceCheck check = new ReadingServiceCheck("http://127.0.0.1:" + port);
        assertEquals(MonitoringCode.MON_HTTP_UNREACHABLE, check.check().code());
        assertFalse(check.requiredAtStartup());
        assertEquals("service-reading", check.name());
    }

    @Test
    void supportShowsItInPlainBusinessWordsWithoutEngineOrCounts() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        ReadingServiceCheck check = new ReadingServiceCheck("http://127.0.0.1:" + port);
        SupportStatusController.CheckView shown = SupportStatusController.CheckView.of(
                CheckResult.of(check, check.check(), java.time.Instant.now(), java.time.Duration.ofMillis(5)));
        assertEquals("DOWN", shown.state());
        assertEquals("The reading service is not answering. Documents kept being processed, checked and redacted;"
                + " nothing is waiting.", shown.cause());
        assertEquals("Restart the LexaVault reading service. Contact support if it keeps happening.", shown.whatToDo());
        String all = (shown.name() + shown.cause() + shown.whatToDo()).toLowerCase();
        for (String internal : new String[] {"python", "doctr", "tesseract", "page", "fallback"}) {
            assertFalse(all.contains(internal), internal);
        }

        String url = serve(200, "{\"status\":\"ok\",\"contract\":\"1\"}");
        ReadingServiceCheck up = new ReadingServiceCheck(url);
        SupportStatusController.CheckView working = SupportStatusController.CheckView.of(
                CheckResult.of(up, up.check(), java.time.Instant.now(), java.time.Duration.ofMillis(5)));
        assertEquals("WORKING", working.state());
        assertNull(working.cause());
        assertNull(working.whatToDo());
        assertTrue(working.name().startsWith("service-"));
    }

    @Test
    void anotherAnswerIsDown() throws Exception {
        assertEquals(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER,
                new ReadingServiceCheck(serve(503, "{\"error\":\"BUSY\"}")).check().code());
        stop();
        assertEquals(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER,
                new ReadingServiceCheck(serve(200, "{\"status\":\"ok\",\"contract\":\"2\"}")).check().code());
        stop();
        assertEquals(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER,
                new ReadingServiceCheck(serve(200, "not json")).check().code());
    }
}
