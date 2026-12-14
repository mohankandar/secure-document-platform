package com.securedoc.platform.infrastructure.certificates;

import com.documentplatform.integration.IntegrationCode;
import com.documentplatform.integration.config.Endpoint;
import com.documentplatform.integration.config.IntegrationConfig;
import com.documentplatform.integration.config.Kind;
import com.documentplatform.integration.config.Limits;
import com.documentplatform.integration.config.SecretScope;
import com.documentplatform.integration.config.SignIn;
import com.documentplatform.integration.credential.CertificateSource;
import com.documentplatform.integration.credential.CredentialExpiry;
import com.documentplatform.integration.credential.CredentialState;
import com.documentplatform.integration.credential.CredentialStore;
import com.documentplatform.integration.credential.CredentialView;
import com.documentplatform.integration.credential.IntegrationCredentials;
import com.documentplatform.integration.credential.KeystoreRef;
import com.documentplatform.integration.store.IntegrationAudit;
import com.documentplatform.integration.store.IntegrationStore;
import com.documentplatform.integration.store.StoredIntegration;
import com.documentplatform.notifications.secret.SecretResolver;
import com.documentplatform.outbound.ClientCertificate;
import com.securedoc.platform.application.port.out.ClientCertificatePort;
import com.securedoc.platform.application.port.out.SecretReferenceRule;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0309: a connection's client certificates on platform-core's credential model ({@link IntegrationCredentials}),
 * kept in LexaVault's tables ({@link JdbcClientCertificateStore}). Keystores only: IT places the file in the secret
 * folder ({@code securedoc.secrets.directory}) under one of the entity's secret names and names it as
 * {@code file:LEXAVAULT_SECRET_<entity>_...}; its password is another of the entity's secrets. Both are checked by the
 * app's one rule ({@link SecretReferenceRule}) before anything is read. Nothing here writes a secret.
 *
 * <p>Also the {@link CertificateSource} of the document store's engine, and the reader of the current certificate for
 * the adapters that call a source or a destination themselves.
 */
public final class ConnectionCertificates implements ClientCertificatePort {

    public static final String PRODUCT = "LEXAVAULT";
    private static final Pattern FILE_REF = Pattern.compile("file:([A-Z0-9_]{1,200})");
    private static final Set<IntegrationCode> NOT_USABLE = EnumSet.of(IntegrationCode.INT_CREDENTIAL_EXPIRED,
            IntegrationCode.INT_CREDENTIAL_NOT_YET_VALID, IntegrationCode.INT_CREDENTIAL_FILE_INVALID,
            IntegrationCode.INT_CREDENTIAL_KEYSTORE_UNREADABLE, IntegrationCode.INT_CREDENTIAL_PASSWORD_WRONG,
            IntegrationCode.INT_CREDENTIAL_ALIAS_NOT_FOUND, IntegrationCode.INT_CREDENTIAL_KEY_MISMATCH,
            IntegrationCode.INT_CREDENTIAL_MISSING, IntegrationCode.INT_SECRET_NOT_FOUND,
            IntegrationCode.INT_SECRET_UNAVAILABLE, IntegrationCode.INT_CONFIG_SECRET_SCOPE);

    private final IntegrationCredentials credentials;
    private final CredentialExpiry expiry;
    private final SecretReferenceRule rule;
    private final Path secretFolder;
    private final Clock clock;

    /**
     * @param secrets      the app's resolver for scoped references (each checked by the app's rule first)
     * @param secretFolder the folder of {@code file:} secrets; blank: no keystore can be named
     */
    public ConnectionCertificates(CredentialStore store, SecretResolver secrets, SecretReferenceRule rule,
                                  String secretFolder, Clock clock) {
        this.clock = Objects.requireNonNull(clock);
        this.rule = Objects.requireNonNull(rule);
        this.credentials = new IntegrationCredentials(store, null, entity -> {
            throw new IllegalStateException("LexaVault offers no certificate upload");
        }, secrets, IntegrationAudit.NONE, clock);
        this.expiry = new CredentialExpiry(store);
        this.secretFolder = secretFolder == null || secretFolder.isBlank() ? null
                : Path.of(secretFolder.strip()).toAbsolutePath().normalize();
    }

    /** The engine's view: the connection's certificates by its id (the platform configuration carries the same id). */
    public CertificateSource source() {
        return credentials;
    }

    /**
     * The CURRENT certificate to present on a call, or why not.
     *
     * @throws Refused with {@code notUsable} when there is none that can be used (LV-CFG-016)
     */
    public ClientCertificate current(IntegrationConnection c) {
        CertificateSource.Loaded l;
        try {
            l = credentials.load(holder(c), CredentialState.CURRENT, clock.instant());
        } catch (RuntimeException e) {
            throw new Refused(IntegrationCode.INT_CREDENTIAL_KEY_SERVICE_FAILED.name(), true,
                    "The client certificate could not be read");
        }
        if (!l.ok()) throw new Refused(l.failure().name(), true, "The client certificate can't be used: " + l.failure());
        return l.certificate();
    }

    // ---------------------------------------------------------------- HTTP clients that present a certificate

    /** At most this many certificates' clients are kept; past it all are closed and built again when needed. */
    private static final int MAX_CLIENTS = 64;
    private final Map<String, HttpClient> clients = new ConcurrentHashMap<>();
    /** Null: what the JVM trusts (the install's trust store), as the adapters' own client. */
    private volatile javax.net.ssl.TrustManager[] trust;

    /** Test seam: trust these (for a test CA) instead of the JVM's trust store. */
    public ConnectionCertificates trusting(javax.net.ssl.TrustManager[] trust) {
        this.trust = trust;
        clients.values().forEach(HttpClient::close);
        clients.clear();
        return this;
    }

    /**
     * The HTTP client that presents the connection's CURRENT certificate. One per certificate (by its fingerprint), so a
     * switch takes effect at the next call without a restart. Same trust and redirects as the adapters' own client.
     *
     * @throws Refused with {@code notUsable} when there is no certificate that can be used (LV-CFG-016)
     */
    public HttpClient client(IntegrationConnection c) {
        ClientCertificate cert = current(c);
        HttpClient found = clients.get(cert.fingerprint());
        if (found != null) return found;
        if (clients.size() >= MAX_CLIENTS) {
            clients.values().forEach(HttpClient::close);
            clients.clear();
        }
        return clients.computeIfAbsent(cert.fingerprint(), f -> build(cert, trust));
    }

    /** A client presenting this certificate, trusting what the JVM trusts (as the adapters' own client). */
    static HttpClient build(ClientCertificate cert, javax.net.ssl.TrustManager[] trust) {
        try {
            // PR #81 (Semgrep weak-ssl-context): named explicitly. On JDK 21 a "TLSv1.3" context's client offers TLS 1.3 and
            // 1.2, as "TLS" did; nothing older.
            SSLContext ssl = SSLContext.getInstance("TLSv1.3");
            ssl.init(new KeyManager[]{cert.keyManager()}, trust, null);
            return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).sslContext(ssl).build();
        } catch (GeneralSecurityException e) {
            throw new Refused(IntegrationCode.INT_CREDENTIAL_FILE_INVALID.name(), true,
                    "The client certificate can't be used for a secure connection");
        }
    }

    /** Whether a call's failure was the secure connection itself (the far end refused the certificate, most often). */
    public static boolean handshakeFailed(IOException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SSLException) return true;
        }
        return false;
    }

    /**
     * Task 0309 Test: a real secure connection to the connection's address presenting the NEXT certificate, before IT
     * switches to it. Any HTTP answer means the far end took the certificate; nothing is sent but one GET of the base
     * address. The address rule is the caller's (checked before this).
     *
     * @return null when it worked; otherwise the refusal
     */
    @Override
    public Refused testNext(IntegrationConnection c) {
        CertificateSource.Loaded l;
        try {
            l = credentials.load(holder(c), CredentialState.NEXT, clock.instant());
        } catch (RuntimeException e) {
            return new Refused(IntegrationCode.INT_CREDENTIAL_KEY_SERVICE_FAILED.name(), true,
                    "The next client certificate could not be read");
        }
        if (!l.ok()) return new Refused(l.failure().name(), true, message(l.failure()));
        if (c.endpoint() == null || !c.endpoint().regionMatches(true, 0, "https:", 0, 6)) {
            return new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false, "A client certificate needs an https address");
        }
        try (HttpClient once = build(l.certificate(), trust)) {
            HttpRequest get = HttpRequest.newBuilder(URI.create(c.endpoint())).timeout(Duration.ofSeconds(c.timeoutSeconds()))
                    .GET().build();
            once.send(get, HttpResponse.BodyHandlers.discarding());
            return null;
        } catch (IOException e) {
            return handshakeFailed(e)
                    ? new Refused(IntegrationCode.INT_CREDENTIAL_REFUSED.name(), false,
                            "The far end refused the next client certificate")
                    : new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false, "The address could not be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false, "The test was interrupted");
        } catch (IllegalArgumentException e) {
            return new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false, "The address is not valid");
        }
    }

    // ---------------------------------------------------------------- for IT's screen

    @Override
    public List<View> list(IntegrationConnection c) {
        return credentials.list(c.id().value()).stream().map(this::view).toList();
    }

    @Override
    public List<Change> history(IntegrationConnection c) {
        return credentials.history(c.id().value()).stream()
                .map(h -> new Change(h.version(), h.kind().name(), h.credential(), h.fingerprint(), h.by(), h.at()))
                .toList();
    }

    @Override
    public View useKeystore(IntegrationConnection c, String keystoreReference, String passwordReference, String alias,
                            Instant switchAt, String by) {
        if (!c.presentsClientCertificate()) {
            throw new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false,
                    "This connection presents no client certificate: choose MTLS or 'Also present a client certificate'");
        }
        KeystoreRef ref = keystore(c, keystoreReference, passwordReference, alias);
        return call(() -> credentials.useKeystore(stored(c), ref, switchAt, by));
    }

    @Override
    public View switchNow(IntegrationConnection c, String by) {
        return call(() -> credentials.switchToNext(c.id().value(), by));
    }

    @Override
    public View scheduleSwitch(IntegrationConnection c, Instant at, String by) {
        if (at == null) throw new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false, "The switch needs its time");
        return call(() -> credentials.scheduleSwitch(c.id().value(), at, by));
    }

    @Override
    public View discardNext(IntegrationConnection c, String by) {
        return call(() -> credentials.discardNext(c.id().value(), by));
    }

    @Override
    public List<View> switchDue(Instant now) {
        return credentials.switchDue(now).stream().map(this::view).toList();
    }

    @Override
    public List<Expiring> expiring(Instant now) {
        return expiry.check(now).stream()
                .map(w -> new Expiring(w.integrationId(), w.entity(), w.state().name(), w.info().sha256(),
                        w.info().validTo(), w.threshold(), w.daysLeft(), w.expired()))
                .toList();
    }

    // ---------------------------------------------------------------- inside

    /** The two references, each checked by the app's rule; the keystore must be a {@code file:} secret. */
    private KeystoreRef keystore(IntegrationConnection c, String keystoreReference, String passwordReference, String alias) {
        String k = keystoreReference == null ? "" : keystoreReference.strip();
        String p = passwordReference == null ? "" : passwordReference.strip();
        try {
            rule.check(c.tenantId(), k);
            rule.check(c.tenantId(), p);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new Refused(IntegrationCode.INT_CONFIG_SECRET_SCOPE.name(), false, SecretReferenceRule.REFUSED);
        }
        Matcher m = FILE_REF.matcher(k);
        if (!m.matches()) {
            throw new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false,
                    "The keystore is a file in the secret folder: name it file:LEXAVAULT_SECRET_...");
        }
        if (secretFolder == null) {
            throw new Refused(IntegrationCode.INT_CREDENTIAL_KEYSTORE_UNREADABLE.name(), true,
                    "This installation has no secret folder (securedoc.secrets.directory)");
        }
        Path file = secretFolder.resolve(m.group(1)).normalize();
        if (!file.getParent().equals(secretFolder)) {
            throw new Refused(IntegrationCode.INT_CONFIG_SECRET_SCOPE.name(), false, SecretReferenceRule.REFUSED);
        }
        try {
            return new KeystoreRef(file.toString(), SecretScope.of(c.tenantId().value(), p),
                    alias == null || alias.isBlank() ? "1" : alias.strip());
        } catch (IllegalArgumentException e) {
            throw new Refused(IntegrationCode.INT_CONFIG_INVALID.name(), false, "The keystore alias is not valid");
        }
    }

    private interface Action {
        CredentialView run();
    }

    private View call(Action a) {
        try {
            return view(a.run());
        } catch (IntegrationCredentials.Refused r) {
            throw new Refused(r.code().name(), NOT_USABLE.contains(r.code()), message(r.code()));
        } catch (IntegrationStore.Conflict e) {
            throw new Refused(IntegrationCode.INT_CREDENTIAL_CONFLICT.name(), false,
                    "Someone else changed this connection's certificates; open it again");
        }
    }

    /** IT's words for the platform's codes; never a value. */
    static String message(IntegrationCode code) {
        return switch (code) {
            case INT_CREDENTIAL_EXPIRED -> "The certificate has expired";
            case INT_CREDENTIAL_NOT_YET_VALID -> "The certificate is not valid yet";
            case INT_CREDENTIAL_PASSWORD_WRONG -> "The keystore's password is wrong";
            case INT_CREDENTIAL_ALIAS_NOT_FOUND -> "The keystore has no key entry with that alias";
            case INT_CREDENTIAL_KEYSTORE_UNREADABLE, INT_CREDENTIAL_FILE_INVALID ->
                    "The keystore file can't be read (missing, or not a PKCS#12 keystore)";
            case INT_CREDENTIAL_KEY_MISMATCH -> "The key does not belong to the certificate";
            case INT_SECRET_NOT_FOUND -> "The password's secret has no value here";
            case INT_SECRET_UNAVAILABLE -> "The password's secret can't be read now";
            case INT_CONFIG_SECRET_SCOPE -> SecretReferenceRule.REFUSED;
            case INT_CREDENTIAL_NEXT_EXISTS -> "There is a next certificate already: switch to it or discard it first";
            case INT_CREDENTIAL_NO_NEXT -> "There is no next certificate";
            default -> "The certificate change was refused (" + code.name() + ")";
        };
    }

    private View view(CredentialView v) {
        return new View(v.id(), v.state().name(), v.info().subject(), v.info().issuer(), v.info().serial(),
                v.info().sha256(), v.info().validFrom(), v.info().validTo(), reference(v.keystorePath()),
                v.keystoreAlias(), v.switchAt(), v.addedBy(), v.addedAt(), v.retiredAt());
    }

    /** The keystore as IT named it ({@code file:NAME}), not the folder it is in. */
    private static String reference(String path) {
        return path == null ? null : "file:" + Path.of(path).getFileName();
    }

    /**
     * A platform configuration carrying the connection's id and entity: all the credential model reads of it. Never
     * used to call anyone.
     */
    static IntegrationConfig holder(IntegrationConnection c) {
        return new IntegrationConfig(c.id().value(), c.tenantId().value(), PRODUCT, Kind.API_PUSH, "connection",
                true, new Endpoint(URI.create("https://client-certificate.invalid/"), true), SignIn.MutualTls.alone(),
                Limits.DEFAULT, List.of(), null, List.of(), null, IntegrationConfig.TestMode.CHECK_ONLY, false, null);
    }

    private static StoredIntegration stored(IntegrationConnection c) {
        return new StoredIntegration(holder(c), c.configurationVersion(), "lexavault", c.updatedAt());
    }
}
