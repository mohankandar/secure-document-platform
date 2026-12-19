package com.securedoc.platform.application.service;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.intake.command.UploadDocumentCommand;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.tenant.Tenant;
import com.securedoc.platform.domain.vo.Checksum;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A file already delivered in another case of the entity is refused at intake, before anything is stored. */
class UploadDocumentAlreadyDeliveredTest {

    private static final String SUM = "c".repeat(64);
    private final TenantId tenantId = TenantId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenantId, "person", Set.of());
    private final PackageRepository packages = mock(PackageRepository.class);
    private final StoragePort storage = mock(StoragePort.class);
    private final List<Object[]> asked = new ArrayList<>();

    private UploadDocumentService service(Optional<PackageId> deliveredIn) throws Exception {
        TenantContextService tenants = mock(TenantContextService.class);
        when(tenants.resolveAndValidate(any())).thenReturn(Tenant.create("Tenant", "tenant"));
        when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(ArtifactStorageReference.local("t/p/d/ORIGINAL/a"));
        DeliveredOriginals originals = (tenant, checksum, except) -> {
            asked.add(new Object[]{tenant, checksum, except});
            return deliveredIn;
        };
        return new UploadDocumentService(tenants, mock(CapabilityEnforcementService.class), mock(IntakeLicence.class),
                packages, mock(DocumentRepository.class), mock(ArtifactRepository.class), storage,
                in -> Checksum.sha256(SUM), mock(DomainEventPublisher.class), new AuditService(r -> { }),
                mock(PdfIntakeValidationPort.class), mock(ErasurePort.class)).withDeliveredOriginals(originals);
    }

    private PackageId packageOf(PackageType type) {
        DocumentPackage pkg = DocumentPackage.createIntake(tenantId, type, BusinessRecordId.generate(), "f", "ref",
                principal.actorId(), PackageMetadata.empty());
        when(packages.findByIdAndTenantId(pkg.id(), tenantId)).thenReturn(Optional.of(pkg));
        return pkg.id();
    }

    @Test
    void aFileAlreadyDeliveredIsRefusedNamingTheCaseAndNothingIsStored() throws Exception {
        PackageId earlier = PackageId.generate();
        for (PackageType type : new PackageType[] {PackageType.API_SUBMISSION, PackageType.SCANNER_INTAKE}) {
            PackageId id = packageOf(type);
            UploadDocumentService service = service(Optional.of(earlier));
            ValidationException refused = assertThrows(ValidationException.class, () -> service.execute(
                    UploadDocumentCommand.of(id, "Jane Doe.pdf", "application/pdf", content()), principal));
            assertEquals(LvErrorCode.INT_053, refused.lvCode(), type.name());
            assertEquals("This file was already delivered in case " + earlier.value(), refused.getMessage());
        }
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void theEntitysOwnCasesAreAskedByTheFilesChecksumLeavingOutTheCaseBeingFilled() throws Exception {
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        assertNotNull(service(Optional.empty()).execute(
                UploadDocumentCommand.of(id, "a.pdf", "application/pdf", content()), principal).documentId());
        assertEquals(1, asked.size());
        assertEquals(tenantId, asked.get(0)[0]);
        assertEquals(Checksum.sha256(SUM), asked.get(0)[1]);
        assertEquals(id, asked.get(0)[2]);
        verify(storage).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    private static UploadContent content() {
        byte[] bytes = "x".getBytes();
        return new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(bytes); }
            @Override public long contentLength() { return bytes.length; }
        };
    }
}
