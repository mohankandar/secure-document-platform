package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.intake.polling.PollingSourceDocument;
import com.securedoc.platform.application.intake.polling.PollingSourcePackage;
import com.securedoc.platform.application.intake.polling.RetrievedPollingDocument;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.util.List;

/** Connector abstraction for LexaVault-owned pull/poll ingestion. */
public interface PollingSourcePort {
    List<PollingSourcePackage> discoverAvailable(IntegrationConnection connection, int limit);
    RetrievedPollingDocument retrieveDocument(IntegrationConnection connection, PollingSourcePackage sourcePackage,
                                               PollingSourceDocument document);
    String acknowledgeReceived(IntegrationConnection connection, PollingSourcePackage sourcePackage, int attemptNumber);

    /**
     * Task 0308: one contract's package from a migration source ({@code GET /lexavault/v1/contracts/{n}/documents}), in
     * the same shape as a pickup; empty when the source has no such contract. A busy source (429, 503) throws
     * {@link com.securedoc.platform.application.intake.polling.PollingSourceBusyException}.
     */
    default java.util.Optional<PollingSourcePackage> findContract(IntegrationConnection connection, String contractNumber) {
        throw new com.securedoc.platform.application.intake.polling.PollingSourceException("POLL_CONFIGURATION_ERROR",
                "This source can't be asked for one contract");
    }
}
