package com.securedoc.platform.infrastructure.routing;

import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0310 (R14): a routed document is received, definitely not received, or maybe received. A maybe is LV-DLV-017,
 * not retryable, so it is never sent again blindly. A real HTTP client against a local server (or a raw socket for a
 * cut connection and a timeout); made-up bytes only.
 */
class DerivedDeliveryReceivedOrNotTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private static final byte[] BODY = new byte[64 * 1024];
    static { Arrays.fill(BODY, (byte) 'P'); }

    private static DerivedDestinationDeliveryPort.DeliveryRequest request() {
        return new DerivedDestinationDeliveryPort.DeliveryRequest("derived-0310", "routed.pdf", "application/pdf",
                BODY.length, "a".repeat(64), "TITLE-001", Map.of("packageId", "pkg-1"), () -> new ByteArrayInputStream(BODY));
    }

    private static IntegrationConnection http(int port, int timeoutSeconds) {
        return IntegrationConnection.create(TenantId.generate(), "Routed", null,
                IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
                IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                "http://localhost:" + port + "/in", null, null, timeoutSeconds, 1, 24, 10, 10_000_000L, 100,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now())
                .withAllowedHosts(Set.of("http://localhost"));
    }

    private static DerivedDestinationDeliveryAdapter adapter() {
        return new DerivedDestinationDeliveryAdapter(JsonMapper.builderWithJackson2Defaults().build(),
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(), true);
    }

    /** A server that reads the whole body, then answers with this status and body. */
    private int answering(int status, String json) throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/in", exchange -> {
            try (InputStream in = exchange.getRequestBody()) { in.readAllBytes(); }
            byte[] out = json.getBytes(StandardCharsets.UTF_8);
            if (status == 429) exchange.getResponseHeaders().add("Retry-After", "30");
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
            if (out.length > 0) exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        return server.getAddress().getPort();
    }

    private static TechnicalDependencyException fails(IntegrationConnection c) {
        return assertThrows(TechnicalDependencyException.class, () -> adapter().deliver(c, request()));
    }

    private static void maybe(TechnicalDependencyException e) {
        assertEquals(LvErrorCode.DLV_017, e.lvCode(), e.getMessage());
        assertFalse(e.retryable(), "a maybe is never retried blindly");
    }

    private static void notReceived(TechnicalDependencyException e) {
        assertNotEquals(LvErrorCode.DLV_017, e.lvCode(), e.getMessage());
    }

    @Test
    void aReceiptIsReceived() throws Exception {
        var receipt = adapter().deliver(http(answering(201, "{\"receiptId\":\"r-1\"}"), 5), request());
        assertEquals("r-1", receipt.destinationReference());
    }

    @Test
    void noConnectionIsDefinitelyNotReceivedAndRetryable() throws Exception {
        int closed;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { closed = s.getLocalPort(); }
        TechnicalDependencyException e = fails(http(closed, 2));
        notReceived(e);
        assertTrue(e.retryable());
    }

    @Test
    void aRefusalAfterTheBodyIsDefinitelyNotReceived() throws Exception {
        TechnicalDependencyException e = fails(http(answering(400, "{\"code\":\"BAD-1\"}"), 5));
        notReceived(e);
        assertEquals(LvErrorCode.DLV_004, e.lvCode());
        TechnicalDependencyException signIn = fails(http(answering(403, ""), 5));
        assertEquals(LvErrorCode.DLV_005, signIn.lvCode());
    }

    @Test
    void a429WaitsAsTodayAndIsNotAMaybe() throws Exception {
        TechnicalDependencyException e = fails(http(answering(429, ""), 5));
        notReceived(e);
        assertTrue(e.rateLimited());
    }

    @Test
    void aServerErrorAfterTheBodyWasSentIsMaybe() throws Exception {
        maybe(fails(http(answering(500, ""), 5)));
    }

    @Test
    void a2xxWithoutAReceiptIsMaybe() throws Exception {
        maybe(fails(http(answering(200, "{}"), 5)));
        maybe(fails(http(answering(200, "not json"), 5)));
    }

    /** The whole body read by the destination, then no answer within the connection's timeout. */
    @Test
    void aTimeoutAfterTheWholeBodyWasSentIsMaybe() throws Exception {
        AtomicInteger read = new AtomicInteger();
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = Thread.ofVirtual().start(() -> {
                try (Socket s = socket.accept()) {
                    InputStream in = s.getInputStream();
                    byte[] buf = new byte[8192];
                    for (int n; read.get() < BODY.length && (n = in.read(buf)) > 0; ) read.addAndGet(n);
                    Thread.sleep(4000); // no answer
                } catch (Exception ignored) { }
            });
            maybe(fails(http(socket.getLocalPort(), 1)));
            t.interrupt();
        }
        assertTrue(read.get() >= BODY.length, "the destination got the whole body: " + read.get());
    }

    /** The connection is cut while the body is being sent. */
    @Test
    void aConnectionCutDuringTheBodyIsMaybe() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = Thread.ofVirtual().start(() -> {
                try (Socket s = socket.accept()) {
                    s.getInputStream().readNBytes(2048);
                    s.setSoLinger(true, 0); // reset, not a clean close
                } catch (Exception ignored) { }
            });
            maybe(fails(http(socket.getLocalPort(), 5)));
            t.join(5000);
        }
    }

    @Test
    void aFileWhollyAtItsPlaceCountsAsThereAndAPartOneDoesNot(@TempDir Path root) throws Exception {
        Path target = root.resolve("derived-0310__routed.pdf");
        assertFalse(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length));
        Files.write(target, Arrays.copyOf(BODY, 10));
        assertFalse(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length), "a part is not the document");
        Files.write(target, BODY);
        assertTrue(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length));
    }
}
