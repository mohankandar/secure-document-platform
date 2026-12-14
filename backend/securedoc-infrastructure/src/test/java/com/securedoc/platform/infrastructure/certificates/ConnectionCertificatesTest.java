package com.securedoc.platform.infrastructure.certificates;

import com.documentplatform.integration.testkit.InMemoryCredentialStore;
import com.documentplatform.integration.testkit.TestCertificates;
import com.documentplatform.notifications.secret.Secret;
import com.documentplatform.notifications.secret.SecretResolver;
import com.securedoc.platform.application.port.out.ClientCertificatePort;
import com.securedoc.platform.application.port.out.SecretReferenceRule;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationPollingScheduleType;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Task 0309: a connection's client certificates on platform-core's credential model. Keystores IT placed in the secret
 * folder, named by the entity's secret names; a real mutual TLS server that trusts some of them. Every certificate is
 * made at run time; none is in the repository. The calls that need a TLS connection are skipped where something on the
 * machine intercepts TLS to 127.0.0.1 (as in platform-core's own MutualTlsTest).
 */
class ConnectionCertificatesTest {

    static final String PASSWORD = "keystore-pass-0309";

    @TempDir
    static Path dir;
    static TestCertificates.Ca ca;
    static TestCertificates.Credential good;
    static TestCertificates.Credential next;
    static TestCertificates.Credential stranger;
    static TestCertificates.Credential expired;
    static HttpsServer server;
    static X509Certificate serverCertificate;
    static final List<String> presented = new CopyOnWriteArrayList<>();
    static boolean intercepted;
    static TrustManager[] trustCa;

    final TenantId tenant = TenantId.generate();
    final String prefix = "LEXAVAULT_SECRET_" + tenant.value().toString().replace("-", "").toUpperCase(Locale.ROOT) + "_";
    Path secrets;
    final MovingClock clock = new MovingClock();
    InMemoryCredentialStore store;
    ConnectionCertificates certificates;

    @BeforeAll
    static void startServer() throws Exception {
        ca = TestCertificates.ca(dir, "lv-ca");
        good = TestCertificates.credential(dir, "client-good", -1, 60);
        next = TestCertificates.credential(dir, "client-next", -1, 400);
        stranger = TestCertificates.credential(dir, "client-stranger", -1, 60);
        expired = TestCertificates.credential(dir, "client-expired", -20, 5);
        TestCertificates.Server s = TestCertificates.serverTrusting(dir, ca, "lv-server", "dns:localhost",
                good.certificate(), next.certificate());
        serverCertificate = s.certificate();
        server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(s.context()) {
            @Override
            public void configure(HttpsParameters params) {
                SSLParameters p = getSSLContext().getDefaultSSLParameters();
                p.setNeedClientAuth(true);
                // PR #81 CI (JDK 21.0.13): under TLS 1.3 the server checks the client certificate only after the
                // client's handshake has finished, so a refusal can reach the client as a closed connection ("header
                // parser received no bytes") instead of a handshake failure, depending on timing. TLS 1.2 refuses inside
                // the handshake every time, so the refusal tests below say the same on every machine.
                p.setProtocols(new String[]{"TLSv1.2"});
                params.setSSLParameters(p);
            }
        });
        server.createContext("/", x -> {
            try {
                X509Certificate peer = (X509Certificate) ((HttpsExchange) x).getSSLSession().getPeerCertificates()[0];
                presented.add(sha256(peer));
            } catch (SSLPeerUnverifiedException e) {
                presented.add("none");
            }
            byte[] body = "{\"items\":[]}".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        server.start();
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry("ca", ca.certificate());
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trust);
        trustCa = tmf.getTrustManagers();
        intercepted = !serverCertificate.equals(peerCertificate(server.getAddress().getPort()));
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @BeforeEach
    void start() throws Exception {
        presented.clear();
        secrets = Files.createDirectories(dir.resolve("secrets-" + tenant.value()));
        store = new InMemoryCredentialStore();
        certificates = new ConnectionCertificates(store, password(), rule(), secrets.toString(), clock).trusting(trustCa);
    }

    // ---------------------------------------------------------------- adding and showing

    @Test
    void theFirstKeystoreIsCurrentAndOnlyPublicValuesAreShown() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        ClientCertificatePort.View v = add(c, good, "GOOD_P12", null);
        assertEquals("CURRENT", v.state());
        assertEquals("CN=client-good", v.subject());
        assertEquals(sha256(good.certificate()), v.sha256());
        assertEquals("file:" + prefix + "GOOD_P12", v.keystoreReference(), "the name IT gave, not the folder");
        assertEquals("client", v.keystoreAlias());
        String all = certificates.list(c).toString() + certificates.history(c);
        assertFalse(all.contains(PASSWORD), "never the password");
        assertFalse(all.contains(secrets.toString()), "never the secret folder");
        assertEquals("KEYSTORE_SET", certificates.history(c).get(0).kind());
    }

    @Test
    void onlyThisEntitysFileSecretsCanBeNamed() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        TestCertificates.keystore(good, secrets.resolve(prefix + "GOOD_P12"), "client", PASSWORD);
        String otherEntity = "file:LEXAVAULT_SECRET_" + "0".repeat(32) + "_GOOD_P12";
        assertRefused("INT_CONFIG_SECRET_SCOPE", () -> certificates.useKeystore(c, otherEntity,
                "env:" + prefix + "PASS", "client", null, "it"));
        assertRefused("INT_CONFIG_SECRET_SCOPE", () -> certificates.useKeystore(c, "file:" + prefix + "GOOD_P12",
                "env:LEXAVAULT_SECRET_INSTALL_DB", "client", null, "it"));
        assertRefused("INT_CONFIG_INVALID", () -> certificates.useKeystore(c, "env:" + prefix + "GOOD_P12",
                "env:" + prefix + "PASS", "client", null, "it"));
        assertTrue(store.list(c.id().value()).isEmpty());
    }

    @Test
    void aConnectionWithoutACertificateChoiceTakesNone() {
        IntegrationConnection c = connection(IntegrationAuthenticationType.API_KEY, false);
        assertRefused("INT_CONFIG_INVALID", () -> add(c, good, "GOOD_P12", null));
    }

    @Test
    void aWrongPasswordAMissingFileAndAnExpiredCertificateAreRefusedWithTheirCodes() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        TestCertificates.keystore(good, secrets.resolve(prefix + "WRONG_P12"), "client", "another-password");
        ClientCertificatePort.Refused wrong = assertRefused("INT_CREDENTIAL_PASSWORD_WRONG",
                () -> certificates.useKeystore(c, "file:" + prefix + "WRONG_P12", "env:" + prefix + "PASS", "client", null, "it"));
        assertTrue(wrong.notUsable());
        assertFalse(wrong.getMessage().contains(PASSWORD) || wrong.getMessage().contains("another-password"));
        assertRefused("INT_CREDENTIAL_KEYSTORE_UNREADABLE",
                () -> certificates.useKeystore(c, "file:" + prefix + "MISSING", "env:" + prefix + "PASS", "client", null, "it"));
        assertRefused("INT_CREDENTIAL_ALIAS_NOT_FOUND", () -> {
            TestCertificates.keystore(good, secrets.resolve(prefix + "ALIAS_P12"), "client", PASSWORD);
            return certificates.useKeystore(c, "file:" + prefix + "ALIAS_P12", "env:" + prefix + "PASS", "other", null, "it");
        });
        assertRefused("INT_CREDENTIAL_EXPIRED", () -> add(c, expired, "EXPIRED_P12", null));
        assertTrue(store.list(c.id().value()).isEmpty());
    }

    // ---------------------------------------------------------------- switching (owner R1: by hand or at a time)

    @Test
    void theNextOneWaitsUntilITSwitchesAndTheOldOneIsRetired() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        ClientCertificatePort.View first = add(c, good, "GOOD_P12", null);
        ClientCertificatePort.View second = add(c, next, "NEXT_P12", null);
        assertEquals("NEXT", second.state());
        assertRefused("INT_CREDENTIAL_NEXT_EXISTS", () -> add(c, stranger, "STRANGER_P12", null));
        assertEquals(sha256(good.certificate()), certificates.current(c).fingerprint(), "still the current one");
        ClientCertificatePort.View now = certificates.switchNow(c, "it");
        assertEquals(second.id(), now.id());
        assertEquals("CURRENT", now.state());
        assertEquals("RETIRED", certificates.list(c).stream().filter(v -> v.id().equals(first.id())).findFirst()
                .orElseThrow().state());
        assertEquals(sha256(next.certificate()), certificates.current(c).fingerprint());
        assertRefused("INT_CREDENTIAL_NO_NEXT", () -> certificates.switchNow(c, "it"));
        assertEquals(List.of("KEYSTORE_SET", "KEYSTORE_SET", "SWITCHED"),
                certificates.history(c).stream().map(ClientCertificatePort.Change::kind).toList());
    }

    @Test
    void aTimedSwitchIsMadeByTheJobAtItsTimeAndADiscardedNextIsNeverUsed() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        add(c, good, "GOOD_P12", null);
        Instant at = clock.now.plus(Duration.ofHours(2)).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        ClientCertificatePort.View planned = add(c, next, "NEXT_P12", at);
        assertEquals(at, planned.switchAt());
        assertTrue(certificates.switchDue(clock.now).isEmpty(), "not yet");
        clock.now = at.plusSeconds(1);
        List<ClientCertificatePort.View> switched = certificates.switchDue(clock.now);
        assertEquals(1, switched.size());
        assertEquals("scheduled-switch", certificates.history(c).get(2).by());
        assertEquals(sha256(next.certificate()), certificates.current(c).fingerprint());

        add(c, stranger, "STRANGER_P12", null);
        certificates.discardNext(c, "it");
        assertEquals(sha256(next.certificate()), certificates.current(c).fingerprint());
        assertEquals("NEXT_DISCARDED", certificates.history(c).get(certificates.history(c).size() - 1).kind());
    }

    @Test
    void expiryIsWarnedAt30And7And1Days() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        add(c, good, "GOOD_P12", null); // valid for 60 days from yesterday
        Instant end = good.certificate().getNotAfter().toInstant();
        assertTrue(certificates.expiring(end.minus(Duration.ofDays(31))).isEmpty());
        assertEquals(30, certificates.expiring(end.minus(Duration.ofDays(20))).get(0).threshold());
        assertEquals(7, certificates.expiring(end.minus(Duration.ofDays(6))).get(0).threshold());
        assertEquals(1, certificates.expiring(end.minus(Duration.ofHours(5))).get(0).threshold());
        ClientCertificatePort.Expiring over = certificates.expiring(end.plus(Duration.ofDays(1))).get(0);
        assertTrue(over.expired());
        assertEquals(c.id().value(), over.connectionId());
        assertEquals(tenant.value(), over.tenantId());
    }

    // ---------------------------------------------------------------- calls

    @Test
    void theClientPresentsTheCurrentCertificateAndATrustedNextOnePassesTheTest() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        add(c, good, "GOOD_P12", null);
        assumeFalse(intercepted, "TLS to 127.0.0.1 is intercepted on this machine");
        HttpClient client = certificates.client(c);
        assertSame(client, certificates.client(c), "one client per certificate");
        HttpResponse<String> r = client.send(HttpRequest.newBuilder(URI.create(c.endpoint())).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r.statusCode());
        assertEquals(List.of(sha256(good.certificate())), presented);

        add(c, next, "NEXT_P12", null);
        assertNull(certificates.testNext(c), "the far end takes the next one");
        certificates.switchNow(c, "it");
        assertNotEquals(client, certificates.client(c), "a switch takes effect at the next call");
    }

    @Test
    void aNextOneTheFarEndDoesNotTrustIsRefusedByTheTestAndACallWithItFailsTheHandshake() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        add(c, stranger, "STRANGER_P12", null);
        assumeFalse(intercepted, "TLS to 127.0.0.1 is intercepted on this machine");
        java.io.IOException failed = assertThrows(java.io.IOException.class, () -> certificates.client(c).send(
                HttpRequest.newBuilder(URI.create(c.endpoint())).GET().build(), HttpResponse.BodyHandlers.ofString()));
        assertTrue(ConnectionCertificates.handshakeFailed(failed), failed.toString());

        IntegrationConnection d = connection(IntegrationAuthenticationType.MTLS, false);
        add(d, good, "GOOD2_P12", null);
        add(d, stranger, "STRANGER2_P12", null);
        ClientCertificatePort.Refused r = certificates.testNext(d);
        assertNotNull(r);
        assertEquals("INT_CREDENTIAL_REFUSED", r.code());
        assertEquals(sha256(good.certificate()), certificates.current(d).fingerprint(), "nothing switched");
    }

    @Test
    void withoutACertificateNothingIsCalled() {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        ClientCertificatePort.Refused r = assertThrows(ClientCertificatePort.Refused.class, () -> certificates.client(c));
        assertEquals("INT_CREDENTIAL_MISSING", r.code());
        assertTrue(r.notUsable());
        assertEquals("INT_CREDENTIAL_MISSING", certificates.testNext(c).code());
        assertTrue(presented.isEmpty());
    }

    @Test
    void aCertificateThatHasEndedIsNotPresented() throws Exception {
        IntegrationConnection c = connection(IntegrationAuthenticationType.MTLS, false);
        add(c, good, "GOOD_P12", null);
        clock.now = good.certificate().getNotAfter().toInstant().plusSeconds(60);
        assertEquals("INT_CREDENTIAL_EXPIRED", assertThrows(ClientCertificatePort.Refused.class,
                () -> certificates.client(c)).code());
    }

    // ---------------------------------------------------------------- helpers

    private ClientCertificatePort.View add(IntegrationConnection c, TestCertificates.Credential cred, String name,
                                           Instant switchAt) throws Exception {
        TestCertificates.keystore(cred, secrets.resolve(prefix + name), "client", PASSWORD);
        return certificates.useKeystore(c, "file:" + prefix + name, "env:" + prefix + "PASS", "client", switchAt, "it-admin");
    }

    private interface Call {
        Object run() throws Exception;
    }

    private static ClientCertificatePort.Refused assertRefused(String code, Call call) {
        ClientCertificatePort.Refused r = assertThrows(ClientCertificatePort.Refused.class, call::run);
        assertEquals(code, r.code(), r.getMessage());
        return r;
    }

    /** The app's rule, as AppSecretResolver: only this entity's names. */
    private SecretReferenceRule rule() {
        return (entity, reference) -> {
            String own = "LEXAVAULT_SECRET_" + entity.value().toString().replace("-", "").toUpperCase(Locale.ROOT) + "_";
            if (reference == null || !reference.matches("(env|file):" + own + "[A-Z0-9_]{1,80}")) {
                throw new IllegalArgumentException(SecretReferenceRule.REFUSED);
            }
        };
    }

    /** The password's secret, as the scoped reference platform-core asks for. */
    private SecretResolver password() {
        return ref -> ref.value().endsWith("/env:" + prefix + "PASS") ? Optional.of(Secret.of(PASSWORD)) : Optional.empty();
    }

    private IntegrationConnection connection(IntegrationAuthenticationType type, boolean also) {
        return IntegrationConnection.create(tenant, "Pickups " + type + " " + System.nanoTime(), null,
                        IntegrationPurpose.INGESTION_SOURCE, IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
                        type, null, "https://localhost:" + server.getAddress().getPort(), null,
                        type == IntegrationAuthenticationType.MTLS ? null : "env:" + prefix + "KEY", 5, 0, 24, 10,
                        10_000_000L, 100, IntegrationPollingScheduleType.INTERVAL, 15, null, null, 100,
                        IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, true, Instant.now())
                .withAllowedHosts(java.util.Set.of("localhost")).withClientCertificateAlso(also);
    }

    static String sha256(X509Certificate c) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(c.getEncoded()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static final class MovingClock extends Clock {
        Instant now = Instant.now();

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static X509Certificate peerCertificate(int port) throws Exception {
        AtomicReference<X509Certificate> seen = new AtomicReference<>();
        SSLContext any = SSLContext.getInstance("TLS");
        any.init(null, new TrustManager[]{new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String a) {
            }

            public void checkServerTrusted(X509Certificate[] c, String a) {
                seen.set(c[0]);
            }

            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, null);
        try (SSLSocket s = (SSLSocket) any.getSocketFactory().createSocket("127.0.0.1", port)) {
            s.startHandshake();
        } catch (java.io.IOException noClientCertificate) {
            // The server requires a client certificate; its own certificate was seen before that.
        }
        return seen.get();
    }
}
