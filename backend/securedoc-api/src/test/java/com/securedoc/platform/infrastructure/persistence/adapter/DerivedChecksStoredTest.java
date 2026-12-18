package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.infrastructure.persistence.entity.IntegrationConnectionEntity;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataIntegrationConnectionRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Task 0310 (R14): a routed web destination's checks are kept in the connection's existing {@code destination_settings}
 * column (no schema change) and read back as they were; a document store's settings are read as before.
 */
class DerivedChecksStoredTest {

    @Test
    void aRoutedDestinationsChecksAreStoredAndReadBack() {
        AtomicReference<IntegrationConnectionEntity> row = new AtomicReference<>();
        SpringDataIntegrationConnectionRepository repository = mock(SpringDataIntegrationConnectionRepository.class);
        when(repository.findById(any())).thenAnswer(call -> Optional.ofNullable(row.get()));
        when(repository.save(any())).thenAnswer(call -> { row.set(call.getArgument(0)); return call.getArgument(0); });
        when(repository.findByIdAndTenantId(any(), any())).thenAnswer(call -> Optional.ofNullable(row.get()));
        var adapter = new JpaIntegrationConnectionRepositoryAdapter(repository);

        TenantId tenant = TenantId.generate();
        var checks = new DerivedDeliveryChecks(true,
                new DerivedDeliveryChecks.PresenceCheck("HEAD", "/documents/{sourceDerivedDocumentId}", List.of(200, 204), List.of(404)));
        IntegrationConnection routed = IntegrationConnection.create(tenant, "Title pages", null,
                IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
                IntegrationAuthenticationType.NONE, null, "https://titles.example.test/in", null, null, 5, 1, 24, 10, 10_000_000L, 100,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now()).withDerivedChecks(checks);
        adapter.save(routed);

        assertTrue(row.get().getDestinationSettings().contains("\"derivedChecks\""), "kept in the existing column, wrapped");
        IntegrationConnection read = adapter.findByTenantIdAndId(tenant, routed.id()).orElseThrow();
        assertEquals(checks, read.derivedChecks());
        assertNull(read.destination());

        adapter.save(read.withDerivedChecks(null));
        assertNull(row.get().getDestinationSettings(), "none: nothing stored");
        assertNull(adapter.findByTenantIdAndId(tenant, routed.id()).orElseThrow().derivedChecks());
    }

    /** R27-C2: a retired main destination's time is stored in {@code retired_at} and read back; null while in use. */
    @Test
    void aRetiredMainDestinationIsStoredAndReadBackRetired() {
        AtomicReference<IntegrationConnectionEntity> row = new AtomicReference<>();
        SpringDataIntegrationConnectionRepository repository = mock(SpringDataIntegrationConnectionRepository.class);
        when(repository.findById(any())).thenAnswer(call -> Optional.ofNullable(row.get()));
        when(repository.save(any())).thenAnswer(call -> { row.set(call.getArgument(0)); return call.getArgument(0); });
        when(repository.findByIdAndTenantId(any(), any())).thenAnswer(call -> Optional.ofNullable(row.get()));
        var adapter = new JpaIntegrationConnectionRepositoryAdapter(repository);
        TenantId tenant = TenantId.generate();
        IntegrationConnection folder = IntegrationConnection.create(tenant, "Own folder", null,
                IntegrationPurpose.DOCUMENT_STORE_DELIVERY, IntegrationDirection.OUTBOUND, IntegrationProviderType.FILE_SHARE,
                IntegrationAuthenticationType.NONE, null, null, "/share/entity-a", null, 60, 2, 24, 50, 262144000L, 500,
                IntegrationAcknowledgementMode.DURABLE_FILE_WRITE, false, Instant.now());
        adapter.save(folder);
        assertNull(row.get().getRetiredAt());
        assertFalse(adapter.findByTenantIdAndId(tenant, folder.id()).orElseThrow().isRetired());

        Instant at = Instant.parse("2026-12-18T09:00:00Z");
        adapter.save(folder.retire(at));
        assertEquals(at, row.get().getRetiredAt());
        IntegrationConnection read = adapter.findByTenantIdAndId(tenant, folder.id()).orElseThrow();
        assertEquals(at, read.retiredAt());
        assertTrue(read.isMainDestinationFolder());
    }
}
