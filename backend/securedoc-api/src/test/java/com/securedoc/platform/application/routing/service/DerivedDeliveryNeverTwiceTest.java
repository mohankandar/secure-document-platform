package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.audit.AuditAction;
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
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Task 0310 (R14): a routed document reaches its destination once. A maybe (LV-DLV-017) is UNCONFIRMED and never
 * sent again by anyone; IT's retry only when it definitely did not arrive; IT reconciles a maybe. Made-up values only.
 */
class DerivedDeliveryNeverTwiceTest {

    private TenantId tenant;
    private DerivedDelivery delivery;
    private DerivedDestinationDeliveryPort port;
    private AuditService audit;
    private DerivedDeliveryService service;
    /** Whether a delivery hold covers the case, as the send gate asks it. */
    private final java.util.concurrent.atomic.AtomicBoolean hold = new java.util.concurrent.atomic.AtomicBoolean();

    @BeforeEach
    void setUp() {
        tenant = TenantId.generate();
        DocumentPackage pkg = DocumentPackage.createIntake(tenant, PackageType.API_SUBMISSION, null, null, null,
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
                List.of(1), artifact.id(), "part.pdf", Instant.now());

        DerivedDeliveryRepository deliveries = mock(DerivedDeliveryRepository.class);
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        ArtifactRepository artifacts = mock(ArtifactRepository.class);
        StoragePort storage = mock(StoragePort.class);
        PackageRepository packages = mock(PackageRepository.class);
        port = mock(DerivedDestinationDeliveryPort.class);
        audit = mock(AuditService.class);
        when(deliveries.findByTenantIdAndId(tenant, delivery.id())).thenReturn(Optional.of(delivery));
        when(connections.findByTenantIdAndId(tenant, destination.id())).thenReturn(Optional.of(destination));
        when(artifacts.findByIdAndTenantId(artifact.id(), tenant)).thenReturn(Optional.of(artifact));
        when(storage.retrieve(any())).thenAnswer(call -> new ByteArrayInputStream("PDF".getBytes()));
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        when(port.checkPresence(any(), any())).thenReturn(DerivedDeliveryChecks.Presence.NOT_SET_UP);
        service = new DerivedDeliveryService(deliveries, connections, artifacts, storage, new com.securedoc.platform.application.lifecycle.hold.HeldSendGate((entity, caseId) -> hold.get()).gated(port), audit,
                packages);
    }

    private void presenceAnswers(DerivedDeliveryChecks.Presence answer) {
        when(port.checkPresence(any(), eq(delivery.sourceDerivedDocumentId()))).thenReturn(answer);
    }

    private void presenceChecked(String answer) {
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.DERIVED_DOCUMENT_PRESENCE_CHECKED), anyString(),
                anyString(), any(CorrelationId.class), contains("answer=" + answer));
    }

    @Test
    void aMaybeTheDestinationHasIsDeliveredFoundOnCheck() {
        when(port.deliver(any(), any())).thenThrow(maybe());
        presenceAnswers(DerivedDeliveryChecks.Presence.PRESENT);
        service.autoSend(tenant, delivery.id(), CorrelationId.generate());
        assertEquals(DerivedDeliveryStatus.DELIVERED, delivery.status());
        assertEquals(DerivedDeliveryService.FOUND_ON_CHECK, delivery.destinationReference());
        presenceChecked("present");
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.DERIVED_DOCUMENT_DELIVERED), anyString(),
                anyString(), any(CorrelationId.class), contains("found on check"));
        service.autoSend(tenant, delivery.id(), CorrelationId.generate());
        verify(port, times(1)).deliver(any(), any());
    }

    @Test
    void aMaybeTheDestinationClearlyDoesNotHaveIsSentAgainWithTheSameKey() {
        when(port.deliver(any(), any())).thenThrow(maybe())
                .thenReturn(new DerivedDestinationDeliveryPort.DeliveryReceipt("r-2", "x"));
        presenceAnswers(DerivedDeliveryChecks.Presence.ABSENT);
        TechnicalDependencyException first = send();
        assertTrue(first.retryable(), "a clear no is definitely not received");
        assertNotEquals(LvErrorCode.DLV_017, first.lvCode());
        assertEquals(DerivedDeliveryStatus.RETRY_PENDING, delivery.status());
        presenceChecked("absent");
        service.autoSend(tenant, delivery.id(), CorrelationId.generate());
        assertEquals(DerivedDeliveryStatus.DELIVERED, delivery.status());
        var sent = org.mockito.ArgumentCaptor.forClass(DerivedDestinationDeliveryPort.DeliveryRequest.class);
        verify(port, times(2)).deliver(any(), sent.capture());
        assertEquals(sent.getAllValues().get(0).sourceDerivedDocumentId(), sent.getAllValues().get(1).sourceDerivedDocumentId(),
                "the same Idempotency-Key both times");
    }

    @Test
    void anUnclearPresenceAnswerIsUnconfirmed() {
        when(port.deliver(any(), any())).thenThrow(maybe());
        presenceAnswers(DerivedDeliveryChecks.Presence.UNCLEAR);
        assertEquals(LvErrorCode.DLV_017, send().lvCode());
        assertEquals(DerivedDeliveryStatus.UNCONFIRMED, delivery.status());
        presenceChecked("unclear");
    }

    @Test
    void aPresenceCheckThatFailsIsUnclear() {
        when(port.deliver(any(), any())).thenThrow(maybe());
        when(port.checkPresence(any(), any())).thenThrow(new IllegalStateException("unexpected"));
        assertEquals(LvErrorCode.DLV_017, send().lvCode());
        assertEquals(DerivedDeliveryStatus.UNCONFIRMED, delivery.status());
    }

    @Test
    void anAttemptThatNeverFinishedIsAskedAboutAndNotSent() {
        delivery.startAttempt(Instant.now());
        presenceAnswers(DerivedDeliveryChecks.Presence.PRESENT);
        service.autoSend(tenant, delivery.id(), CorrelationId.generate());
        assertEquals(DerivedDeliveryStatus.DELIVERED, delivery.status());
        verify(port, never()).deliver(any(), any());
    }

    private static TechnicalDependencyException maybe() {
        return new TechnicalDependencyException(TechnicalDependency.DELIVERY, TechnicalFailureCode.DELIVERY_IO, false,
                "no answer after the body", null).withLvCode(LvErrorCode.DLV_017);
    }

    private static TechnicalDependencyException notReceived() {
        return new TechnicalDependencyException(TechnicalDependency.DELIVERY, TechnicalFailureCode.DELIVERY_IO, true,
                "no connection", null).withLvCode(LvErrorCode.DLV_001);
    }

    private TechnicalDependencyException send() {
        return assertThrows(TechnicalDependencyException.class,
                () -> service.autoSend(tenant, delivery.id(), CorrelationId.generate()));
    }

    @Test
    void aMaybeIsUnconfirmedAuditedAndNeverSentAgain() {
        when(port.deliver(any(), any())).thenThrow(maybe());
        assertEquals(LvErrorCode.DLV_017, send().lvCode());
        assertEquals(DerivedDeliveryStatus.UNCONFIRMED, delivery.status());
        verify(audit).recordFailure(eq(tenant), any(), eq(AuditAction.DERIVED_DOCUMENT_UNCONFIRMED), anyString(),
                anyString(), any(CorrelationId.class), contains("received=maybe"));

        // The job, IT, anyone: nothing goes out again.
        assertEquals(LvErrorCode.DLV_017, send().lvCode());
        ValidationException it = assertThrows(ValidationException.class,
                () -> service.technicalRetry(tenant, delivery.id(), ActorId.generate(), CorrelationId.generate()));
        assertEquals(LvErrorCode.DLV_014, it.lvCode());
        verify(port, times(1)).deliver(any(), any());
    }

    @Test
    void anAttemptThatNeverFinishedIsAMaybeAndNothingIsSent() {
        delivery.startAttempt(Instant.now()); // the server stopped while sending
        assertEquals(LvErrorCode.DLV_017, send().lvCode());
        assertEquals(DerivedDeliveryStatus.UNCONFIRMED, delivery.status());
        verify(port, never()).deliver(any(), any());
    }

    @Test
    void anUnexpectedFailureFailsClosedAsAMaybe() {
        when(port.deliver(any(), any())).thenThrow(new IllegalStateException("unexpected"));
        assertEquals(LvErrorCode.DLV_017, send().lvCode());
        assertEquals(DerivedDeliveryStatus.UNCONFIRMED, delivery.status());
    }

    @Test
    void definitelyNotReceivedIsRetriedAndITMayRetryIt() {
        when(port.deliver(any(), any())).thenThrow(notReceived())
                .thenReturn(new DerivedDestinationDeliveryPort.DeliveryReceipt("r-1", "x"));
        assertEquals(LvErrorCode.DLV_001, send().lvCode());
        assertEquals(DerivedDeliveryStatus.RETRY_PENDING, delivery.status());
        service.technicalRetry(tenant, delivery.id(), ActorId.generate(), CorrelationId.generate());
        assertEquals(DerivedDeliveryStatus.DELIVERED, delivery.status());
    }

    @Test
    void aDeliveredDocumentIsFinal() {
        when(port.deliver(any(), any())).thenReturn(new DerivedDestinationDeliveryPort.DeliveryReceipt("r-1", "x"));
        service.autoSend(tenant, delivery.id(), CorrelationId.generate());
        service.autoSend(tenant, delivery.id(), CorrelationId.generate());
        assertThrows(ValidationException.class,
                () -> service.technicalRetry(tenant, delivery.id(), ActorId.generate(), CorrelationId.generate()));
        verify(port, times(1)).deliver(any(), any());
    }

    @Test
    void itReconcilesAMaybeAndItStaysClosed() {
        when(port.deliver(any(), any())).thenThrow(maybe());
        send();
        service.reconcile(tenant, delivery.id(), DerivedDeliveryService.Reconciled.SENT_BY_HAND, ActorId.generate(),
                CorrelationId.generate());
        assertEquals(DerivedDeliveryStatus.RECONCILED, delivery.status());
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.DERIVED_DOCUMENT_RECONCILED), anyString(),
                anyString(), any(CorrelationId.class), contains("sent by hand from the document store"));
        service.autoSend(tenant, delivery.id(), CorrelationId.generate());
        verify(port, times(1)).deliver(any(), any());
        assertThrows(ValidationException.class, () -> service.reconcile(tenant, delivery.id(),
                DerivedDeliveryService.Reconciled.DESTINATION_HAS_IT, ActorId.generate(), CorrelationId.generate()));
    }

    @Test
    void onlyAMaybeIsReconciled() {
        assertThrows(ValidationException.class, () -> service.reconcile(tenant, delivery.id(),
                DerivedDeliveryService.Reconciled.DESTINATION_HAS_IT, ActorId.generate(), CorrelationId.generate()));
    }

    @Test
    void aSplitTheHoldGateRefusesIsNotSentAndCanGoAgainOnceTheHoldIsLifted() {
        hold.set(true);

        RuntimeException refused = assertThrows(RuntimeException.class,
                () -> service.autoSend(tenant, delivery.id(), CorrelationId.generate()));

        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.DLV_018,
                com.securedoc.platform.application.error.LvErrorCodes.of(refused));
        verify(port, never()).deliver(any(), any());
        assertEquals(DerivedDeliveryStatus.RETRY_PENDING, delivery.status(), "not received, never 'may have arrived'");
        assertTrue(DerivedDeliveryService.definitelyNotReceived(delivery));
        assertEquals(DerivedDeliveryService.HELD, delivery.lastFailureCategory());
    }

    /** The gate's refusal, as an adapter would get it when the content is opened. */
    private RuntimeException refusal() {
        return assertThrows(com.securedoc.platform.application.lifecycle.hold.HeldSendGate.SendHeld.class,
                () -> new com.securedoc.platform.application.lifecycle.hold.HeldSendGate((entity, caseId) -> true)
                        .check(tenant, delivery.packageId()));
    }

    /** An adapter's own coded failure that carries the gate's refusal as its cause. */
    private static final class AdapterFailure extends RuntimeException
            implements com.securedoc.platform.domain.error.LvCoded {
        AdapterFailure(Throwable cause) {
            super("adapter", cause);
        }

        @Override
        public com.securedoc.platform.domain.error.LvErrorCode lvCode() {
            return com.securedoc.platform.domain.error.LvErrorCode.DLV_002;
        }
    }

    @Test
    void aRefusalAnAdapterWrapsInItsOwnCodedFailureIsStillNotReceived() {
        List<RuntimeException> wrapped = List.of(
                new com.securedoc.platform.application.exception.TechnicalDependencyException(
                        com.securedoc.platform.application.exception.TechnicalDependency.DELIVERY,
                        com.securedoc.platform.application.exception.TechnicalFailureCode.DELIVERY_IO, true,
                        "content not opened", refusal()).withLvCode(com.securedoc.platform.domain.error.LvErrorCode.DLV_002),
                new AdapterFailure(refusal()));
        for (RuntimeException failure : wrapped) {
            reset(port);
            when(port.deliver(any(), any())).thenThrow(failure);

            assertThrows(RuntimeException.class, () -> service.autoSend(tenant, delivery.id(), CorrelationId.generate()));

            assertEquals(DerivedDeliveryStatus.RETRY_PENDING, delivery.status(), failure.getClass().getSimpleName());
            assertEquals(DerivedDeliveryService.HELD, delivery.lastFailureCategory());
            verify(port, never()).checkPresence(any(), any());
        }
    }
}
