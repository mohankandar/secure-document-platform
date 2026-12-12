package com.securedoc.platform.api.integration;

public record IntegrationConnectionRequest(
        String name,
        String description,
        String purpose,
        String direction,
        String providerType,
        String authenticationType,
        String clientPrincipal,
        String endpoint,
        String fileShareRoot,
        String secretReference,
        Boolean clearSecretReference,
        Integer timeoutSeconds,
        Integer retryMaxAttempts,
        Integer incompleteWindowHours,
        Integer maxDocumentsPerIntake,
        Long maxPdfSizeBytes,
        Integer maxPdfPages,
        String pollingScheduleType,
        Integer pollingIntervalMinutes,
        String pollingLocalTime,
        String pollingTimeZone,
        Integer pollingBatchLimit,
        String acknowledgementMode,
        Boolean enabled,
        com.securedoc.platform.domain.integration.DestinationSettings destination,
        /* Task 0110: host names allowed to be internal or plain http (by name only). */
        java.util.Set<String> allowedHosts,
        /* Task 0309: also present the client certificate with the sign-in type; null keeps the stored choice. */
        Boolean clientCertificateAlso,
        /* Task 0310: a routed-document destination's checks (Expect: 100-continue, presence check); null otherwise. */
        com.securedoc.platform.domain.integration.DerivedDeliveryChecks derivedChecks) {
}
