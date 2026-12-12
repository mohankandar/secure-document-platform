package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.footprint.CaseFootprintRecorder;
import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.domain.routing.DerivedDelivery;
import com.securedoc.platform.domain.routing.DerivedDeliveryStatus;
import com.securedoc.platform.domain.routing.RoutingRule;
import com.securedoc.platform.domain.vo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Task 0311: a routed document's footprint rows. SPLIT_DELIVERED with the destination's receipt (or "found on check",
 * or how a person reconciled it), DELIVERY_UNCONFIRMED for a maybe; each with the delivery's own state change in one
 * transaction. Made-up values only.
 */
class SplitFootprintTest {
    private TenantId tenant;
    private DocumentPackage pkg;
    private DerivedDelivery delivery;
    private DerivedDestinationDeliveryPort port;
    private DerivedDeliveryService service;
    private final List<FootprintEvent> written = new ArrayList<>();
    private final AtomicInteger transactions = new AtomicInteger();

    @BeforeEach
    void setUp() {
        tenant = TenantId.generate();
        pkg = DocumentPackage.createIntake(tenant, PackageType.API_SUBMISSION, null, null, null,
                ActorId.generate(), PackageMetadata.empty(), SensitivityLevel.STANDARD);
        Document source = Document.create(tenant, pkg.id(), FileName.of("source.pdf"), MimeType.pdf(), 10,
                Checksum.sha256("a".repeat(64)), DocumentType.PDF, SensitivityLevel.STANDARD);
        pkg.addDocument(source);
        IntegrationConnection destination = IntegrationConnection.create(tenant, "Title pages", null,
                IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
                IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                "https://example.test/derived", null, null, 3, 0, 24, 10, 10_000_000L, 100,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
        Artifact artifact = Artifact.create(tenant, source.id(), ArtifactType.REDACTED, MimeType.pdf(), 10,
                Checksum.sha256("b".repeat(64)));
        artifact.markAvailable(ArtifactStorageReference.local("derived/test.pdf"));
        RoutingRule rule = mock(RoutingRule.class);
        when(rule.id()).thenReturn(UUID.randomUUID());
        when(rule.destinationConnectionId()).thenReturn(destination.id());
        when(rule.destinationLabel()).thenReturn("Title pages");
        delivery = DerivedDelivery.create(tenant, pkg.id(), source.id(), 1, rule, destination.configurationVersion(),
                List.of(1, 2, 3), artifact.id(), "part.pdf", Instant.now());

        DerivedDeliveryRepository deliveries = mock(DerivedDeliveryRepository.class);
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        ArtifactRepository artifacts = mock(ArtifactRepository.class);
        StoragePort storage = mock(StoragePort.class);
        PackageRepository packages = mock(PackageRepository.class);
        port = mock(DerivedDestinationDeliveryPort.class);
        when(deliveries.findByTenantIdAndId(tenant, delivery.id())).thenReturn(Optional.of(delivery));
        when(connections.findByTenantIdAndId(tenant, destination.id())).thenReturn(Optional.of(destination));
        when(artifacts.findByIdAndTenantId(artifact.id(), tenant)).thenReturn(Optional.of(artifact));
        when(storage.retrieve(any())).thenAnswer(call -> new ByteArrayInputStream("PDF".getBytes()));
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        when(port.checkPresence(any(), any())).thenReturn(DerivedDeliveryChecks.Presence.NOT_SET_UP);
        service = new DerivedDeliveryService(deliveries, connections, artifacts, storage, port, mock(AuditService.class),
                packages).withFootprint(new CaseFootprintRecorder(written::add, null,
                Clock.fixed(Instant.parse("2026-12-11T17:00:00Z"), ZoneOffset.UTC)), work -> {
                    transactions.incrementAndGet();
                    work.run();
                });
    }

    private static TechnicalDependencyException maybe() {
        return new TechnicalDependencyException(TechnicalDependency.DELIVERY, TechnicalFailureCode.DELIVERY_IO, false,
                "no answer after the body", null).withLvCode(LvErrorCode.DLV_017);
    }

    @Test
    void aDeliveredSplitWritesItsRowWithTheReceiptInOneTransaction() {
        when(port.deliver(any(), any())).thenReturn(new DerivedDestinationDeliveryPort.DeliveryReceipt("R-889", "x"));

        service.autoSend(tenant, delivery.id(), CorrelationId.generate());

        assertEquals(DerivedDeliveryStatus.DELIVERED, delivery.status());
        assertEquals(1, transactions.get());
        FootprintEvent row = written.getFirst();
        assertEquals(FootprintEvent.Kind.SPLIT_DELIVERED, row.kind());
        assertEquals(pkg.id().value(), row.packageId());
        assertEquals(Map.of("destination", "Title pages", "pages", 3, "receipt", "R-889", "cycle", 1), row.about());
    }

    @Test
    void aMaybeWritesTheUnconfirmedRowThenAPersonsReconcileWritesTheDeliveredOne() {
        when(port.deliver(any(), any())).thenThrow(maybe());
        assertThrows(TechnicalDependencyException.class, () -> service.autoSend(tenant, delivery.id(), CorrelationId.generate()));
        assertEquals(DerivedDeliveryStatus.UNCONFIRMED, delivery.status());
        assertEquals(FootprintEvent.Kind.DELIVERY_UNCONFIRMED, written.getFirst().kind());
        assertEquals(Map.of("destination", "Title pages", "pages", 3, "cycle", 1), written.getFirst().about());

        service.reconcile(tenant, delivery.id(), DerivedDeliveryService.Reconciled.SENT_BY_HAND, ActorId.generate(),
                CorrelationId.generate());

        assertEquals(FootprintEvent.Kind.SPLIT_DELIVERED, written.get(1).kind());
        assertEquals("RECONCILED_SENT_BY_HAND", written.get(1).about().get("receipt"));
    }

    @Test
    void aMaybeTheDestinationHasIsDeliveredFoundOnCheck() {
        when(port.deliver(any(), any())).thenThrow(maybe());
        when(port.checkPresence(any(), eq(delivery.sourceDerivedDocumentId())))
                .thenReturn(DerivedDeliveryChecks.Presence.PRESENT);

        service.autoSend(tenant, delivery.id(), CorrelationId.generate());

        assertEquals(1, written.size());
        assertEquals(FootprintEvent.Kind.SPLIT_DELIVERED, written.getFirst().kind());
        assertEquals(DerivedDeliveryService.FOUND_ON_CHECK, written.getFirst().about().get("receipt"));
    }

    @Test
    void aReceiptInAnUnexpectedFormIsLeftOutNotTheRow() {
        when(port.deliver(any(), any())).thenReturn(new DerivedDestinationDeliveryPort.DeliveryReceipt("<r id=\"1\"/>", "x"));

        service.autoSend(tenant, delivery.id(), CorrelationId.generate());

        assertEquals(DerivedDeliveryStatus.DELIVERED, delivery.status());
        assertFalse(written.getFirst().about().containsKey("receipt"));
    }
}
