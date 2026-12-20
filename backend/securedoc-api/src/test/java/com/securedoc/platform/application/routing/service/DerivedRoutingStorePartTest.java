package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.application.pipeline.SplitExportScheduler;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.domain.routing.*;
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
 * Task 0312 (R13): a rule with "Also send to the document store" on has its splits sent to the document store in the
 * same cycle, as one more job after routing; a rule with it off sends nothing there. The audit carries counts only.
 */
class DerivedRoutingStorePartTest {
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private final TenantId tenant = TenantId.generate();
    private final IntegrationConnection connection = IntegrationConnection.create(tenant, "Archive", null,
            IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
            IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
            "https://example.test/derived", null, null, 3, 0, 24, 10, 10_000_000L, 100,
            IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
    private final IntegrationConnectionId destination = connection.id();
    private PackageId caseId;
    private RoutingRuleRepository rules;
    private SplitExportScheduler scheduler;
    private RoutingMarkerDetectionPort detector;
    private AuditService audit;
    private DerivedRoutingService routing;
    private DerivedDeliveryRepository deliveries;
    private final List<DerivedDelivery> saved = new ArrayList<>();

    private RoutingRule rule(String label, boolean alsoToStore) {
        return RoutingRule.create(tenant, label, RoutingMarkerType.BARCODE, "TC-" + label, RoutingScanRegion.BOTH,
                destination, true, RuleScope.LIVE_ONLY, NOW).alsoToDocumentStore(alsoToStore);
    }

    @BeforeEach
    void setUp() throws Exception {
        DocumentPackage pkg = DocumentPackage.createIntake(tenant, PackageType.FOLDER_INTAKE, null, null, null,
                ActorId.generate(), PackageMetadata.empty(), SensitivityLevel.STANDARD);
        caseId = pkg.id();
        Document source = Document.create(tenant, caseId, FileName.of("deed.pdf"), MimeType.pdf(), 10,
                Checksum.sha256("a".repeat(64)), DocumentType.PDF, SensitivityLevel.STANDARD);
        Artifact master = Artifact.create(tenant, source.id(), ArtifactType.REDACTED, MimeType.pdf(), 10,
                Checksum.sha256("e".repeat(64)));
        master.markAvailable(ArtifactStorageReference.local("redacted/master.pdf"));

        rules = mock(RoutingRuleRepository.class);
        DocumentRepository documents = mock(DocumentRepository.class);
        ArtifactRepository artifacts = mock(ArtifactRepository.class);
        StoragePort storage = mock(StoragePort.class);
        detector = mock(RoutingMarkerDetectionPort.class);
        DerivedPdfBuilderPort builder = mock(DerivedPdfBuilderPort.class);
        deliveries = mock(DerivedDeliveryRepository.class);
        audit = mock(AuditService.class);
        scheduler = mock(SplitExportScheduler.class);
        when(documents.findByPackageIdAndTenantId(caseId, tenant)).thenReturn(List.of(source));
        when(artifacts.findByDocumentIdAndTenantId(source.id(), tenant)).thenReturn(List.of(master));
        when(storage.retrieve(any())).thenAnswer(call -> new ByteArrayInputStream("PDF".getBytes()));
        when(storage.storeForProcessingCycle(any(), any(), anyInt(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(ArtifactStorageReference.local("derived/split.pdf"));
        // Every barcode is on page 1: each rule matches.
        when(detector.detect(any(), any())).thenAnswer(call -> {
            List<RoutingRule> given = call.getArgument(1);
            Map<UUID, List<Integer>> pages = new LinkedHashMap<>();
            for (RoutingRule r : given) pages.put(r.id(), List.of(1));
            return new RoutingMarkerDetectionResult(pages, Set.of());
        });
        when(builder.build(any(), any())).thenAnswer(call -> new ReplayableContent() {
            @Override public java.io.InputStream openStream() { return new ByteArrayInputStream("SPLIT".getBytes()); }
            @Override public long contentLength() { return 5; }
            @Override public void close() { }
        });
        doAnswer(call -> saved.add(call.getArgument(0))).when(deliveries).save(any());
        when(deliveries.findByTenantIdAndPackageId(tenant, caseId)).thenAnswer(call -> List.copyOf(saved));
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        when(connections.findByTenantIdAndId(tenant, destination)).thenReturn(Optional.of(connection));
        routing = new DerivedRoutingService(rules, deliveries, connections, documents, artifacts, storage, detector,
                builder, mock(DerivedDeliveryService.class), audit, scheduler);
    }

    @Test
    void aRuleWithTheSwitchOnSendsItsSplitsToTheStoreInTheSameCycle() {
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(rule("ATL", true)));

        routing.processPackage(caseId, tenant, 3, CorrelationId.generate());

        verify(scheduler).queueSplitExport(eq(tenant), eq(caseId), any(), any(UUID.class), eq(destination), eq(3), any());
        verify(scheduler).queueSplitStoreExport(eq(tenant), eq(caseId), eq(3), any());
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.SPLIT_STORE_EXPORT_QUEUED),
                eq("DocumentPackage"), eq(caseId.toString()), any(CorrelationId.class),
                eq("Splits also sent to the document store: cycle=3, splits=1, rules=1"));
    }

    @Test
    void aRuleWithTheSwitchOffSendsNothingToTheStore() {
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(rule("ATL", false)));

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        verify(scheduler).queueSplitExport(eq(tenant), eq(caseId), any(), any(UUID.class), eq(destination), eq(1), any());
        verify(scheduler, never()).queueSplitStoreExport(any(), any(), anyInt(), any());
        verify(audit, never()).recordSuccess(any(), any(), eq(AuditAction.SPLIT_STORE_EXPORT_QUEUED),
                anyString(), anyString(), any(CorrelationId.class), anyString());
    }

    @Test
    void onlyTheSplitsOfRulesWithTheSwitchOnAreCountedAndTheAuditHasNoMarkerOrLabel() {
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(rule("ATL", true), rule("ARCHIVE", false)));

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        verify(scheduler, times(2)).queueSplitExport(any(), any(), any(), any(UUID.class), any(), eq(1), any());
        verify(scheduler).queueSplitStoreExport(eq(tenant), eq(caseId), eq(1), any());
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.SPLIT_STORE_EXPORT_QUEUED),
                anyString(), anyString(), any(CorrelationId.class),
                eq("Splits also sent to the document store: cycle=1, splits=1, rules=1"));
    }

    @Test
    void aStoreRuleThatFindsNoMarkerQueuesNoStoreJobEvenWithAnEarlierCyclesSplit() throws Exception {
        RoutingRule store = rule("ATL", true);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(store));
        saved.add(DerivedDelivery.create(tenant, caseId, DocumentId.generate(), 1, store, 1, List.of(1),
                ArtifactId.generate(), "deed-ATL.pdf", NOW));
        doReturn(new RoutingMarkerDetectionResult(Map.of(), Set.of())).when(detector).detect(any(), any());

        routing.processPackage(caseId, tenant, 2, CorrelationId.generate());

        verify(scheduler, never()).queueSplitStoreExport(any(), any(), anyInt(), any());
    }

    /**
     * The server stopped after a split was recorded and before its job was queued. The routing
     * rerun finds the split recorded and, before this fix, skipped it, so it never went out. Now a split that was never
     * tried is queued again (the job identity names the split, so a job that exists already adds nothing).
     */
    @Test
    void aSplitRecordedButNeverQueuedBeforeAStopIsQueuedOnTheRerun() {
        RoutingRule store = rule("ATL", false);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(store));
        DerivedDelivery recorded = DerivedDelivery.create(tenant, caseId, DocumentId.generate(), 1, store, 1, List.of(1),
                ArtifactId.generate(), "deed-ATL.pdf", NOW);
        when(deliveries.findByTenantIdAndPackageIdAndExportCycleAndSourceDocumentIdAndRoutingRuleId(eq(tenant), eq(caseId),
                eq(1), any(), eq(store.id()))).thenReturn(Optional.of(recorded));

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        verify(scheduler).queueSplitExportIfItHasNoJob(eq(tenant), eq(caseId), eq(recorded.sourceDocumentId()),
                eq(recorded.id()), eq(destination), eq(1), any());
        verify(scheduler, never()).queueSplitExport(any(), any(), any(), any(UUID.class), any(), anyInt(), any());
        verify(deliveries, never()).save(any());
    }

    @Test
    void aSplitThatWasTriedIsNotQueuedAgainByTheRerun() {
        RoutingRule store = rule("ATL", false);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(store));
        DerivedDelivery tried = DerivedDelivery.create(tenant, caseId, DocumentId.generate(), 1, store, 1, List.of(1),
                ArtifactId.generate(), "deed-ATL.pdf", NOW);
        tried.startAttempt(NOW);
        tried.markFailure("DELIVERY_DESTINATION_INVALID", false, NOW);
        when(deliveries.findByTenantIdAndPackageIdAndExportCycleAndSourceDocumentIdAndRoutingRuleId(eq(tenant), eq(caseId),
                eq(1), any(), eq(store.id()))).thenReturn(Optional.of(tried));

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        verify(scheduler, never()).queueSplitExport(any(), any(), any(), any(UUID.class), any(), anyInt(), any());
        verify(scheduler, never()).queueSplitExportIfItHasNoJob(any(), any(), any(), any(UUID.class), any(), anyInt(), any());
    }

    @Test
    void anEarlierCyclesSplitIsNotCountedForThisCycle() throws Exception {
        RoutingRule store = rule("ATL", true);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(store));
        saved.add(DerivedDelivery.create(tenant, caseId, DocumentId.generate(), 1, store, 1, List.of(1),
                ArtifactId.generate(), "deed-ATL.pdf", NOW));

        routing.processPackage(caseId, tenant, 2, CorrelationId.generate());

        verify(scheduler).queueSplitStoreExport(eq(tenant), eq(caseId), eq(2), any());
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.SPLIT_STORE_EXPORT_QUEUED),
                anyString(), anyString(), any(CorrelationId.class),
                eq("Splits also sent to the document store: cycle=2, splits=1, rules=1"));
    }
}
