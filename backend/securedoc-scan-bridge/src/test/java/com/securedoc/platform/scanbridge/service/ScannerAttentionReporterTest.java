package com.securedoc.platform.scanbridge.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.securedoc.platform.scanbridge.config.ScanBridgeProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0154 (design chat 1 Dec 2026): the bridge reports its scans waiting for IT; only two numbers leave it. */
class ScannerAttentionReporterTest {
    private final ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();
    private final Instant start = Instant.parse("2026-12-01T08:00:00Z");
    private final MutableClock clock = new MutableClock(start);
    private final List<JsonNode> received = new CopyOnWriteArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final AtomicInteger answer = new AtomicInteger(204);
    private volatile ScanSessionService.AttentionSummary waiting = new ScanSessionService.AttentionSummary(0, null);
    private HttpServer server;

    private ScannerAttentionReporter reporter(boolean enabled) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/scanner-intakes", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            received.add(mapper.readTree(exchange.getRequestBody().readAllBytes()));
            exchange.sendResponseHeaders(answer.get(), -1);
            exchange.close();
        });
        server.start();
        ScanBridgeProperties properties = new ScanBridgeProperties();
        properties.setEnabled(enabled);
        properties.setLexavaultBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1");
        properties.setTenantId(UUID.randomUUID().toString());
        properties.setLocalActorId(UUID.randomUUID().toString());
        properties.setClientPrincipal("scanner-client");
        ScanSessionService sessions = new ScanSessionService(properties, null, null, clock) {
            @Override
            public AttentionSummary attentionSummary() {
                return waiting;
            }
        };
        return new ScannerAttentionReporter(properties, sessions, new LexaVaultScannerDeliveryClient(properties, mapper), clock);
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @Test
    void reportsAtStartOnAChangeAndEveryFifteenMinutesWithOnlyTheTwoNumbers() throws Exception {
        ScannerAttentionReporter reporter = reporter(true);
        reporter.reportIfDue();
        assertEquals(1, received.size(), "told at start, zero too: LexaVault then knows it is zero");
        assertEquals("/api/v1/scanner-intakes/attention-summary", paths.get(0));
        assertEquals(0, received.get(0).get("attentionCount").asLong());
        assertFalse(received.get(0).has("oldestAttentionSince"));

        clock.plus(Duration.ofMinutes(1));
        reporter.reportIfDue();
        assertEquals(1, received.size(), "nothing changed: not again within 15 minutes");

        Instant since = start.minus(Duration.ofHours(3));
        waiting = new ScanSessionService.AttentionSummary(2, since);
        reporter.reportIfDue();
        assertEquals(2, received.size(), "a change is told at once");
        JsonNode body = received.get(1);
        assertEquals(2, body.get("attentionCount").asLong());
        assertEquals(since.toString(), body.get("oldestAttentionSince").asString());
        assertEquals(List.of("attentionCount", "oldestAttentionSince"), fieldNames(body), "nothing else leaves the bridge");

        clock.plus(Duration.ofMinutes(14));
        reporter.reportIfDue();
        assertEquals(2, received.size());
        clock.plus(Duration.ofMinutes(1));
        reporter.reportIfDue();
        assertEquals(3, received.size(), "every 15 minutes so the count stays current");
    }

    @Test
    void aFailedReportIsTriedAgainAtTheNextCheck() throws Exception {
        ScannerAttentionReporter reporter = reporter(true);
        answer.set(503);
        reporter.reportIfDue();
        assertEquals(1, received.size());
        clock.plus(Duration.ofMinutes(1));
        answer.set(204);
        reporter.reportIfDue();
        assertEquals(2, received.size(), "not sent yet, so sent again");
        clock.plus(Duration.ofMinutes(1));
        reporter.reportIfDue();
        assertEquals(2, received.size(), "sent: quiet until a change or 15 minutes");
    }

    @Test
    void aSwitchedOffBridgeReportsNothing() throws Exception {
        reporter(false).reportIfDue();
        assertEquals(0, received.size());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;
        MutableClock(Instant instant) { this.instant = instant; }
        void plus(Duration duration) { instant = instant.plus(duration); }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return instant; }
    }
}
