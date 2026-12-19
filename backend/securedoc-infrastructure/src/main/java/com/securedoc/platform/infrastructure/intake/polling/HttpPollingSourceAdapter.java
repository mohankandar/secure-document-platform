package com.securedoc.platform.infrastructure.intake.polling;

import com.securedoc.platform.infrastructure.pdf.SealedWorkFile;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.intake.polling.*;
import com.securedoc.platform.application.port.out.PollingSourcePort;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.infrastructure.secrets.IntegrationSecrets;
import org.springframework.stereotype.Component;

import java.io.*;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

/**
 * Standard LexaVault pull-source HTTP contract.
 * Paths are derived beneath the IT-configured base endpoint; source payloads cannot inject arbitrary URLs.
 */
@Component
public class HttpPollingSourceAdapter implements PollingSourcePort {
    private static final String CONTRACT_ROOT = "/lexavault/v1/pickups";
    /** Task 0308: one contract's documents, for a migration work list. */
    private static final String CONTRACTS_ROOT = "/lexavault/v1/contracts";
    private final HttpClient client;
    private final ObjectMapper mapper;
    private final Path stagingRoot;
    private final IntegrationSecrets secrets;
    /** Hardening (task 0110): the largest polling answer read (a list of cases or a receipt); PDFs have their own limit. */
    static final int DEFAULT_MAX_ANSWER_BYTES = 20 * 1024 * 1024;
    private final int maxAnswerBytes;

    @org.springframework.beans.factory.annotation.Autowired
    public HttpPollingSourceAdapter(ObjectMapper mapper, IntegrationSecrets secrets,
                                    @org.springframework.beans.factory.annotation.Value(
                                            "${lexavault.polling.max-answer-bytes:" + DEFAULT_MAX_ANSWER_BYTES + "}")
                                    int maxAnswerBytes,
                                    org.springframework.beans.factory.ObjectProvider<com.documentplatform.outbound.Outbound> outbound,
                                    org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.infrastructure.certificates.ConnectionCertificates> certificates,
                                    org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.domain.document.FileSizeLimit> fileSizeLimit) {
        this(HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(), mapper,
                null, secrets, maxAnswerBytes);
        com.documentplatform.outbound.Outbound o = outbound.getIfAvailable();
        this.tokens = o == null ? null : new PollingTokens(o, java.time.Clock.systemUTC());
        this.certificates = certificates.getIfAvailable();
        this.fileSizeLimit = fileSizeLimit.getIfAvailable(() -> com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT);
    }

    /** The installation's file size limit, over each source's own: a file above it stops being read. */
    private com.securedoc.platform.domain.document.FileSizeLimit fileSizeLimit = com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT;

    HttpPollingSourceAdapter withFileSizeLimit(com.securedoc.platform.domain.document.FileSizeLimit limit) {
        this.fileSizeLimit = Objects.requireNonNull(limit);
        return this;
    }

    HttpPollingSourceAdapter(HttpClient client, ObjectMapper mapper, Path stagingRoot, IntegrationSecrets secrets) {
        this(client, mapper, stagingRoot, secrets, DEFAULT_MAX_ANSWER_BYTES);
    }

    HttpPollingSourceAdapter(HttpClient client, ObjectMapper mapper, Path stagingRoot, IntegrationSecrets secrets,
                             int maxAnswerBytes) {
        if (maxAnswerBytes < 1) throw new IllegalArgumentException("lexavault.polling.max-answer-bytes must be positive");
        this.client = client; this.mapper = mapper; this.stagingRoot = stagingRoot; this.secrets = Objects.requireNonNull(secrets);
        this.maxAnswerBytes = maxAnswerBytes;
    }

    /** Task 0309: the OAuth 2.0 token client (null: no outbound rules in this process, so OAuth 2.0 is refused). */
    private PollingTokens tokens;

    HttpPollingSourceAdapter withTokens(PollingTokens tokens) {
        this.tokens = tokens;
        return this;
    }

    /** Task 0309: the connections' client certificates (null: none can be presented, so MTLS and "also" are refused). */
    private com.securedoc.platform.infrastructure.certificates.ConnectionCertificates certificates;

    HttpPollingSourceAdapter withCertificates(com.securedoc.platform.infrastructure.certificates.ConnectionCertificates certificates) {
        this.certificates = certificates;
        return this;
    }

    /** The client for this connection: one presenting its current client certificate when it asks for one. */
    private HttpClient clientFor(IntegrationConnection c) {
        if (!c.presentsClientCertificate()) return client;
        if (certificates == null) throw technical("POLL_AUTH_CONFIGURATION_UNSUPPORTED",
                "Client certificates need the app's certificate store, which this process does not have", null);
        try {
            return certificates.client(c);
        } catch (com.securedoc.platform.application.port.out.ClientCertificatePort.Refused e) {
            throw technical("POLL_CERTIFICATE_NOT_USABLE", "The client certificate can't be used: " + e.code(), null);
        }
    }

    @Override
    public List<PollingSourcePackage> discoverAvailable(IntegrationConnection connection, int limit) {
        URI uri = resolve(connection, CONTRACT_ROOT + "?limit=" + Math.max(1, Math.min(limit, 1000)));
        HttpRequest request = authorized(connection, HttpRequest.newBuilder(uri).GET()).timeout(Duration.ofSeconds(connection.timeoutSeconds())).build();
        Answer response = answer(request, connection);
        require2xx(response.statusCode(), "POLL_DISCOVERY_FAILED");
        try {
            DiscoveryEnvelope envelope = mapper.readValue(response.body(), DiscoveryEnvelope.class);
            return envelope.items() == null ? List.of() : envelope.items().stream().map(this::toDomain).toList();
        } catch (Exception e) {
            throw technical("POLL_RESPONSE_INVALID", "Polling source returned an invalid discovery payload", e);
        }
    }

    @Override
    public RetrievedPollingDocument retrieveDocument(IntegrationConnection connection, PollingSourcePackage pkg,
                                                      PollingSourceDocument document) {
        String path = CONTRACT_ROOT + "/" + enc(pkg.externalSourcePackageId()) + "/revisions/" + enc(pkg.sourceRevision())
                + "/documents/" + enc(document.externalSourceDocumentId());
        HttpRequest request = authorized(connection, HttpRequest.newBuilder(resolve(connection, path)).GET())
                .timeout(Duration.ofSeconds(connection.timeoutSeconds())).build();
        HttpResponse<InputStream> response = send(request, HttpResponse.BodyHandlers.ofInputStream(), connection);
        require2xx(response.statusCode(), "RETRIEVAL_FAILED");
        String contentType = response.headers().firstValue("Content-Type").orElse("application/octet-stream").split(";",2)[0].trim();
        if (!"application/pdf".equalsIgnoreCase(contentType)) {
            try { response.body().close(); } catch (IOException ignored) {}
            throw technical("RETRIEVAL_INVALID_CONTENT_TYPE", "Polling source document is not application/pdf", null);
        }
        try {
            // Task 0144: an encrypted copy in the work folder (stagingRoot is null outside tests), key in memory only.
            SealedWorkFile temp = SealedWorkFile.create(stagingRoot, "poll-");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long total = 0;
            try (InputStream in = response.body(); OutputStream out = temp.openOutput()) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    total += read;
                    if (total > fileSizeLimit.forSource(connection.maxPdfSizeBytes())) {
                        // Task 0102: its own code, so polling tells a file too big (final) from a staging fault.
                        throw technical("RETRIEVAL_TOO_LARGE", "Retrieved PDF exceeds configured size limit", null);
                    }
                    digest.update(buffer, 0, read); out.write(buffer, 0, read);
                }
            } catch (Exception e) {
                temp.close();
                throw e;
            }
            String sha = HexFormat.of().formatHex(digest.digest());
            return new RetrievedPollingDocument("application/pdf", sha, new SealedUploadContent(temp, total), temp::close);
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) throw runtime;
            throw technical("RETRIEVAL_STAGING_FAILED", "Unable to stage retrieved PDF safely", e);
        }
    }

    @Override
    public String acknowledgeReceived(IntegrationConnection connection, PollingSourcePackage pkg, int attemptNumber) {
        String path = CONTRACT_ROOT + "/" + enc(pkg.externalSourcePackageId()) + "/revisions/" + enc(pkg.sourceRevision()) + "/acknowledgement";
        String body;
        try { body = mapper.writeValueAsString(Map.of("status", "RECEIVED", "attemptNumber", attemptNumber)); }
        catch (Exception e) { throw technical("ACK_SERIALIZATION_FAILED", "Unable to create source acknowledgement", e); }
        HttpRequest request = authorized(connection, HttpRequest.newBuilder(resolve(connection, path)))
                .timeout(Duration.ofSeconds(connection.timeoutSeconds())).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        Answer response = answer(request, connection);
        require2xx(response.statusCode(), "SOURCE_ACKNOWLEDGEMENT_FAILED");
        if (response.body() == null || response.body().isBlank()) return null;
        try {
            Map<String,Object> value = mapper.readValue(response.body(), new TypeReference<>() {});
            Object ref = value.get("receiptReference"); return ref == null ? null : String.valueOf(ref);
        } catch (Exception ignored) { return null; }
    }

    /**
     * Task 0308: {@code GET /lexavault/v1/contracts/{contractNumber}/documents}. 404 is "no such contract"; 429 and 503
     * are "busy" (Retry-After in seconds is honoured, at most an hour); any other answer outside 2xx is a failure. The
     * answer is one package in the pickup shape, read within the same size limit.
     */
    @Override
    public Optional<PollingSourcePackage> findContract(IntegrationConnection connection, String contractNumber) {
        if (contractNumber == null || contractNumber.isBlank()) {
            throw technical("POLL_CONFIGURATION_ERROR", "A contract number is required", null);
        }
        URI uri = resolve(connection, CONTRACTS_ROOT + "/" + enc(contractNumber.strip()) + "/documents");
        HttpRequest request = authorized(connection, HttpRequest.newBuilder(uri).GET())
                .timeout(Duration.ofSeconds(connection.timeoutSeconds())).build();
        HttpResponse<InputStream> response = send(request, HttpResponse.BodyHandlers.ofInputStream(), connection);
        int status = response.statusCode();
        if (status == 404 || status == 429 || status == 503) {
            try { response.body().close(); } catch (IOException ignored) { }
            if (status == 404) return Optional.empty();
            throw new PollingSourceBusyException(retryAfter(response.headers().firstValue("Retry-After").orElse(null)));
        }
        Answer answer = read(response);
        require2xx(answer.statusCode(), "POLL_DISCOVERY_FAILED");
        try {
            SourcePackage found = mapper.readValue(answer.body(), SourcePackage.class);
            if (found == null || found.externalSourcePackageId() == null || found.sourceRevision() == null) {
                throw new IllegalArgumentException("no package");
            }
            return Optional.of(toDomain(found));
        } catch (Exception e) {
            throw technical("POLL_RESPONSE_INVALID", "Polling source returned an invalid contract payload", e);
        }
    }

    /** Retry-After as seconds; an HTTP date or anything else is taken as no value (the default wait). */
    static Duration retryAfter(String header) {
        if (header == null || !header.strip().matches("\\d{1,7}")) return null;
        return Duration.ofSeconds(Long.parseLong(header.strip()));
    }

    private PollingSourcePackage toDomain(SourcePackage p) {
        return new PollingSourcePackage(p.externalSourcePackageId(), p.sourceRevision(), Boolean.TRUE.equals(p.retry()),
                p.businessIdentifiers(), p.metadata(), p.documents() == null ? List.of() : p.documents().stream()
                .map(d -> new PollingSourceDocument(d.externalSourceDocumentId(), d.fileName(), d.sha256(),
                        sentLevel(d.sensitivityLevel()))).toList(), sentLevel(p.caseSensitivityLevel()), sentLevel(p.priority()));
    }

    private HttpRequest.Builder authorized(IntegrationConnection c, HttpRequest.Builder builder) {
        IntegrationAuthenticationType type = c.authenticationType();
        if (type == IntegrationAuthenticationType.NONE || type == IntegrationAuthenticationType.MTLS) return builder;
        String secret = resolveSecret(c);
        return switch (type) {
            case BASIC -> builder.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(secret.getBytes(StandardCharsets.UTF_8)));
            case API_KEY -> builder.header("X-API-Key", secret);
            case JWT -> builder.header("Authorization", "Bearer " + secret);
            case OAUTH2_CLIENT_CREDENTIALS -> builder.header("Authorization", "Bearer " + token(c, secret));
            case MTLS -> builder; // Task 0309: the certificate is presented by the connection's client (clientFor)
            case NONE -> builder;
        };
    }

    /** Hardening: secret references limited to approved names; the app's one rule and resolver (LV-CFG-003 when refused). */
    private String resolveSecret(IntegrationConnection c) {
        try {
            return secrets.read(c);
        } catch (IntegrationSecrets.NotRead e) {
            throw technical("POLL_AUTH_CONFIGURATION_ERROR", e.getMessage(), null);
        }
    }

    private URI resolve(IntegrationConnection c, String relativePath) {
        try {
            URI base = URI.create(c.endpoint());
            if (!("http".equalsIgnoreCase(base.getScheme()) || "https".equalsIgnoreCase(base.getScheme()))) {
                throw new IllegalArgumentException("Polling endpoint must use HTTP or HTTPS");
            }
            // Hardening (task 0110): outbound addresses limited, checked again after the name is resolved.
            com.securedoc.platform.application.integration.OutboundAddressRule.check(c.endpoint(), c.allowedHosts(), resolver)
                    .ifPresent(refusal -> { throw new AddressRefused(); });
            String baseText = c.endpoint().endsWith("/") ? c.endpoint().substring(0, c.endpoint().length()-1) : c.endpoint();
            return URI.create(baseText + relativePath);
        } catch (AddressRefused refused) {
            throw technical("POLL_CONFIGURATION_ERROR", "Polling endpoint is not allowed", null);
        } catch (RuntimeException e) { throw technical("POLL_CONFIGURATION_ERROR", "Polling endpoint is invalid", e); }
    }

    /** Test seam (task 0145): how host names are resolved for the address rule; the system resolver outside tests. */
    static volatile com.securedoc.platform.application.integration.OutboundAddressRule.Resolver resolver =
            com.securedoc.platform.application.integration.OutboundAddressRule.SYSTEM;

    private static final class AddressRefused extends RuntimeException {
        AddressRefused() { super(null, null, false, false); }
    }

    /** Task 0309: a token from the connection's token address; only platform-core's code is kept on a failure. */
    private String token(IntegrationConnection c, String secret) {
        if (tokens == null) throw technical("POLL_AUTH_CONFIGURATION_UNSUPPORTED",
                "OAuth 2.0 sign-in needs the app's outbound rules, which this process does not have", null);
        try {
            return tokens.bearer(c, secret);
        } catch (PollingTokens.NoToken e) {
            throw technical(e.failure().unavailable() ? "POLL_TOKEN_UNAVAILABLE" : "POLL_TOKEN_REFUSED",
                    "The token address gave no token: " + e.failure().code().name(), null);
        }
    }

    private <T> HttpResponse<T> send(HttpRequest req, HttpResponse.BodyHandler<T> handler, IntegrationConnection connection) {
        try {
            HttpResponse<T> response = clientFor(connection).send(req, handler);
            // Task 0309: the source refused the token; the next attempt fetches a new one (this one fails as before).
            if (response != null && response.statusCode() == 401 && tokens != null
                    && connection.authenticationType() == IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS) {
                tokens.refused(connection);
            }
            return response;
        }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw technical("POLL_INTERRUPTED", "Polling request was interrupted", e); }
        catch (IOException e) {
            // Task 0309: a secure connection that failed while presenting a certificate: most often the source refused it.
            if (connection.presentsClientCertificate()
                    && com.securedoc.platform.infrastructure.certificates.ConnectionCertificates.handshakeFailed(e)) {
                throw technical("POLL_CERTIFICATE_REFUSED", "The source refused the client certificate", null);
            }
            throw technical("POLL_SOURCE_UNAVAILABLE", "Polling source is unavailable", e);
        }
    }
    private record Answer(int statusCode, String body) {}

    /** Hardening (task 0110): the answer is read up to the limit; a larger one is refused (LV-INT-045) and not kept. */
    private Answer answer(HttpRequest request, IntegrationConnection connection) {
        return read(send(request, HttpResponse.BodyHandlers.ofInputStream(), connection));
    }

    private Answer read(HttpResponse<InputStream> response) {
        byte[] bytes;
        try (InputStream in = response.body()) {
            bytes = in.readNBytes(maxAnswerBytes + 1);
        } catch (IOException e) {
            throw technical("POLL_SOURCE_UNAVAILABLE", "Polling source is unavailable", e);
        }
        if (bytes.length > maxAnswerBytes) {
            throw technical("POLL_RESPONSE_TOO_LARGE", "Polling source answer exceeds the configured size limit", null);
        }
        return new Answer(response.statusCode(), new String(bytes, StandardCharsets.UTF_8));
    }
    private void require2xx(int status, String category) { if (status < 200 || status >= 300) throw technical(category, "Polling source returned HTTP " + status, null); }
    private RuntimeException technical(String category, String detail, Throwable cause) {
        return cause == null ? new PollingSourceException(category, detail) : new PollingSourceException(category, detail, cause);
    }
    private static String enc(String v){return URLEncoder.encode(Objects.requireNonNull(v), StandardCharsets.UTF_8).replace("+", "%20");}

    private record DiscoveryEnvelope(List<SourcePackage> items) {}
    private record SourcePackage(String externalSourcePackageId, String sourceRevision, Boolean retry,
                                 @tools.jackson.databind.annotation.JsonDeserialize(contentUsing = com.securedoc.platform.infrastructure.casefields.CaseFieldJson.class)
                                 Map<String,String> businessIdentifiers, Map<String,String> metadata, List<SourceDocument> documents,
                                 tools.jackson.databind.JsonNode caseSensitivityLevel,
                                 tools.jackson.databind.JsonNode priority) {}
    private record SourceDocument(String externalSourceDocumentId, String fileName, String sha256,
                                  tools.jackson.databind.JsonNode sensitivityLevel) {}

    /** Task 0021: a level as the source sent it; never refused here (an unknown one is taken as Standard later). */
    private static String sentLevel(tools.jackson.databind.JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) return null;
        return value.isString() ? value.stringValue() : value.toString();
    }

    private static final class SealedUploadContent implements UploadContent {
        private final SealedWorkFile file; private final long length;
        private SealedUploadContent(SealedWorkFile file, long length){this.file=file;this.length=length;}
        @Override public InputStream openStream(){try{return file.openInput();}catch(IOException e){throw new UncheckedIOException(e);}}
        @Override public long contentLength(){return length;}
    }

}
