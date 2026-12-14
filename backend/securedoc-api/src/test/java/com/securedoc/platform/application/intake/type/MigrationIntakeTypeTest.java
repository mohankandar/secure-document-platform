package com.securedoc.platform.application.intake.type;

import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.casefields.CaseFieldSnapshot;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.batch.CaseBatchIntake;
import com.securedoc.platform.application.intake.command.CreatePackageCommand;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.port.in.SubmitPackageUseCase;
import com.securedoc.platform.application.port.in.UploadDocumentUseCase;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.service.CapabilityEnforcementService;
import com.securedoc.platform.application.service.CreatePackageService;
import com.securedoc.platform.application.service.TenantContextService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.intake.IntakeType;
import com.securedoc.platform.domain.integration.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Task 0307 (R12): a case keeps the intake type of the source that made it; an arrival never joins an open case of
 * the other type; an admin sets a source's type (audited, no values).
 */
class MigrationIntakeTypeTest {
    private final TenantId tenant = TenantId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenant, "folder", Set.of());
    private static final String MIGRATION_SOURCE = UUID.randomUUID().toString();

    /** In memory: one source is MIGRATION, every other key LIVE. */
    private static final class Types implements SourceIntakeTypes {
        final Map<String, IntakeType> set = new HashMap<>(Map.of(MIGRATION_SOURCE, IntakeType.MIGRATION));
        @Override public IntakeType of(TenantId t, String key) { return key == null ? IntakeType.LIVE : set.getOrDefault(key, IntakeType.LIVE); }
        @Override public boolean set(TenantId t, String key, IntakeType type, ActorId by) { set.put(key, type); return true; }
    }

    private DocumentPackage created(String sourceKey) {
        PackageRepository packages = mock(PackageRepository.class);
        CaseFieldService fields = mock(CaseFieldService.class);
        when(fields.resolveOrCreate(any(), anyMap())).thenReturn(new CaseFieldSnapshot(BusinessRecordId.generate(), false, List.of()));
        CreatePackageService service = new CreatePackageService(mock(TenantContextService.class),
                mock(CapabilityEnforcementService.class), fields, mock(IntakeLicence.class), packages,
                mock(DomainEventPublisher.class), new AuditService(r -> { })).withSourceIntakeTypes(new Types());
        service.execute(CreatePackageCommand.of(PackageType.FOLDER_INTAKE, Map.of("contractNumber", "C-1"), Map.of(),
                CorrelationId.generate()).withPriority(null, sourceKey), principal);
        ArgumentCaptor<DocumentPackage> saved = ArgumentCaptor.forClass(DocumentPackage.class);
        verify(packages).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void aCaseKeepsItsSourcesIntakeTypeAndAnUploadIsLive() {
        assertEquals(IntakeType.MIGRATION, created(MIGRATION_SOURCE).intakeType());
        assertEquals(IntakeType.LIVE, created(UUID.randomUUID().toString()).intakeType());
        assertEquals(IntakeType.LIVE, created(null).intakeType());
    }

    private DocumentPackage openCase(IntakeType type) {
        return DocumentPackage.createIntake(tenant, PackageType.FOLDER_INTAKE, BusinessRecordId.generate(), null, null,
                ActorId.generate(), PackageMetadata.empty(), SensitivityLevel.STANDARD, type);
    }

    private Optional<DocumentPackage> joined(DocumentPackage open, String arrivingSourceKey) {
        CaseBatchStore store = mock(CaseBatchStore.class);
        PackageRepository packages = mock(PackageRepository.class);
        UUID record = UUID.randomUUID();
        when(store.openCaseFor(tenant, record)).thenReturn(Optional.of(open.id()));
        when(packages.findByIdAndTenantId(open.id(), tenant)).thenReturn(Optional.of(open));
        CaseBatchIntake intake = new CaseBatchIntake(store, packages, mock(PackageLifecycleRepository.class),
                mock(UploadDocumentUseCase.class), mock(SubmitPackageUseCase.class), in -> PdfFileIdentityPort.PdfIdentity.NONE,
                Clock.systemUTC()).withIntakeTypes(new Types());
        return intake.openCase(tenant, CaseBatchIntake.Contract.record(record), arrivingSourceKey);
    }

    @Test
    void anArrivalJoinsOnlyAnOpenCaseOfItsOwnType() {
        DocumentPackage live = openCase(IntakeType.LIVE);
        DocumentPackage migration = openCase(IntakeType.MIGRATION);
        assertEquals(Optional.of(live), joined(live, UUID.randomUUID().toString()));
        assertEquals(Optional.of(migration), joined(migration, MIGRATION_SOURCE));
        assertTrue(joined(live, MIGRATION_SOURCE).isEmpty(), "a migration drop makes its own case");
        assertTrue(joined(migration, UUID.randomUUID().toString()).isEmpty(), "a live drop makes its own case");
    }

    private IntegrationConnection connection(String name, IntegrationDirection direction, IntegrationPurpose purpose) {
        return IntegrationConnection.create(tenant, name, null, purpose, direction, IntegrationProviderType.HTTP_API,
                IntegrationAuthenticationType.NONE, null, "https://example.test/x", null, null, 3, 0, 24, 10, 10_000_000L, 100,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
    }

    @Test
    void anAdminSetsASourcesTypeAndTheChangeIsAuditedWithoutValues() {
        IntegrationConnection inbound = IntegrationConnection.create(tenant, "Old system scanner", null,
                IntegrationPurpose.INGESTION_SOURCE, IntegrationDirection.INBOUND, IntegrationProviderType.SCANNER,
                IntegrationAuthenticationType.NONE, "bridge-0307", null, null, null, 60, 2, 24, 1, 10_000_000L, 100,
                IntegrationAcknowledgementMode.NONE, true, Instant.now());
        IntegrationConnection outbound = connection("Archive", IntegrationDirection.OUTBOUND, IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY);
        // Task 0308: a polling source is stored outbound (LexaVault calls it) and is a receiving source all the same.
        IntegrationConnection polling = IntegrationConnection.create(tenant, "Old system outbox", null,
                IntegrationPurpose.INGESTION_SOURCE, IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
                IntegrationAuthenticationType.NONE, null, "https://example.test/outbox", null, null, 30, 0, 24, 5, 10_000_000L, 100,
                IntegrationPollingScheduleType.INTERVAL, 60, null, null, 10, IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, true, Instant.now());
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        when(connections.findByTenantId(tenant)).thenReturn(List.of(inbound, outbound, polling));
        List<AuditRecord> audits = new ArrayList<>();
        Types types = new Types();
        SourceIntakeTypeService service = new SourceIntakeTypeService(connections, types, new AuditService(audits::add));

        var listed = service.list(tenant);
        assertEquals(List.of(SourceIntakeTypeService.INSTALLED_FOLDER_KEY, inbound.id().value().toString(), polling.id().value().toString()),
                listed.stream().map(SourceIntakeTypeService.SourceType::sourceKey).toList(), "the installed folder and the receiving sources (pushed or polled) only");
        assertTrue(listed.stream().allMatch(s -> s.intakeType() == IntakeType.LIVE), "every source is Live until set");

        var changed = service.set(tenant, principal.actorId(), CorrelationId.generate(), inbound.id().value().toString(), "migration");
        assertEquals(IntakeType.MIGRATION, changed.intakeType());
        assertEquals(IntakeType.MIGRATION, types.of(tenant, inbound.id().value().toString()));
        AuditRecord audit = audits.stream().filter(r -> r.action() == AuditAction.SOURCE_INTAKE_TYPE_CHANGED).findFirst().orElseThrow();
        assertEquals("Intake type changed: from=LIVE, to=MIGRATION, kind=SCANNER", audit.detail());

        service.set(tenant, principal.actorId(), CorrelationId.generate(), inbound.id().value().toString(), "MIGRATION");
        assertEquals(1, audits.stream().filter(r -> r.action() == AuditAction.SOURCE_INTAKE_TYPE_CHANGED).count(), "no change, no audit");

        assertThrows(ValidationException.class, () -> service.set(tenant, principal.actorId(), CorrelationId.generate(),
                outbound.id().value().toString(), "MIGRATION"), "a destination is no intake source");
        assertEquals(IntakeType.MIGRATION, service.set(tenant, principal.actorId(), CorrelationId.generate(),
                polling.id().value().toString(), "MIGRATION").intakeType(), "a polling source can be a migration source");
        assertThrows(ValidationException.class, () -> service.set(tenant, principal.actorId(), CorrelationId.generate(),
                inbound.id().value().toString(), "OLD"));
        assertThrows(ValidationException.class, () -> service.set(tenant, principal.actorId(), CorrelationId.generate(),
                UUID.randomUUID().toString(), "LIVE"));
    }
}
