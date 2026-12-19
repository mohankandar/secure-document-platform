package com.securedoc.platform.application.service;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.intake.command.UploadDocumentCommand;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditOutcome;
import com.securedoc.platform.domain.audit.AuditRecord;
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

/** The installation's antivirus at intake: an infected file is refused, an unscanned one waits, nothing is stored. */
class UploadDocumentAntivirusTest {

    private final TenantId tenantId = TenantId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenantId, "person", Set.of());
    private final PackageRepository packages = mock(PackageRepository.class);
    private final StoragePort storage = mock(StoragePort.class);
    private final ArtifactRepository artifacts = mock(ArtifactRepository.class);
    private final List<AuditRecord> kept = new ArrayList<>();
    private final List<AuditRecord> inTransaction = new ArrayList<>();

    /** A fake antivirus: answers with the verdict given and keeps every file's bytes it was asked about. */
    private static final class FakeScanner implements FileScanPort {
        final FileScanPort.Verdict answer;
        final List<byte[]> scanned = new ArrayList<>();
        FakeScanner(FileScanPort.Verdict answer) { this.answer = answer; }
        @Override public Verdict scan(InputStream content, long length) {
            try { scanned.add(content.readAllBytes()); } catch (java.io.IOException e) { throw new IllegalStateException(e); }
            return answer;
        }
    }

    private UploadDocumentService service(FileScanPort scan) throws Exception {
        TenantContextService tenants = mock(TenantContextService.class);
        when(tenants.resolveAndValidate(any())).thenReturn(Tenant.create("Tenant", "tenant"));
        when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(ArtifactStorageReference.local("t/p/d/ORIGINAL/a"));
        AuditPort audit = new AuditPort() {
            @Override public void record(AuditRecord record) { inTransaction.add(record); }
            @Override public void recordIndependently(AuditRecord record) { kept.add(record); }
        };
        return new UploadDocumentService(tenants, mock(CapabilityEnforcementService.class), mock(IntakeLicence.class),
                packages, mock(DocumentRepository.class), artifacts, storage, in -> Checksum.sha256("a".repeat(64)),
                mock(DomainEventPublisher.class), new AuditService(audit), mock(PdfIntakeValidationPort.class),
                mock(ErasurePort.class)).withFileScan(scan);
    }

    private PackageId packageOf(PackageType type) {
        DocumentPackage pkg = type == PackageType.MANUAL_UPLOAD
                ? DocumentPackage.create(tenantId, type, principal.actorId(), PackageMetadata.empty())
                : DocumentPackage.createIntake(tenantId, type, BusinessRecordId.generate(), "f", "ref", principal.actorId(),
                        PackageMetadata.empty());
        when(packages.findByIdAndTenantId(pkg.id(), tenantId)).thenReturn(Optional.of(pkg));
        return pkg.id();
    }

    @Test
    void anInfectedFileIsRefusedFromEverySourceAndNothingOfItIsStored() throws Exception {
        for (PackageType type : new PackageType[] {PackageType.API_SUBMISSION, PackageType.SCANNER_INTAKE}) {
            PackageId id = packageOf(type);
            UploadDocumentService service = service(new FakeScanner(FileScanPort.Verdict.infected("Test.Signature-1")));
            ValidationException refused = assertThrows(ValidationException.class, () -> service.execute(
                    UploadDocumentCommand.of(id, "Jane Doe statement.pdf", "application/pdf", content("x".getBytes())), principal));
            assertEquals(LvErrorCode.INT_052, refused.lvCode(), type.name());
            assertFalse(refused.getMessage().contains("Jane"), "never the file name");
        }
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
        verify(artifacts, never()).save(any());
        verify(packages, never()).save(any());
    }

    @Test
    void theRefusalIsAuditedWithTheThreatAndNeverTheFileAndIsKeptThroughTheRollback() throws Exception {
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        assertThrows(ValidationException.class, () -> service(new FakeScanner(FileScanPort.Verdict.infected("Test.Signature-1")))
                .execute(UploadDocumentCommand.of(id, "Jane Doe statement.pdf", "application/pdf", content("x".getBytes())),
                        principal));
        assertEquals(1, kept.size(), "recorded in a transaction of its own");
        AuditRecord record = kept.getFirst();
        assertEquals(AuditAction.DOCUMENT_VIRUS_FOUND, record.action());
        assertEquals(AuditOutcome.DENIED, record.outcome());
        assertEquals("code=LV-INT-052 threat=Test.Signature-1", record.detail());
        assertFalse(record.toString().contains("Jane"), "never the file name");
        assertTrue(inTransaction.stream().noneMatch(r -> r.action() == AuditAction.DOCUMENT_UPLOADED));
    }

    @Test
    void aThreatNameThatIsNotAPlainNameIsNotWritten() {
        assertEquals("unnamed", FileScanPort.Verdict.infected("Jane Doe's file.pdf: found").threat());
        assertEquals("unnamed", FileScanPort.Verdict.infected(null).threat());
        assertEquals("unnamed", FileScanPort.Verdict.infected("C:/inbox/claim-form.pdf").threat(), "a path never");
        assertEquals("HEUR:Trojan.Generic", FileScanPort.Verdict.infected("HEUR:Trojan.Generic").threat());
        assertEquals("Win.Test.Sig_HDB-1", FileScanPort.Verdict.infected(" Win.Test.Sig_HDB-1 ").threat());
        assertNull(FileScanPort.Verdict.clean().threat());
    }

    @Test
    void aFileTheAntivirusDidNotAnswerForIsNotTakenInAndWaits() throws Exception {
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        TechnicalDependencyException waits = assertThrows(TechnicalDependencyException.class, () ->
                service(new FakeScanner(FileScanPort.Verdict.notScanned())).execute(
                        UploadDocumentCommand.of(id, "statement.pdf", "application/pdf", content("x".getBytes())), principal));
        assertEquals(TechnicalDependency.ANTIVIRUS, waits.dependency());
        assertEquals(TechnicalFailureCode.ANTIVIRUS_UNAVAILABLE, waits.failureCode());
        assertTrue(waits.retryable(), "sent again later; an answer of 503");
        assertEquals(LvErrorCode.SYS_019, LvErrorCodes.of(waits));
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
        assertTrue(kept.isEmpty(), "not a refusal");
    }

    @Test
    void aCleanFileIsTakenInAndBothCopiesOfAFileWithAPasswordAreScanned() throws Exception {
        FakeScanner scanner = new FakeScanner(FileScanPort.Verdict.clean());
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        byte[] unlocked = "unlocked".getBytes();
        byte[] received = "as received".getBytes();
        assertNotNull(service(scanner).execute(UploadDocumentCommand.of(id, "statement.pdf", "application/pdf",
                content(unlocked), CorrelationId.generate(), null).withAsReceived(content(received)), principal).documentId());
        assertEquals(2, scanner.scanned.size());
        assertArrayEquals(unlocked, scanner.scanned.get(0));
        assertArrayEquals(received, scanner.scanned.get(1));
        verify(storage, times(2)).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void aCopyAsReceivedThatIsInfectedRefusesTheFileToo() throws Exception {
        FileScanPort scanner = new FileScanPort() {
            int asked;
            @Override public Verdict scan(InputStream content, long length) {
                return ++asked == 1 ? Verdict.clean() : Verdict.infected("Test.Signature-2");
            }
        };
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        ValidationException refused = assertThrows(ValidationException.class, () -> service(scanner).execute(
                UploadDocumentCommand.of(id, "statement.pdf", "application/pdf", content("unlocked".getBytes()),
                        CorrelationId.generate(), null).withAsReceived(content("as received".getBytes())), principal));
        assertEquals(LvErrorCode.INT_052, refused.lvCode());
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void withTheAntivirusOffNothingIsScanned() throws Exception {
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        assertFalse(FileScanPort.OFF.on());
        assertNotNull(service(FileScanPort.OFF).execute(
                UploadDocumentCommand.of(id, "statement.pdf", "application/pdf", content("x".getBytes())), principal).documentId());
    }

    private static UploadContent content(byte[] bytes) {
        return new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(bytes); }
            @Override public long contentLength() { return bytes.length; }
        };
    }
}
