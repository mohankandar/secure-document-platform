package com.securedoc.platform.domain.integration;

import com.securedoc.platform.domain.document.CaseLimits;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.DateTimeException;
import java.util.Objects;

/**
 * Tenant-scoped technical integration definition.
 *
 * <p>No credential value is stored here. {@code secretReference} is an opaque deployment-managed
 * reference only and must never be returned as plaintext credential material.</p>
 */
public record IntegrationConnection(
        IntegrationConnectionId id,
        TenantId tenantId,
        String name,
        String description,
        IntegrationPurpose purpose,
        IntegrationDirection direction,
        IntegrationProviderType providerType,
        IntegrationAuthenticationType authenticationType,
        String clientPrincipal,
        String endpoint,
        String fileShareRoot,
        String secretReference,
        int timeoutSeconds,
        int retryMaxAttempts,
        int incompleteWindowHours,
        int maxDocumentsPerIntake,
        long maxPdfSizeBytes,
        int maxPdfPages,
        IntegrationPollingScheduleType pollingScheduleType,
        Integer pollingIntervalMinutes,
        LocalTime pollingLocalTime,
        String pollingTimeZone,
        Integer pollingBatchLimit,
        IntegrationAcknowledgementMode acknowledgementMode,
        boolean enabled,
        int configurationVersion,
        IntegrationHealthStatus healthStatus,
        Instant lastSuccessAt,
        Instant lastFailureAt,
        String lastFailureCategory,
        Instant createdAt,
        Instant updatedAt,
        /* Task 0087: the destination's profile and what the installation adds to it; null for every other connection. */
        DestinationSettings destination,
        /* Task 0110: host names the IT Administrator allows to be internal or plain http; by name only, never empty. */
        java.util.Set<String> allowedHosts,
        /* Task 0309: also present the connection's client certificate (mutual TLS) together with its sign-in type. */
        boolean clientCertificateAlso,
        /* Task 0310 (R14): a routed-document destination's checks (Expect: 100-continue, presence); null for the rest. */
        DerivedDeliveryChecks derivedChecks,
        /* R27-C2 (design chat 18 Dec 08:45): when IT stopped using this main destination; never used again. Null: in use. */
        Instant retiredAt) {

    public static final int DEFAULT_TIMEOUT_SECONDS = 60;
    public static final int DEFAULT_RETRY_MAX_ATTEMPTS = 2;
    public static final int MAX_TIMEOUT_SECONDS = 600;
    public static final int MAX_RETRY_ATTEMPTS = 10;
    public static final int DEFAULT_INCOMPLETE_WINDOW_HOURS = 24;
    public static final int MAX_INCOMPLETE_WINDOW_HOURS = 7 * 24;
    /**
     * Task 0039: a source can never promise more than a case holds ({@link CaseLimits}): up to 50 files per case and
     * 500 pages per file. Higher values are refused on save (LV-CFG-001). A source stored earlier with a higher value
     * is read as the cap, which is what intake already enforced.
     */
    public static final int MAX_DOCUMENTS_PER_INTAKE = CaseLimits.MAX_FILES_PER_CASE;
    public static final int DEFAULT_MAX_DOCUMENTS_PER_INTAKE = MAX_DOCUMENTS_PER_INTAKE;
    /** Task 0023 D3: the push API takes files as multipart uploads, capped at 50 MB (spring.servlet.multipart.max-file-size), so the default promises no more. */
    public static final long DEFAULT_MAX_PDF_SIZE_BYTES = 50L * 1024L * 1024L;
    public static final long MAX_PDF_SIZE_BYTES = 2L * 1024L * 1024L * 1024L;
    public static final int MAX_PDF_PAGES = CaseLimits.MAX_PAGES_PER_FILE;
    public static final int DEFAULT_MAX_PDF_PAGES = MAX_PDF_PAGES;
    public static final int DEFAULT_POLLING_INTERVAL_MINUTES = 60;
    public static final int MIN_POLLING_INTERVAL_MINUTES = 5;
    public static final int MAX_POLLING_INTERVAL_MINUTES = 24 * 60;
    public static final int DEFAULT_POLLING_BATCH_LIMIT = 100;
    public static final int MAX_POLLING_BATCH_LIMIT = 1000;

    public IntegrationConnection {
        Objects.requireNonNull(id, "Integration connection id is required");
        Objects.requireNonNull(tenantId, "Tenant id is required");
        name = requireText(name, "Integration connection name", 120);
        description = normalizeOptional(description, 500);
        Objects.requireNonNull(purpose, "Integration purpose is required");
        Objects.requireNonNull(direction, "Integration direction is required");
        Objects.requireNonNull(providerType, "Integration provider type is required");
        Objects.requireNonNull(authenticationType, "Integration authentication type is required");
        clientPrincipal = normalizeOptional(clientPrincipal, 255);
        endpoint = normalizeOptional(endpoint, 1000);
        fileShareRoot = normalizeOptional(fileShareRoot, 1000);
        secretReference = normalizeOptional(secretReference, 500);
        if (timeoutSeconds < 1 || timeoutSeconds > MAX_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException("Integration timeout must be between 1 and " + MAX_TIMEOUT_SECONDS + " seconds");
        }
        if (retryMaxAttempts < 0 || retryMaxAttempts > MAX_RETRY_ATTEMPTS) {
            throw new IllegalArgumentException("Integration retry attempts must be between 0 and " + MAX_RETRY_ATTEMPTS);
        }
        if (incompleteWindowHours < 1 || incompleteWindowHours > MAX_INCOMPLETE_WINDOW_HOURS) {
            throw new IllegalArgumentException("Incomplete intake window must be between 1 and " + MAX_INCOMPLETE_WINDOW_HOURS + " hours");
        }
        // Task 0039: a source stored before the cap with a higher value is read as the cap (no migration). Saving a
        // higher value is refused in create and updateConfiguration, before this point.
        if (maxDocumentsPerIntake > MAX_DOCUMENTS_PER_INTAKE) maxDocumentsPerIntake = MAX_DOCUMENTS_PER_INTAKE;
        if (maxPdfPages > MAX_PDF_PAGES) maxPdfPages = MAX_PDF_PAGES;
        if (maxDocumentsPerIntake < 1 || maxDocumentsPerIntake > MAX_DOCUMENTS_PER_INTAKE) {
            throw new IllegalArgumentException("Maximum documents per intake must be between 1 and " + MAX_DOCUMENTS_PER_INTAKE);
        }
        if (providerType == IntegrationProviderType.SCANNER && maxDocumentsPerIntake != 1) {
            throw new IllegalArgumentException("SCANNER intake requires exactly one consolidated PDF per intake");
        }
        if (maxPdfSizeBytes < 1 || maxPdfSizeBytes > MAX_PDF_SIZE_BYTES) {
            throw new IllegalArgumentException("Maximum PDF size must be between 1 and " + MAX_PDF_SIZE_BYTES + " bytes");
        }
        if (maxPdfPages < 1 || maxPdfPages > MAX_PDF_PAGES) {
            throw new IllegalArgumentException("Maximum PDF pages must be between 1 and " + MAX_PDF_PAGES);
        }
        pollingTimeZone = normalizeOptional(pollingTimeZone, 80);
        validatePollingSchedule(purpose, direction, providerType, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime, pollingTimeZone, pollingBatchLimit);
        Objects.requireNonNull(acknowledgementMode, "Integration acknowledgement mode is required");
        if (configurationVersion < 1) throw new IllegalArgumentException("Configuration version must be >= 1");
        Objects.requireNonNull(healthStatus, "Integration health status is required");
        lastFailureCategory = normalizeOptional(lastFailureCategory, 120);
        Objects.requireNonNull(createdAt, "Created time is required");
        Objects.requireNonNull(updatedAt, "Updated time is required");
        validateCompatibility(purpose, direction, providerType, authenticationType, clientPrincipal, endpoint, fileShareRoot,
                secretReference, acknowledgementMode, enabled);
        allowedHosts = allowedHosts == null ? java.util.Set.of() : allowedHosts.stream()
                .filter(java.util.Objects::nonNull).map(h -> h.trim().toLowerCase(java.util.Locale.ROOT))
                .filter(h -> !h.isEmpty()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        validateDestination(purpose, authenticationType, destination);
        if (destination != null && providerType == IntegrationProviderType.FILE_SHARE) {
            throw new IllegalArgumentException("A folder destination has no destination profile settings");
        }
        validateClientCertificate(direction, providerType, authenticationType, clientCertificateAlso);
        if (retiredAt != null && (enabled || purpose != IntegrationPurpose.DOCUMENT_STORE_DELIVERY)) {
            throw new IllegalArgumentException("Only a main destination is retired, and a retired one is never switched on");
        }
        if (derivedChecks != null && (purpose != IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY || providerType != IntegrationProviderType.HTTP_API)) {
            throw new IllegalArgumentException("Only a routed-document destination over HTTP has delivery checks");
        }
    }

    /** Before R27-C2: not retired. */
    public IntegrationConnection(IntegrationConnectionId id, TenantId tenantId, String name, String description,
                                 IntegrationPurpose purpose, IntegrationDirection direction, IntegrationProviderType providerType,
                                 IntegrationAuthenticationType authenticationType, String clientPrincipal, String endpoint,
                                 String fileShareRoot, String secretReference, int timeoutSeconds, int retryMaxAttempts,
                                 int incompleteWindowHours, int maxDocumentsPerIntake, long maxPdfSizeBytes, int maxPdfPages,
                                 IntegrationPollingScheduleType pollingScheduleType, Integer pollingIntervalMinutes,
                                 LocalTime pollingLocalTime, String pollingTimeZone, Integer pollingBatchLimit,
                                 IntegrationAcknowledgementMode acknowledgementMode, boolean enabled, int configurationVersion,
                                 IntegrationHealthStatus healthStatus, Instant lastSuccessAt, Instant lastFailureAt,
                                 String lastFailureCategory, Instant createdAt, Instant updatedAt,
                                 DestinationSettings destination, java.util.Set<String> allowedHosts,
                                 boolean clientCertificateAlso, DerivedDeliveryChecks derivedChecks) {
        this(id, tenantId, name, description, purpose, direction, providerType, authenticationType, clientPrincipal, endpoint,
                fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours, maxDocumentsPerIntake,
                maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime, pollingTimeZone,
                pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt, lastFailureAt,
                lastFailureCategory, createdAt, updatedAt, destination, allowedHosts, clientCertificateAlso, derivedChecks, null);
    }

    /** R27-C2: whether IT stopped using this main destination (never used again, kept for history). */
    public boolean isRetired() {
        return retiredAt != null;
    }

    /**
     * R27-C2 (design chat 18 Dec 08:45): IT stops using this main destination. Only a switched-off one, once: it is
     * never switched on again (IT adds a new one instead).
     */
    public IntegrationConnection retire(Instant now) {
        if (!isMainDestination()) throw new IllegalArgumentException("Only a main destination is retired");
        if (enabled) throw new IllegalStateException("Switch the main destination off before it is retired");
        if (retiredAt != null) throw new IllegalStateException("The main destination is retired already");
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType, authenticationType,
                clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours,
                maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime,
                pollingTimeZone, pollingBatchLimit, acknowledgementMode, false, configurationVersion + 1, healthStatus, lastSuccessAt,
                lastFailureAt, lastFailureCategory, createdAt, now, destination, allowedHosts, clientCertificateAlso, derivedChecks, now);
    }

    /** Before tasks 0309 and 0310: no client certificate together with the sign-in type, no routed-document delivery checks. */
    public IntegrationConnection(IntegrationConnectionId id, TenantId tenantId, String name, String description,
                                 IntegrationPurpose purpose, IntegrationDirection direction, IntegrationProviderType providerType,
                                 IntegrationAuthenticationType authenticationType, String clientPrincipal, String endpoint,
                                 String fileShareRoot, String secretReference, int timeoutSeconds, int retryMaxAttempts,
                                 int incompleteWindowHours, int maxDocumentsPerIntake, long maxPdfSizeBytes, int maxPdfPages,
                                 IntegrationPollingScheduleType pollingScheduleType, Integer pollingIntervalMinutes,
                                 LocalTime pollingLocalTime, String pollingTimeZone, Integer pollingBatchLimit,
                                 IntegrationAcknowledgementMode acknowledgementMode, boolean enabled, int configurationVersion,
                                 IntegrationHealthStatus healthStatus, Instant lastSuccessAt, Instant lastFailureAt,
                                 String lastFailureCategory, Instant createdAt, Instant updatedAt,
                                 DestinationSettings destination, java.util.Set<String> allowedHosts) {
        this(id, tenantId, name, description, purpose, direction, providerType, authenticationType, clientPrincipal, endpoint,
                fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours, maxDocumentsPerIntake,
                maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime, pollingTimeZone,
                pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt, lastFailureAt,
                lastFailureCategory, createdAt, updatedAt, destination, allowedHosts, false, null);
    }

    /** Task 0309: the same connection, also presenting its client certificate or not (checked again). */
    public IntegrationConnection withClientCertificateAlso(boolean also) {
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType, authenticationType,
                clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours,
                maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime,
                pollingTimeZone, pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt,
                lastFailureAt, lastFailureCategory, createdAt, updatedAt, destination, allowedHosts, also, derivedChecks, retiredAt);
    }

    /** Task 0310: the same connection with these routed-document delivery checks (null: none). */
    public IntegrationConnection withDerivedChecks(DerivedDeliveryChecks checks) {
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType, authenticationType,
                clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours,
                maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime,
                pollingTimeZone, pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt,
                lastFailureAt, lastFailureCategory, createdAt, updatedAt, destination, allowedHosts, clientCertificateAlso, checks, retiredAt);
    }

    /** Task 0309: whether a call presents a client certificate: certificate only (MTLS), or with the sign-in type. */
    public boolean presentsClientCertificate() {
        boolean outboundHttp = direction == IntegrationDirection.OUTBOUND && providerType == IntegrationProviderType.HTTP_API;
        return outboundHttp && (authenticationType == IntegrationAuthenticationType.MTLS || clientCertificateAlso);
    }

    /**
     * Task 0309: LexaVault presents a client certificate only to a destination or a source it calls (an outbound HTTP
     * connection). "Also" sits beside a sign-in type that is not NONE: a certificate alone is MTLS.
     */
    private static void validateClientCertificate(IntegrationDirection direction, IntegrationProviderType providerType,
                                                  IntegrationAuthenticationType authenticationType, boolean also) {
        boolean outboundHttp = direction == IntegrationDirection.OUTBOUND && providerType == IntegrationProviderType.HTTP_API;
        // MTLS on an inbound connection keeps its meaning from before (0309b: the proxy checks the sender's certificate).
        if (also && !outboundHttp) {
            throw new IllegalArgumentException("A client certificate is presented only on a connection LexaVault calls over HTTP");
        }
        if (also && (authenticationType == IntegrationAuthenticationType.NONE
                || authenticationType == IntegrationAuthenticationType.MTLS)) {
            throw new IllegalArgumentException("'Also present a client certificate' goes with another sign-in type; a certificate alone is MTLS");
        }
    }

    /** Before task 0110: no host allowed to be internal. */
    public IntegrationConnection(IntegrationConnectionId id, TenantId tenantId, String name, String description,
                                 IntegrationPurpose purpose, IntegrationDirection direction, IntegrationProviderType providerType,
                                 IntegrationAuthenticationType authenticationType, String clientPrincipal, String endpoint,
                                 String fileShareRoot, String secretReference, int timeoutSeconds, int retryMaxAttempts,
                                 int incompleteWindowHours, int maxDocumentsPerIntake, long maxPdfSizeBytes, int maxPdfPages,
                                 IntegrationPollingScheduleType pollingScheduleType, Integer pollingIntervalMinutes,
                                 LocalTime pollingLocalTime, String pollingTimeZone, Integer pollingBatchLimit,
                                 IntegrationAcknowledgementMode acknowledgementMode, boolean enabled, int configurationVersion,
                                 IntegrationHealthStatus healthStatus, Instant lastSuccessAt, Instant lastFailureAt,
                                 String lastFailureCategory, Instant createdAt, Instant updatedAt,
                                 DestinationSettings destination) {
        this(id, tenantId, name, description, purpose, direction, providerType, authenticationType, clientPrincipal, endpoint,
                fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours, maxDocumentsPerIntake,
                maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime, pollingTimeZone,
                pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt, lastFailureAt,
                lastFailureCategory, createdAt, updatedAt, destination, java.util.Set.of());
    }

    /** Task 0110: the same connection with these allowed host names. */
    public IntegrationConnection withAllowedHosts(java.util.Set<String> hosts) {
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType, authenticationType,
                clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours,
                maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime,
                pollingTimeZone, pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt,
                lastFailureAt, lastFailureCategory, createdAt, updatedAt, destination, hosts, clientCertificateAlso, derivedChecks, retiredAt);
    }

    /** Without destination settings (every connection that is not a document store's). */
    public IntegrationConnection(IntegrationConnectionId id, TenantId tenantId, String name, String description,
                                 IntegrationPurpose purpose, IntegrationDirection direction, IntegrationProviderType providerType,
                                 IntegrationAuthenticationType authenticationType, String clientPrincipal, String endpoint,
                                 String fileShareRoot, String secretReference, int timeoutSeconds, int retryMaxAttempts,
                                 int incompleteWindowHours, int maxDocumentsPerIntake, long maxPdfSizeBytes, int maxPdfPages,
                                 IntegrationPollingScheduleType pollingScheduleType, Integer pollingIntervalMinutes,
                                 LocalTime pollingLocalTime, String pollingTimeZone, Integer pollingBatchLimit,
                                 IntegrationAcknowledgementMode acknowledgementMode, boolean enabled, int configurationVersion,
                                 IntegrationHealthStatus healthStatus, Instant lastSuccessAt, Instant lastFailureAt,
                                 String lastFailureCategory, Instant createdAt, Instant updatedAt) {
        this(id, tenantId, name, description, purpose, direction, providerType, authenticationType, clientPrincipal, endpoint,
                fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours, maxDocumentsPerIntake,
                maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime, pollingTimeZone,
                pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt, lastFailureAt,
                lastFailureCategory, createdAt, updatedAt, null);
    }

    /** The same connection with these destination settings (checked again). */
    public IntegrationConnection withDestination(DestinationSettings settings) {
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType, authenticationType,
                clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours,
                maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime,
                pollingTimeZone, pollingBatchLimit, acknowledgementMode, enabled, configurationVersion, healthStatus, lastSuccessAt,
                lastFailureAt, lastFailureCategory, createdAt, updatedAt, settings, allowedHosts, clientCertificateAlso, derivedChecks, retiredAt);
    }

    /** R27-C2: the entity's main destination is its own folder (stored purpose {@code DOCUMENT_STORE_DELIVERY}, FILE_SHARE). */
    public boolean isMainDestinationFolder() {
        return purpose == IntegrationPurpose.DOCUMENT_STORE_DELIVERY && providerType == IntegrationProviderType.FILE_SHARE;
    }

    /** R27-C2: one of the entity's main destinations (a document store or a folder), enabled or not. */
    public boolean isMainDestination() {
        return purpose == IntegrationPurpose.DOCUMENT_STORE_DELIVERY;
    }

    private static void validateDestination(IntegrationPurpose purpose, IntegrationAuthenticationType authenticationType,
                                            DestinationSettings destination) {
        // Task 0309: a polling source keeps its OAuth 2.0 token settings there too (token address, client ID, scope).
        boolean pollingOAuth2 = purpose == IntegrationPurpose.INGESTION_SOURCE
                && authenticationType == IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS;
        if (destination != null && purpose != IntegrationPurpose.DOCUMENT_STORE_DELIVERY && !pollingOAuth2) {
            throw new IllegalArgumentException("Only a document store connection, or a polling source signing in with OAuth 2.0, has destination settings");
        }
        if (destination != null && purpose == IntegrationPurpose.DOCUMENT_STORE_DELIVERY && destination.profileFile() == null) {
            throw new IllegalArgumentException("Destination profile must be the name of a .json file in the profile folder");
        }
        if (pollingOAuth2 && destination != null) {
            if (destination.tokenAddress() == null || destination.clientId() == null) {
                throw new IllegalArgumentException("OAuth 2.0 sign-in to a source needs its token address and client ID");
            }
            if (destination.profileFile() != null || destination.sendAllFields() || !destination.fieldMapping().isEmpty()
                    || !destination.sensitiveFields().isEmpty() || !destination.levelRefusalCodes().isEmpty()
                    || !destination.settings().isEmpty()) {
                throw new IllegalArgumentException("A source's sign-in settings hold only the token address, client ID, scope and audience");
            }
        }
        if (destination != null && authenticationType == IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS
                && (destination.tokenAddress() == null || destination.clientId() == null)) {
            throw new IllegalArgumentException("OAuth 2.0 sign-in to a destination needs its token address and client ID");
        }
        if (destination != null && authenticationType == IntegrationAuthenticationType.BASIC && destination.clientId() == null) {
            throw new IllegalArgumentException("Basic sign-in to a destination needs its user name");
        }
    }

    public static IntegrationConnection create(
            TenantId tenantId, String name, String description, IntegrationPurpose purpose,
            IntegrationDirection direction, IntegrationProviderType providerType,
            IntegrationAuthenticationType authenticationType, String clientPrincipal, String endpoint, String fileShareRoot,
            String secretReference, Integer timeoutSeconds, Integer retryMaxAttempts, Integer incompleteWindowHours,
            Integer maxDocumentsPerIntake, Long maxPdfSizeBytes, Integer maxPdfPages,
            IntegrationAcknowledgementMode acknowledgementMode, boolean enabled, Instant now) {
        return create(tenantId, name, description, purpose, direction, providerType, authenticationType, clientPrincipal, endpoint,
                fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours, maxDocumentsPerIntake,
                maxPdfSizeBytes, maxPdfPages, null, null, null, null, null, acknowledgementMode, enabled, now);
    }

    public static IntegrationConnection create(
            TenantId tenantId, String name, String description, IntegrationPurpose purpose,
            IntegrationDirection direction, IntegrationProviderType providerType,
            IntegrationAuthenticationType authenticationType, String clientPrincipal, String endpoint, String fileShareRoot,
            String secretReference, Integer timeoutSeconds, Integer retryMaxAttempts, Integer incompleteWindowHours,
            Integer maxDocumentsPerIntake, Long maxPdfSizeBytes, Integer maxPdfPages,
            IntegrationPollingScheduleType pollingScheduleType, Integer pollingIntervalMinutes, LocalTime pollingLocalTime,
            String pollingTimeZone, Integer pollingBatchLimit,
            IntegrationAcknowledgementMode acknowledgementMode, boolean enabled, Instant now) {
        refuseAboveCaseLimits(maxDocumentsPerIntake, maxPdfPages);
        return new IntegrationConnection(
                IntegrationConnectionId.generate(), tenantId, name, description, purpose, direction, providerType,
                authenticationType, clientPrincipal, endpoint, fileShareRoot, secretReference,
                timeoutSeconds == null ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds,
                retryMaxAttempts == null ? DEFAULT_RETRY_MAX_ATTEMPTS : retryMaxAttempts,
                incompleteWindowHours == null ? DEFAULT_INCOMPLETE_WINDOW_HOURS : incompleteWindowHours,
                maxDocumentsPerIntake == null
                        ? (providerType == IntegrationProviderType.SCANNER ? 1 : DEFAULT_MAX_DOCUMENTS_PER_INTAKE)
                        : maxDocumentsPerIntake,
                maxPdfSizeBytes == null
                        ? (providerType == IntegrationProviderType.SCANNER ? MAX_PDF_SIZE_BYTES : DEFAULT_MAX_PDF_SIZE_BYTES)
                        : maxPdfSizeBytes,
                maxPdfPages == null
                        ? (providerType == IntegrationProviderType.SCANNER ? MAX_PDF_PAGES : DEFAULT_MAX_PDF_PAGES)
                        : maxPdfPages,
                pollingScheduleType, pollingIntervalMinutes, pollingLocalTime, pollingTimeZone, pollingBatchLimit,
                acknowledgementMode == null ? IntegrationAcknowledgementMode.NONE : acknowledgementMode,
                enabled, 1, enabled ? IntegrationHealthStatus.UNKNOWN : IntegrationHealthStatus.DISABLED,
                null, null, null, now, now);
    }

    public IntegrationConnection updateConfiguration(
            String name, String description, IntegrationPurpose purpose, IntegrationDirection direction,
            IntegrationProviderType providerType, IntegrationAuthenticationType authenticationType,
            String clientPrincipal, String endpoint, String fileShareRoot, String newSecretReference, boolean preserveSecretReference,
            Integer timeoutSeconds, Integer retryMaxAttempts, Integer incompleteWindowHours, Integer maxDocumentsPerIntake,
            Long maxPdfSizeBytes, Integer maxPdfPages, IntegrationPollingScheduleType pollingScheduleType,
            Integer pollingIntervalMinutes, LocalTime pollingLocalTime, String pollingTimeZone, Integer pollingBatchLimit,
            IntegrationAcknowledgementMode acknowledgementMode, Instant now) {
        refuseAboveCaseLimits(maxDocumentsPerIntake, maxPdfPages);
        String effectiveSecretReference = preserveSecretReference ? secretReference : newSecretReference;
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType,
                authenticationType, clientPrincipal, endpoint, fileShareRoot, effectiveSecretReference,
                timeoutSeconds == null ? this.timeoutSeconds : timeoutSeconds,
                retryMaxAttempts == null ? this.retryMaxAttempts : retryMaxAttempts,
                incompleteWindowHours == null ? this.incompleteWindowHours : incompleteWindowHours,
                maxDocumentsPerIntake == null ? this.maxDocumentsPerIntake : maxDocumentsPerIntake,
                maxPdfSizeBytes == null ? this.maxPdfSizeBytes : maxPdfSizeBytes,
                maxPdfPages == null ? this.maxPdfPages : maxPdfPages,
                pollingScheduleType, pollingIntervalMinutes, pollingLocalTime, pollingTimeZone, pollingBatchLimit,
                acknowledgementMode == null ? this.acknowledgementMode : acknowledgementMode,
                enabled, configurationVersion + 1, enabled ? IntegrationHealthStatus.UNKNOWN : IntegrationHealthStatus.DISABLED,
                lastSuccessAt, lastFailureAt, lastFailureCategory, createdAt, now);
    }

    /** Task 0039: a value given on save above the case limits is refused, never quietly lowered. */
    private static void refuseAboveCaseLimits(Integer maxDocumentsPerIntake, Integer maxPdfPages) {
        if (maxDocumentsPerIntake != null && maxDocumentsPerIntake > MAX_DOCUMENTS_PER_INTAKE) {
            throw new IllegalArgumentException("Maximum documents per intake must be between 1 and "
                    + MAX_DOCUMENTS_PER_INTAKE + ": a case holds up to " + CaseLimits.MAX_FILES_PER_CASE + " files");
        }
        if (maxPdfPages != null && maxPdfPages > MAX_PDF_PAGES) {
            throw new IllegalArgumentException("Maximum PDF pages must be between 1 and " + MAX_PDF_PAGES
                    + ": a case takes files of up to " + CaseLimits.MAX_PAGES_PER_FILE + " pages");
        }
    }

    public IntegrationConnection setEnabled(boolean enabled, Instant now) {
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType,
                authenticationType, clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts,
                incompleteWindowHours, maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes,
                pollingLocalTime, pollingTimeZone, pollingBatchLimit, acknowledgementMode, enabled, configurationVersion + 1,
                enabled ? IntegrationHealthStatus.UNKNOWN : IntegrationHealthStatus.DISABLED,
                lastSuccessAt, lastFailureAt, lastFailureCategory, createdAt, now, destination, allowedHosts, clientCertificateAlso, derivedChecks, retiredAt);
    }

    public IntegrationConnection recordOperationalSuccess(Instant now) {
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType, authenticationType,
                clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours,
                maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime,
                pollingTimeZone, pollingBatchLimit, acknowledgementMode, enabled, configurationVersion,
                enabled ? IntegrationHealthStatus.HEALTHY : IntegrationHealthStatus.DISABLED, now, lastFailureAt, null, createdAt, now, destination, allowedHosts, clientCertificateAlso, derivedChecks, retiredAt);
    }

    public IntegrationConnection recordOperationalFailure(String failureCategory, Instant now) {
        return new IntegrationConnection(id, tenantId, name, description, purpose, direction, providerType, authenticationType,
                clientPrincipal, endpoint, fileShareRoot, secretReference, timeoutSeconds, retryMaxAttempts, incompleteWindowHours,
                maxDocumentsPerIntake, maxPdfSizeBytes, maxPdfPages, pollingScheduleType, pollingIntervalMinutes, pollingLocalTime,
                pollingTimeZone, pollingBatchLimit, acknowledgementMode, enabled, configurationVersion,
                enabled ? IntegrationHealthStatus.DEGRADED : IntegrationHealthStatus.DISABLED, lastSuccessAt, now, failureCategory, createdAt, now, destination, allowedHosts, clientCertificateAlso, derivedChecks, retiredAt);
    }

    public boolean pollingSource() {
        return purpose == IntegrationPurpose.INGESTION_SOURCE && direction == IntegrationDirection.OUTBOUND
                && providerType == IntegrationProviderType.HTTP_API;
    }

    public boolean secretConfigured() { return secretReference != null && !secretReference.isBlank(); }

    private static void validateCompatibility(
            IntegrationPurpose purpose, IntegrationDirection direction, IntegrationProviderType providerType,
            IntegrationAuthenticationType authenticationType, String clientPrincipal, String endpoint, String fileShareRoot,
            String secretReference, IntegrationAcknowledgementMode acknowledgementMode, boolean enabled) {
        if (providerType != IntegrationProviderType.PUSH_API && providerType != IntegrationProviderType.SCANNER && clientPrincipal != null) {
            throw new IllegalArgumentException("Authenticated client principal binding is only valid for PUSH_API or SCANNER sources");
        }

        switch (providerType) {
            case PUSH_API -> {
                if (direction != IntegrationDirection.INBOUND || purpose != IntegrationPurpose.INGESTION_SOURCE) {
                    throw new IllegalArgumentException("PUSH_API is only valid for inbound ingestion sources");
                }
                if (endpoint != null || fileShareRoot != null) {
                    throw new IllegalArgumentException("PUSH_API does not accept endpoint or file-share path configuration");
                }
                if (enabled && clientPrincipal == null) {
                    throw new IllegalArgumentException("Enabled PUSH_API source requires an authenticated client principal binding");
                }
            }
            case WATCHED_FOLDER -> {
                if (direction != IntegrationDirection.INBOUND || purpose != IntegrationPurpose.INGESTION_SOURCE) {
                    throw new IllegalArgumentException("WATCHED_FOLDER is only valid for inbound ingestion sources");
                }
                if (clientPrincipal != null) {
                    throw new IllegalArgumentException("WATCHED_FOLDER does not use an authenticated client principal binding");
                }
            }
            case SCANNER -> {
                if (direction != IntegrationDirection.INBOUND || purpose != IntegrationPurpose.INGESTION_SOURCE) {
                    throw new IllegalArgumentException("SCANNER is only valid for inbound ingestion sources");
                }
                if (endpoint != null || fileShareRoot != null) {
                    throw new IllegalArgumentException("SCANNER does not accept endpoint or file-share path configuration");
                }
                if (acknowledgementMode != IntegrationAcknowledgementMode.NONE) {
                    throw new IllegalArgumentException("SCANNER source uses LexaVault intake reconciliation and must not configure a separate acknowledgement mode");
                }
                if (enabled && clientPrincipal == null) {
                    throw new IllegalArgumentException("Enabled SCANNER source requires an authenticated client principal binding");
                }
            }
            case HTTP_API -> {
                if (direction != IntegrationDirection.OUTBOUND) {
                    throw new IllegalArgumentException("HTTP_API connections must be outbound from LexaVault");
                }
                if (endpoint == null) throw new IllegalArgumentException("HTTP_API endpoint is required");
                if (fileShareRoot != null) throw new IllegalArgumentException("HTTP_API connection cannot define a file-share root");
                if (purpose == IntegrationPurpose.INGESTION_SOURCE
                        && acknowledgementMode != IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK) {
                    throw new IllegalArgumentException("Polling HTTP ingestion sources must use source-pickup acknowledgement");
                }
            }
            case FILE_SHARE -> {
                // R27-C2: also an entity's main destination (its own folder), besides a split destination.
                if (direction != IntegrationDirection.OUTBOUND || (purpose != IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY
                        && purpose != IntegrationPurpose.DOCUMENT_STORE_DELIVERY)) {
                    throw new IllegalArgumentException("FILE_SHARE is only valid for outbound delivery (main destination or split)");
                }
                if (fileShareRoot == null) throw new IllegalArgumentException("FILE_SHARE root path is required");
                if (endpoint != null) throw new IllegalArgumentException("FILE_SHARE connection cannot define an HTTP endpoint");
                if (authenticationType != IntegrationAuthenticationType.NONE) {
                    throw new IllegalArgumentException("FILE_SHARE authentication is provided by the deployment/service identity in V1");
                }
            }
        }

        if (purpose == IntegrationPurpose.DOCUMENT_STORE_DELIVERY && providerType != IntegrationProviderType.HTTP_API
                && providerType != IntegrationProviderType.FILE_SHARE) {
            throw new IllegalArgumentException("A main destination is a document store (HTTP_API) or a folder (FILE_SHARE)");
        }
        if (purpose == IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY
                && providerType != IntegrationProviderType.HTTP_API
                && providerType != IntegrationProviderType.FILE_SHARE) {
            throw new IllegalArgumentException("Derived-document delivery requires HTTP_API or FILE_SHARE provider");
        }
        if (purpose == IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY
                && providerType == IntegrationProviderType.HTTP_API
                && acknowledgementMode != IntegrationAcknowledgementMode.DESTINATION_RECEIPT) {
            throw new IllegalArgumentException("Derived HTTP delivery must use destination-receipt acknowledgement");
        }
        if (purpose == IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY
                && providerType == IntegrationProviderType.HTTP_API
                && authenticationType == IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS) {
            throw new IllegalArgumentException("Derived HTTP delivery supports NONE, BASIC, API_KEY, JWT or MTLS (client certificate) sign-in");
        }
        // Task 0309: a certificate alone (MTLS) names no secret here; its keystore and password are the certificate's own.
        if (direction == IntegrationDirection.OUTBOUND && authenticationType != IntegrationAuthenticationType.NONE
                && authenticationType != IntegrationAuthenticationType.MTLS && enabled
                && (secretReference == null || secretReference.isBlank())) {
            throw new IllegalArgumentException("Enabled authenticated outbound integration requires a protected secret reference");
        }
        if (providerType == IntegrationProviderType.FILE_SHARE
                && acknowledgementMode != IntegrationAcknowledgementMode.DURABLE_FILE_WRITE) {
            throw new IllegalArgumentException("FILE_SHARE delivery must use durable-file-write acknowledgement");
        }
        if (purpose == IntegrationPurpose.DOCUMENT_STORE_DELIVERY && providerType == IntegrationProviderType.HTTP_API
                && acknowledgementMode != IntegrationAcknowledgementMode.SUBMISSION_ACK) {
            throw new IllegalArgumentException("Document store delivery must use submission acknowledgement");
        }
    }

    private static void validatePollingSchedule(IntegrationPurpose purpose, IntegrationDirection direction,
                                                IntegrationProviderType providerType, IntegrationPollingScheduleType scheduleType,
                                                Integer intervalMinutes, LocalTime localTime, String timeZone, Integer batchLimit) {
        boolean pollingSource = purpose == IntegrationPurpose.INGESTION_SOURCE
                && direction == IntegrationDirection.OUTBOUND && providerType == IntegrationProviderType.HTTP_API;
        if (!pollingSource) {
            if (scheduleType != null || intervalMinutes != null || localTime != null || timeZone != null || batchLimit != null) {
                throw new IllegalArgumentException("Polling schedule configuration is only valid for outbound HTTP ingestion sources");
            }
            return;
        }
        if (scheduleType == null) throw new IllegalArgumentException("Polling schedule type is required for polling sources");
        int effectiveBatchLimit = batchLimit == null ? DEFAULT_POLLING_BATCH_LIMIT : batchLimit;
        if (effectiveBatchLimit < 1 || effectiveBatchLimit > MAX_POLLING_BATCH_LIMIT) {
            throw new IllegalArgumentException("Polling batch limit must be between 1 and " + MAX_POLLING_BATCH_LIMIT);
        }
        if (scheduleType == IntegrationPollingScheduleType.INTERVAL) {
            int effectiveInterval = intervalMinutes == null ? DEFAULT_POLLING_INTERVAL_MINUTES : intervalMinutes;
            if (effectiveInterval < MIN_POLLING_INTERVAL_MINUTES || effectiveInterval > MAX_POLLING_INTERVAL_MINUTES) {
                throw new IllegalArgumentException("Polling interval must be between " + MIN_POLLING_INTERVAL_MINUTES + " and " + MAX_POLLING_INTERVAL_MINUTES + " minutes");
            }
            if (localTime != null || timeZone != null) {
                throw new IllegalArgumentException("Interval polling does not use local time or time zone");
            }
        } else if (scheduleType == IntegrationPollingScheduleType.DAILY) {
            if (localTime == null) throw new IllegalArgumentException("Daily polling requires a local time");
            // Task 0058: without a zone of its own the schedule follows the entity's (checked where the entity is known).
            try { if (timeZone != null) ZoneId.of(timeZone); } catch (DateTimeException e) {
                throw new IllegalArgumentException("Polling time zone must be a valid IANA time zone");
            }
            if (intervalMinutes != null) throw new IllegalArgumentException("Daily polling does not use an interval");
        }
    }

    private static String requireText(String value, String label, int maxLength) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(label + " is required");
        String normalized = value.trim();
        if (normalized.length() > maxLength) throw new IllegalArgumentException(label + " exceeds " + maxLength + " characters");
        return normalized;
    }

    private static String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        if (normalized.length() > maxLength) throw new IllegalArgumentException("Value exceeds " + maxLength + " characters");
        return normalized;
    }
}
