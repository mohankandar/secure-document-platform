package com.securedoc.platform.infrastructure.intake.polling;

import com.documentplatform.notifications.secret.Secret;
import com.documentplatform.outbound.Installation;
import com.documentplatform.outbound.Outbound;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.intake.polling.PollingSourceException;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.infrastructure.secrets.IntegrationSecrets;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0309: a polling source signs in with OAuth 2.0 client credentials through platform-core's token client. A local
 * server plays the token address and the source; the client secret is never in a failure's text.
 */
class PollingOAuth2Test {

    private static final String SECRET = "client-secret-0309";

    private HttpServer server;
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final List<String> bearers = new CopyOnWriteArrayList<>();
    private volatile int tokens;
    private volatile int tokenStatus = 200;
    private volatile String refuse;
    private final TenantId tenant = TenantId.generate();

    @TempDir Path staging;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void theSourceGetsTheTokenAndTheTokenIsHeldForTheNextCall() {
        HttpPollingSourceAdapter adapter = adapter(true);
        IntegrationConnection c = connection(address() + "/token");
        assertTrue(adapter.discoverAvailable(c, 10).isEmpty());
        assertTrue(adapter.discoverAvailable(c, 10).isEmpty());
        assertEquals(1, tokens, "one token for both calls");
        assertEquals(List.of("Bearer token-1", "Bearer token-1"), bearers);
        String form = calls.stream().filter(s -> s.startsWith("POST /token")).findFirst().orElseThrow();
        assertTrue(form.contains("grant_type=client_credentials") && form.contains("client_id=lexavault")
                && form.contains("scope=pickups.read"), form);
    }

    @Test
    void aRefusedTokenIsDroppedAndTheNextAttemptFetchesANewOne() {
        HttpPollingSourceAdapter adapter = adapter(true);
        IntegrationConnection c = connection(address() + "/token");
        adapter.discoverAvailable(c, 10);
        refuse = "Bearer token-1";
        PollingSourceException failed = assertThrows(PollingSourceException.class, () -> adapter.discoverAvailable(c, 10));
        assertEquals("POLL_DISCOVERY_FAILED", failed.category());
        assertTrue(adapter.discoverAvailable(c, 10).isEmpty());
        assertEquals(2, tokens);
        assertEquals("Bearer token-2", bearers.get(bearers.size() - 1));
    }

    @Test
    void aTokenAddressThatRefusesTheClientIsAConfigurationFaultWithoutTheSecret() {
        tokenStatus = 401;
        PollingSourceException failed = assertThrows(PollingSourceException.class,
                () -> adapter(true).discoverAvailable(connection(address() + "/token"), 10));
        assertEquals("POLL_TOKEN_REFUSED", failed.category());
        assertEquals("LV-CFG-003", LvErrorCodes.forPollingCategory("POLL_TOKEN_REFUSED").code());
        assertFalse(String.valueOf(failed.getMessage()).contains(SECRET));
        assertTrue(bearers.isEmpty(), "the source is not called without a token");
    }

    @Test
    void anUnreachableTokenAddressIsWorthAnotherTryLater() throws IOException {
        int closed;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { closed = s.getLocalPort(); }
        PollingSourceException failed = assertThrows(PollingSourceException.class,
                () -> adapter(true).discoverAvailable(connection("http://localhost:" + closed + "/token"), 10));
        assertEquals("POLL_TOKEN_UNAVAILABLE", failed.category());
        assertEquals("LV-INT-040", LvErrorCodes.forPollingCategory("POLL_TOKEN_UNAVAILABLE").code());
    }

    @Test
    void withoutTheAppsOutboundRulesOAuth2IsRefused() {
        PollingSourceException failed = assertThrows(PollingSourceException.class,
                () -> adapter(false).discoverAvailable(connection(address() + "/token"), 10));
        assertEquals("POLL_AUTH_CONFIGURATION_UNSUPPORTED", failed.category());
        assertEquals(0, tokens);
    }

    @Test
    void aSourceWithoutTokenSettingsIsRefusedFailClosed() {
        IntegrationConnection c = connection(address() + "/token").withDestination(null);
        PollingSourceException failed = assertThrows(PollingSourceException.class, () -> adapter(true).discoverAvailable(c, 10));
        assertEquals("POLL_TOKEN_REFUSED", failed.category());
        assertEquals(0, tokens);
    }

    // ---------------------------------------------------------------- helpers

    private HttpPollingSourceAdapter adapter(boolean withTokens) {
        IntegrationSecrets secrets = new IntegrationSecrets((entity, ref) -> { }, ref -> Optional.of(Secret.of(SECRET)));
        HttpPollingSourceAdapter adapter = new HttpPollingSourceAdapter(
                HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(),
                JsonMapper.builderWithJackson2Defaults().build(), staging, secrets);
        if (withTokens) {
            Outbound outbound = new Outbound(new Installation(false, true, false, null, null), ref -> Optional.empty());
            adapter.withTokens(new PollingTokens(outbound, Clock.systemUTC()));
        }
        return adapter;
    }

    private IntegrationConnection connection(String tokenAddress) {
        DestinationSettings token = new DestinationSettings(null, null, null, tokenAddress, "lexavault", "pickups.read", null,
                false, false, Map.of(), List.of(), null, List.of(), Map.of());
        return IntegrationConnection.create(tenant, "Pickups", null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
                IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS, null, address(), null,
                "env:LEXAVAULT_SECRET_X_POLL", 5, 0, 24, 10, 10_000_000L, 100,
                IntegrationPollingScheduleType.INTERVAL, 15, null, null, 100,
                IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, true, Instant.now())
                .withDestination(token).withAllowedHosts(java.util.Set.of("http://localhost"));
    }

    private String address() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    private void handle(HttpExchange x) throws IOException {
        String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = x.getRequestURI().getPath();
        calls.add(x.getRequestMethod() + " " + path + " " + body);
        if (path.equals("/token")) {
            if (tokenStatus != 200) {
                answer(x, tokenStatus, "{\"error\":\"invalid_client\"}");
                return;
            }
            tokens++;
            answer(x, 200, "{\"access_token\":\"token-" + tokens + "\",\"token_type\":\"Bearer\",\"expires_in\":300}");
            return;
        }
        String bearer = x.getRequestHeaders().getFirst("Authorization");
        bearers.add(String.valueOf(bearer));
        if (bearer == null || !bearer.startsWith("Bearer token-") || bearer.equals(refuse)) {
            answer(x, 401, "");
            return;
        }
        answer(x, 200, "{\"items\":[]}");
    }

    private static void answer(HttpExchange x, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) x.getResponseBody().write(bytes);
        x.close();
    }
}
