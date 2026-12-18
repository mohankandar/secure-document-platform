package com.securedoc.platform.application.export.service;

import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.port.out.DeliveryPort.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.delivery.DeliveryAttempt;
import com.securedoc.platform.domain.delivery.DeliverySubmission;
import com.securedoc.platform.domain.delivery.DeliverySubmissionStatus;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.domain.routing.*;
import com.securedoc.platform.domain.vo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Task 0312 (R13; design chat 10 Dec 01:05, Q5 a / Q6 a): the SPLITS part sends the cycle's splits whose rule also
 * sends to the document store, each as a split under its own fixed id, in its own submission beside the case's; a
 * failure keeps the part and its ids for the retry, which sends only what the store has not confirmed.
 */
class SplitStoreExportServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-10T01:30:00Z");
    private final TenantId tenant = TenantId.generate();
    private final IntegrationConnection archive = IntegrationConnection.create(tenant, "Archive", null,
            IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
            IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
            "https://example.test/derived", null, null, 3, 0, 24, 10, 10_000_000L, 100,
            IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
    private DocumentPackage pkg;
    private Document source;
    private RoutingRule storeRule;
    private RoutingRule plainRule;
    private final List<DerivedDelivery> splits = new ArrayList<>();
    private final Map<ArtifactId, Artifact> copies = new HashMap<>();
    private final InMemorySubmissions submissions = new InMemorySubmissions();
    private final FakeStore store = new FakeStore();
    private AuditService audit;
    private SplitStoreExportService service;

    /** Keeps the case's submission and its SPLITS part apart, as the database does. */
    static final class InMemorySubmissions implements DeliverySubmissionRepository {
        final Map<String, DeliverySubmission> byPart = new HashMap<>();
        final List<DeliveryAttempt> attempts = new ArrayList<>();
        @Override public Optional<DeliverySubmission> findByTenantIdAndPackageIdAndExportCycle(TenantId t, PackageId p, int c) {
            return Optional.ofNullable(byPart.get(p + "/" + c + "/main"));
        }
        @Override public Optional<DeliverySubmission> findSplitsPart(TenantId t, PackageId p, int c) {
            return Optional.ofNullable(byPart.get(p + "/" + c + "/SPLITS"));
        }
        @Override public void save(DeliverySubmission s) {
            byPart.put(s.packageId() + "/" + s.exportCycle() + "/" + (s.part() == null ? "main" : s.part()), s);
        }
        @Override public void saveAttempt(DeliveryAttempt a) { attempts.add(a); }
    }

    /** The document store: records each batch; fails once when told to; confirms every item it receives. */
    static final class FakeStore implements DeliveryPort {
        final List<DeliveryBatch> batches = new ArrayList<>();
        boolean failNext;
        @Override public DeliveryDescriptor describe(TenantId tenantId) {
            return new DeliveryDescriptor("document-store", IntegrationConnectionId.generate(), 1);
        }
        @Override public BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
            batches.add(batch);
            if (failNext) {
                failNext = false;
                // The first item arrives before the store goes away.
                DeliveryItem first = batch.items().get(0);
                batch.progressListener().documentAcknowledged(new DeliveryReference(first.documentId(),
                        first.sourceDocumentId(), "document-store", "store-" + first.sourceDocumentId(), null));
                throw new TechnicalDependencyException(TechnicalDependency.DELIVERY, TechnicalFailureCode.DELIVERY_IO,
                        true, "store unavailable", null);
            }
            List<DeliveryReference> refs = batch.items().stream().map(i -> new DeliveryReference(i.documentId(),
                    i.sourceDocumentId(), "document-store", "store-" + i.sourceDocumentId(), null)).toList();
            return new BatchDeliveryReference("document-store", "store-sub", refs, false);
        }
    }

    private DerivedDelivery split(RoutingRule rule, int cycle) {
        Artifact copy = Artifact.create(tenant, source.id(), ArtifactType.DERIVED_REDACTED, MimeType.pdf(), 5,
                Checksum.sha256("b".repeat(64)));
        copy.markAvailable(ArtifactStorageReference.local("derived/" + copy.id() + ".pdf"));
        copies.put(copy.id(), copy);
        DerivedDelivery d = DerivedDelivery.create(tenant, pkg.id(), source.id(), cycle, rule, 1, List.of(1),
                copy.id(), "deed__" + rule.destinationLabel() + ".pdf", NOW);
        splits.add(d);
        return d;
    }

    @BeforeEach
    void setUp() throws Exception {
        pkg = DocumentPackage.createIntake(tenant, PackageType.FOLDER_INTAKE, null, null, null,
                ActorId.generate(), PackageMetadata.empty(), SensitivityLevel.STANDARD);
        source = Document.create(tenant, pkg.id(), FileName.of("deed.pdf"), MimeType.pdf(), 10,
                Checksum.sha256("a".repeat(64)), DocumentType.PDF, SensitivityLevel.CONFIDENTIAL);
        storeRule = RoutingRule.create(tenant, "ATL", RoutingMarkerType.BARCODE, "TC-1", RoutingScanRegion.BOTH,
                archive.id(), true, RuleScope.LIVE_ONLY, NOW).alsoToDocumentStore(true);
        plainRule = RoutingRule.create(tenant, "ARCHIVE", RoutingMarkerType.BARCODE, "TC-2", RoutingScanRegion.BOTH,
                archive.id(), true, RuleScope.LIVE_ONLY, NOW);

        PackageRepository packages = mock(PackageRepository.class);
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findByPackageIdAndTenantId(pkg.id(), tenant)).thenReturn(List.of(source));
        RoutingRuleRepository rules = mock(RoutingRuleRepository.class);
        when(rules.findByTenantId(tenant)).thenReturn(List.of(storeRule, plainRule));
        DerivedDeliveryRepository deliveries = mock(DerivedDeliveryRepository.class);
        when(deliveries.findByTenantIdAndPackageId(tenant, pkg.id())).thenAnswer(call -> List.copyOf(splits));
        ArtifactRepository artifacts = mock(ArtifactRepository.class);
        when(artifacts.findByIdAndTenantId(any(), eq(tenant))).thenAnswer(call -> Optional.ofNullable(copies.get(call.getArgument(0))));
        StoragePort storage = mock(StoragePort.class);
        when(storage.retrieve(any())).thenAnswer(call -> new ByteArrayInputStream("SPLIT".getBytes()));
        audit = mock(AuditService.class);
        service = new SplitStoreExportService(packages, documents, rules, deliveries, artifacts, storage,
                new com.securedoc.platform.application.lifecycle.hold.HeldSendGate((entity, caseId) -> false).gated(store),
                submissions, mock(CaseFieldService.class), audit);
    }

    @Test
    void onlyTheStoreRulesSplitsOfTheCycleGoAsSplitsUnderTheirFixedIdsInTheirOwnPart() {
        DerivedDelivery sent = split(storeRule, 2);
        split(plainRule, 2);
        split(storeRule, 1);

        SplitStoreExportService.Result result = service.export(tenant, pkg.id(), 2, CorrelationId.generate());

        assertEquals(1, result.splits());
        DeliveryBatch batch = store.batches.get(0);
        assertEquals(1, batch.items().size());
        DeliveryItem item = batch.items().get(0);
        assertTrue(item.split(), "sent as a split");
        assertEquals(sent.sourceDerivedDocumentId(), item.sourceDocumentId(), "the split's own fixed id");
        assertEquals(SensitivityLevel.CONFIDENTIAL, item.sensitivityLevel(), "the level of the document it came from");
        assertEquals(2, batch.exportCycle());
        DeliverySubmission part = submissions.findSplitsPart(tenant, pkg.id(), 2).orElseThrow();
        assertEquals(DeliverySubmission.SPLITS, part.part());
        assertEquals(DeliverySubmissionStatus.DELIVERED, part.status());
        assertTrue(part.allAcknowledged());
        assertTrue(submissions.findByTenantIdAndPackageIdAndExportCycle(tenant, pkg.id(), 2).isEmpty(),
                "the case's own submission is not touched");
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.SPLIT_STORE_EXPORTED), eq("DocumentPackage"),
                eq(pkg.id().toString()), eq(pkg.id()), any(), detail.capture());
        assertEquals("Splits sent to the document store: cycle=2, splits=1, destination=document-store, alreadyReceived=false",
                detail.getValue());
        assertFalse(detail.getValue().contains("deed"), "no file name in the audit");
    }

    @Test
    void withNoStoreSplitInTheCycleNothingIsSentAndNoPartIsMade() {
        split(plainRule, 1);

        assertEquals(0, service.export(tenant, pkg.id(), 1, CorrelationId.generate()).splits());

        assertTrue(store.batches.isEmpty());
        assertTrue(submissions.byPart.isEmpty());
        verifyNoInteractions(audit);
    }

    @Test
    void aFailureKeepsThePartAndItsIdsAndTheRetrySendsOnlyWhatTheStoreHasNotConfirmed() {
        split(storeRule, 1);
        split(storeRule, 1);
        store.failNext = true;

        assertThrows(TechnicalDependencyException.class,
                () -> service.export(tenant, pkg.id(), 1, CorrelationId.generate()));
        DeliverySubmission afterFailure = submissions.findSplitsPart(tenant, pkg.id(), 1).orElseThrow();
        assertNotEquals(DeliverySubmissionStatus.DELIVERED, afterFailure.status());
        List<String> ids = store.batches.get(0).items().stream().map(DeliveryItem::sourceDocumentId).toList();
        verify(audit).recordFailure(eq(tenant), any(), eq(AuditAction.SPLIT_STORE_EXPORTED), anyString(), anyString(),
                eq(pkg.id()), any(), argThat((String d) -> d.startsWith("Splits not sent to the document store: ")));

        service.export(tenant, pkg.id(), 1, CorrelationId.generate());

        DeliveryBatch retry = store.batches.get(1);
        assertEquals(1, retry.items().size(), "the confirmed split is not sent again");
        assertEquals(ids.get(1), retry.items().get(0).sourceDocumentId(), "the same fixed id as the first attempt");
        assertEquals(1, retry.context().acknowledged().size());
        assertEquals(submissions.findSplitsPart(tenant, pkg.id(), 1).orElseThrow().sourceSubmissionId(),
                retry.sourceSubmissionId(), "the same part on the retry");
        assertEquals(DeliverySubmissionStatus.DELIVERED,
                submissions.findSplitsPart(tenant, pkg.id(), 1).orElseThrow().status());
        assertEquals(2, submissions.attempts.stream().map(DeliveryAttempt::attemptNumber).distinct().count());
    }

    @Test
    void aDeliveredPartIsNeverSentAgain() {
        split(storeRule, 1);
        service.export(tenant, pkg.id(), 1, CorrelationId.generate());

        service.export(tenant, pkg.id(), 1, CorrelationId.generate());

        assertEquals(1, store.batches.size());
    }
}
