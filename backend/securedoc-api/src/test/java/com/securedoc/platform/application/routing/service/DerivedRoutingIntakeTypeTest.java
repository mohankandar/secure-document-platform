package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.intake.IntakeType;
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
 * Task 0307 (R12): migration documents are never routed again under a live rule. A migration case with a matching
 * barcode is not routed under a Live-only rule; a Migration-only (or Both) rule routes it; a live case routes as today.
 */
class DerivedRoutingIntakeTypeTest {
    private static final Instant NOW = Instant.parse("2026-12-09T15:00:00Z");
    private final TenantId tenant = TenantId.generate();
    private final IntegrationConnection connection = IntegrationConnection.create(tenant, "Archive", null,
            IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
            IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
            "https://example.test/derived", null, null, 3, 0, 24, 10, 10_000_000L, 100,
            IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
    private final IntegrationConnectionId destination = connection.id();
    private PackageId caseId;
    private Document source;
    private RoutingRuleRepository rules;
    private RoutingMarkerDetectionPort detector;
    private SplitExportSchedulerStub scheduler;
    private AuditService audit;
    private DerivedRoutingService routing;
    private final List<List<RoutingRule>> detectedWith = new ArrayList<>();

    /** Records which rules each split document was queued for. */
    private static final class SplitExportSchedulerStub {
        final com.securedoc.platform.application.pipeline.SplitExportScheduler mock =
                mock(com.securedoc.platform.application.pipeline.SplitExportScheduler.class);
    }

    private RoutingRule barcodeRule(String label, RuleScope scope) {
        return RoutingRule.create(tenant, label, RoutingMarkerType.BARCODE, "TC-" + label, RoutingScanRegion.BOTH,
                destination, true, scope, NOW);
    }

    @BeforeEach
    void setUp() throws Exception {
        DocumentPackage pkg = DocumentPackage.createIntake(tenant, PackageType.FOLDER_INTAKE, null, null, null,
                ActorId.generate(), PackageMetadata.empty(), SensitivityLevel.STANDARD);
        caseId = pkg.id();
        source = Document.create(tenant, caseId, FileName.of("deed.pdf"), MimeType.pdf(), 10,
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
        audit = mock(AuditService.class);
        scheduler = new SplitExportSchedulerStub();
        when(documents.findByPackageIdAndTenantId(caseId, tenant)).thenReturn(List.of(source));
        when(artifacts.findByDocumentIdAndTenantId(source.id(), tenant)).thenReturn(List.of(master));
        when(storage.retrieve(any())).thenAnswer(call -> new ByteArrayInputStream("PDF".getBytes()));
        when(storage.storeForProcessingCycle(any(), any(), anyInt(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(ArtifactStorageReference.local("derived/split.pdf"));
        // Every barcode is on page 1: each rule the service passes in matches.
        when(detector.detect(any(), any())).thenAnswer(call -> {
            List<RoutingRule> given = call.getArgument(1);
            detectedWith.add(List.copyOf(given));
            Map<UUID, List<Integer>> pages = new LinkedHashMap<>();
            for (RoutingRule r : given) pages.put(r.id(), List.of(1));
            return new RoutingMarkerDetectionResult(pages, Set.of());
        });
        when(builder.build(any(), any())).thenAnswer(call -> new ReplayableContent() {
            @Override public java.io.InputStream openStream() { return new ByteArrayInputStream("SPLIT".getBytes()); }
            @Override public long contentLength() { return 5; }
            @Override public void close() { }
        });
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        when(connections.findByTenantIdAndId(tenant, destination)).thenReturn(Optional.of(connection));
        routing = new DerivedRoutingService(rules, mock(DerivedDeliveryRepository.class),
                connections, documents, artifacts, storage, detector, builder,
                mock(DerivedDeliveryService.class), audit, scheduler.mock);
    }

    private void caseIs(IntakeType type) {
        routing.withIntakeTypes((t, p) -> {
            assertEquals(tenant, t);
            assertEquals(caseId, p);
            return type;
        });
    }

    private int queuedSplits() {
        ArgumentCaptor<UUID> ruleIds = ArgumentCaptor.forClass(UUID.class);
        verify(scheduler.mock, atLeast(0)).queueSplitExport(any(), any(), any(), ruleIds.capture(), any(), anyInt(), any());
        return ruleIds.getAllValues().size();
    }

    @Test
    void aMigrationCaseWithAMatchingBarcodeIsNotRoutedUnderALiveOnlyRule() {
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(barcodeRule("ATL", RuleScope.LIVE_ONLY)));
        caseIs(IntakeType.MIGRATION);

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        verifyNoInteractions(detector);
        assertEquals(0, queuedSplits());
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.ROUTING_SKIPPED_MIGRATION),
                eq("DocumentPackage"), eq(caseId.toString()), any(CorrelationId.class), detail.capture());
        assertEquals("Routing skipped: migration, cycle=1, rules=1", detail.getValue());
        assertFalse(detail.getValue().contains("TC-"), "no marker value in the audit");
    }

    @Test
    void aMigrationOnlyRuleRoutesAMigrationCaseAndTheLiveRuleIsLeftOut() {
        RoutingRule live = barcodeRule("ATL", RuleScope.LIVE_ONLY);
        RoutingRule migration = barcodeRule("ARCHIVE", RuleScope.MIGRATION_ONLY);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(live, migration));
        caseIs(IntakeType.MIGRATION);

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        assertEquals(List.of(List.of(migration)), detectedWith);
        verify(scheduler.mock).queueSplitExport(eq(tenant), eq(caseId), eq(source.id()), any(UUID.class),
                eq(destination), eq(1), any());
        assertEquals(1, queuedSplits());
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.ROUTING_SKIPPED_MIGRATION),
                anyString(), anyString(), any(CorrelationId.class), eq("Routing skipped: migration, cycle=1, rules=1"));
    }

    @Test
    void aBothRuleRoutesEitherKindOfCase() {
        RoutingRule both = barcodeRule("ATL", RuleScope.BOTH);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(both));
        caseIs(IntakeType.MIGRATION);
        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());
        caseIs(IntakeType.LIVE);
        routing.processPackage(caseId, tenant, 2, CorrelationId.generate());

        assertEquals(List.of(List.of(both), List.of(both)), detectedWith);
        assertEquals(2, queuedSplits());
        verify(audit, never()).recordSuccess(any(), any(), eq(AuditAction.ROUTING_SKIPPED_MIGRATION),
                anyString(), anyString(), any(CorrelationId.class), anyString());
    }

    @Test
    void aLiveCaseRoutesAsTodayAndAMigrationOnlyRuleIsNotUsedForIt() {
        RoutingRule live = barcodeRule("ATL", RuleScope.LIVE_ONLY);
        RoutingRule migration = barcodeRule("ARCHIVE", RuleScope.MIGRATION_ONLY);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(live, migration));
        caseIs(IntakeType.LIVE);

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        assertEquals(List.of(List.of(live)), detectedWith);
        assertEquals(1, queuedSplits());
        verify(audit, never()).recordSuccess(any(), any(), eq(AuditAction.ROUTING_SKIPPED_MIGRATION),
                anyString(), anyString(), any(CorrelationId.class), anyString());
    }

    @Test
    void withoutARecordedTypeEveryCaseIsLiveAndEveryOldRuleRoutesAsBefore() {
        RoutingRule old = RoutingRule.reconstitute(UUID.randomUUID(), tenant, "ATL", RoutingMarkerType.BARCODE,
                "TC-ATL", RoutingScanRegion.BOTH, destination, true, NOW, NOW);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(old));

        routing.processPackage(caseId, tenant, 1, CorrelationId.generate());

        assertEquals(List.of(List.of(old)), detectedWith);
        assertEquals(1, queuedSplits());
    }

    @Test
    void anUnknownCaseTypeIsRefusedInsteadOfRouted() {
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(barcodeRule("ATL", RuleScope.BOTH)));
        routing.withIntakeTypes((t, p) -> null);

        assertThrows(NullPointerException.class, () -> routing.processPackage(caseId, tenant, 1, CorrelationId.generate()));
        verifyNoInteractions(detector);
    }
}
