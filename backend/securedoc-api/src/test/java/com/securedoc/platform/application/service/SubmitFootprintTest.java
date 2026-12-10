package com.securedoc.platform.application.service;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.footprint.CaseFootprintRecorder;
import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.application.intake.command.SubmitPackageCommand;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Task 0311: a submitted case gets its INTAKE footprint row in the same transaction as the submit. */
class SubmitFootprintTest {
    private final TenantId tenant = TenantId.generate();
    private final AuthenticatedPrincipal person = AuthenticatedPrincipal.of(ActorId.generate(), tenant, "person", Set.of());
    private final PackageRepository packages = mock(PackageRepository.class);
    private final DomainEventPublisher events = mock(DomainEventPublisher.class);
    private final List<String> steps = new ArrayList<>();
    private final DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.API_SUBMISSION, ActorId.generate(),
            PackageMetadata.empty());

    {
        for (String name : List.of("a.pdf", "b.pdf")) {
            pkg.addDocument(Document.create(tenant, pkg.id(), FileName.of(name), MimeType.of("application/pdf"), 5,
                    Checksum.sha256("0".repeat(64)), DocumentType.PDF));
        }
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        doAnswer(i -> steps.add("save")).when(packages).save(any());
    }

    private SubmitPackageService service(CaseFootprintRecorder recorder) {
        return new SubmitPackageService(mock(TenantContextService.class), mock(CapabilityEnforcementService.class),
                mock(IntakeLicence.class), packages, events, mock(AuditService.class))
                .withFootprint(recorder, work -> {
                    steps.add("begin");
                    work.run();
                    steps.add("commit");
                });
    }

    @Test
    void theSubmitAndItsIntakeRowAreOneTransaction() {
        List<FootprintEvent> written = new ArrayList<>();
        service(new CaseFootprintRecorder(e -> {
            steps.add("footprint");
            written.add(e);
        }, null, Clock.systemUTC())).execute(SubmitPackageCommand.of(pkg.id(), CorrelationId.generate()), person);

        assertEquals(List.of("begin", "save", "footprint", "commit"), steps);
        assertEquals(FootprintEvent.Kind.INTAKE, written.getFirst().kind());
        assertEquals(Map.of("intakeType", "LIVE", "documents", 2), written.getFirst().about());
        verify(events).publish(any());
    }

    @Test
    void aFootprintThatCannotBeWrittenStopsTheSubmit() {
        CaseFootprintRecorder broken = new CaseFootprintRecorder(e -> {
            throw new IllegalStateException("database refused");
        }, null, Clock.systemUTC());
        assertThrows(IllegalStateException.class, () -> service(broken)
                .execute(SubmitPackageCommand.of(pkg.id(), CorrelationId.generate()), person));
        assertTrue(!steps.contains("commit"), "the transaction rolls back: no submitted case without its row");
        verifyNoInteractions(events);
    }
}
