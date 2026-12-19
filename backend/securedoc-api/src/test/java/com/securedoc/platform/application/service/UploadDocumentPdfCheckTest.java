package com.securedoc.platform.application.service;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.intake.command.UploadDocumentCommand;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.tenant.Tenant;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.infrastructure.intake.PdfBoxIntakeValidationAdapter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Task 0023 D4 (#45), D3 (#22) and #55: the server checks a manual or watched-folder file is a readable PDF. */
class UploadDocumentPdfCheckTest {

    private final TenantId tenantId = TenantId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenantId, "person", Set.of());
    private final PackageRepository packages = mock(PackageRepository.class);
    private final StoragePort storage = mock(StoragePort.class);
    private final ArtifactRepository artifacts = mock(ArtifactRepository.class);
    private final ErasurePort erasure = mock(ErasurePort.class);
    private final PdfIntakeValidationPort realPdfCheck = new PdfBoxIntakeValidationAdapter();

    private UploadDocumentService service(PdfIntakeValidationPort pdfCheck) {
        TenantContextService tenants = mock(TenantContextService.class);
        when(tenants.resolveAndValidate(any())).thenReturn(Tenant.create("Tenant", "tenant"));
        ChecksumPort checksum = in -> Checksum.sha256("a".repeat(64));
        try {
            when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString()))
                    .thenReturn(ArtifactStorageReference.local("t/p/d/ORIGINAL/a"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return new UploadDocumentService(tenants, mock(CapabilityEnforcementService.class), mock(IntakeLicence.class),
                packages, mock(DocumentRepository.class), artifacts, storage, checksum,
                mock(DomainEventPublisher.class), new AuditService(r -> { }), pdfCheck, erasure);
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
    void aManualOrWatchedFileThatIsNotAReadablePdfIsRefusedBeforeItIsStored() throws Exception {
        for (PackageType type : new PackageType[] {PackageType.MANUAL_UPLOAD, PackageType.FOLDER_INTAKE}) {
            PackageId id = packageOf(type);
            ValidationException refused = assertThrows(ValidationException.class, () -> service(realPdfCheck).execute(
                    UploadDocumentCommand.of(id, "statement.pdf", "application/pdf", content("not a pdf".getBytes())), principal));
            assertEquals("Uploaded content is not a valid readable PDF", refused.getMessage(), type.name());
        }
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void aReadablePdfIsTakenIn() throws Exception {
        PackageId id = packageOf(PackageType.MANUAL_UPLOAD);
        assertNotNull(service(realPdfCheck).execute(
                UploadDocumentCommand.of(id, "statement.pdf", "application/pdf", content(onePagePdf())), principal).documentId());
        verify(storage).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void anUnlockedFileIsStoredWithTheFileAsItWasReceived() throws Exception {
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        byte[] unlocked = onePagePdf();
        byte[] received = "locked bytes as sent".getBytes();
        service(mock(PdfIntakeValidationPort.class)).execute(UploadDocumentCommand.of(id, "statement.pdf",
                "application/pdf", content(unlocked), CorrelationId.generate(), null).withAsReceived(content(received)),
                principal);

        var paths = org.mockito.ArgumentCaptor.forClass(String.class);
        var sizes = org.mockito.ArgumentCaptor.forClass(Long.class);
        verify(storage, times(2)).storeForPackage(eq(tenantId), eq(id), paths.capture(), any(), sizes.capture(),
                eq("application/pdf"));
        assertTrue(paths.getAllValues().get(0).contains("/ORIGINAL/"), paths.getAllValues().get(0));
        assertTrue(paths.getAllValues().get(1).contains("/ORIGINAL_AS_RECEIVED/"), paths.getAllValues().get(1));
        assertEquals(java.util.List.of((long) unlocked.length, (long) received.length), sizes.getAllValues());

        var saved = org.mockito.ArgumentCaptor.forClass(com.securedoc.platform.domain.artifact.Artifact.class);
        verify(artifacts, times(2)).save(saved.capture());
        assertEquals(java.util.List.of(com.securedoc.platform.domain.artifact.ArtifactType.ORIGINAL,
                        com.securedoc.platform.domain.artifact.ArtifactType.ORIGINAL_AS_RECEIVED),
                saved.getAllValues().stream().map(com.securedoc.platform.domain.artifact.Artifact::artifactType).toList());
        assertTrue(saved.getAllValues().stream().allMatch(com.securedoc.platform.domain.artifact.Artifact::isAvailable));
        assertEquals(saved.getAllValues().get(0).documentId(), saved.getAllValues().get(1).documentId(),
                "both belong to the one document");
    }

    @Test
    void whenTheFileAsReceivedCannotBeStoredTheUnlockedCopyIsErasedAndNothingIsSaved() throws Exception {
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        UploadDocumentService service = service(mock(PdfIntakeValidationPort.class));
        ArtifactStorageReference unlocked = ArtifactStorageReference.local("t/p/d/ORIGINAL/a");
        when(storage.storeForPackage(any(), any(), contains("/ORIGINAL/"), any(), anyLong(), anyString()))
                .thenReturn(unlocked);
        when(storage.storeForPackage(any(), any(), contains("/ORIGINAL_AS_RECEIVED/"), any(), anyLong(), anyString()))
                .thenThrow(new IllegalStateException("storage down"));
        var command = UploadDocumentCommand.of(id, "statement.pdf", "application/pdf", content(onePagePdf()),
                CorrelationId.generate(), null).withAsReceived(content("locked bytes as sent".getBytes()));

        assertThrows(IllegalStateException.class, () -> service.execute(command, principal));
        verify(erasure).eraseUnsavedFile(eq(id), argThat(file -> file.artifactType() == ArtifactType.ORIGINAL
                && unlocked.equals(file.storageReference())), argThat(reason -> "upload-not-saved".equals(reason.rule())));
        verify(storage, never()).delete(any());
        verify(artifacts, never()).save(any());
        verify(packages, never()).save(any());
    }

    @Test
    void anOrdinaryFileIsStoredOnce() throws Exception {
        PackageId id = packageOf(PackageType.API_SUBMISSION);
        service(mock(PdfIntakeValidationPort.class)).execute(
                UploadDocumentCommand.of(id, "statement.pdf", "application/pdf", content(onePagePdf())), principal);
        verify(storage, times(1)).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
        verify(artifacts, times(1)).save(any());
    }

    @Test
    void aFileWithAScriptIsTakenInAndTheIntakeAuditCountsItByKindOnly() throws Exception {
        java.util.List<com.securedoc.platform.domain.audit.AuditRecord> audits = new java.util.ArrayList<>();
        UploadDocumentService service = new UploadDocumentService(tenantsFor(), mock(CapabilityEnforcementService.class),
                mock(IntakeLicence.class), packages, mock(DocumentRepository.class), artifacts, storage,
                in -> Checksum.sha256("a".repeat(64)), mock(DomainEventPublisher.class), new AuditService(audits::add),
                realPdfCheck, erasure);
        byte[] scripted;
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.getDocumentCatalog().setOpenAction(
                    new org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript("app.alert('made up');"));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            scripted = out.toByteArray();
        }
        service.execute(UploadDocumentCommand.of(packageOf(PackageType.MANUAL_UPLOAD), "Jane Doe form.pdf",
                "application/pdf", content(scripted)), principal);
        var uploaded = audits.stream().filter(r -> r.action() == com.securedoc.platform.domain.audit.AuditAction.DOCUMENT_UPLOADED)
                .findFirst().orElseThrow();
        assertTrue(uploaded.detail().endsWith(", riskyContent=javascript:1;actions:1;embeddedFiles:0;xfa:false"),
                uploaded.detail());
        assertFalse(uploaded.detail().contains("app.alert") || uploaded.detail().contains("Jane"), "counts only");

        audits.clear();
        service.execute(UploadDocumentCommand.of(packageOf(PackageType.MANUAL_UPLOAD), "statement.pdf",
                "application/pdf", content(onePagePdf())), principal);
        assertFalse(audits.getFirst().detail().contains("riskyContent"), "nothing said when it holds none");
    }

    /**
     * A watched-folder file is read from disk at each read: one changed in the drop folder after the gate checked it is
     * checked and scanned again before it is stored, never stored on the gate's word for other bytes.
     */
    @Test
    void aFolderFileChangedAfterItsCheckIsCheckedAndScannedAgainBeforeItIsStored() throws Exception {
        byte[] checked = onePagePdf();
        byte[] changed;
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.addPage(new PDPage());
            document.save(out);
            changed = out.toByteArray();
        }
        boolean[] onDisk = {false};
        UploadContent fromDisk = new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(onDisk[0] ? changed : checked); }
            @Override public long contentLength() { return onDisk[0] ? changed.length : checked.length; }
        };
        java.util.List<byte[]> scanned = new java.util.ArrayList<>();
        FileScanPort antivirus = (in, length) -> {
            try { scanned.add(in.readAllBytes()); } catch (java.io.IOException e) { throw new IllegalStateException(e); }
            return FileScanPort.Verdict.clean();
        };
        var gate = new com.securedoc.platform.application.intake.accept.IntakeAcceptGate(realPdfCheck,
                com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT, antivirus, null);
        var who = new com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Audit(tenantId,
                principal.actorId(), "WatchedFolderDrop", "folder/drop", CorrelationId.generate());
        UploadContent marked = gate.check(com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source.FOLDER,
                "application/pdf", fromDisk, null, com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits.NONE,
                who);
        UploadDocumentService service = new UploadDocumentService(tenantsFor(), mock(CapabilityEnforcementService.class),
                mock(IntakeLicence.class), packages, mock(DocumentRepository.class), artifacts, storage,
                new com.securedoc.platform.infrastructure.checksum.Sha256ChecksumAdapter(), mock(DomainEventPublisher.class),
                new AuditService(r -> { }), realPdfCheck, erasure).withFileScan(antivirus);

        // Unchanged: taken in on the gate's mark, not scanned again.
        service.execute(UploadDocumentCommand.of(packageOf(PackageType.FOLDER_INTAKE), "a.pdf", "application/pdf", marked),
                principal);
        assertEquals(1, scanned.size(), "the gate's scan only");

        // Changed in the drop folder since: the bytes that are stored are scanned.
        onDisk[0] = true;
        service.execute(UploadDocumentCommand.of(packageOf(PackageType.FOLDER_INTAKE), "a.pdf", "application/pdf", marked),
                principal);
        assertEquals(2, scanned.size(), "scanned again at the upload");
        assertArrayEquals(changed, scanned.get(1), "what is stored is what was scanned");

        // Changed into something that is no longer a readable PDF: refused, never stored on the mark.
        onDisk[0] = false;
        UploadContent swapped = new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream("not a pdf".getBytes()); }
            @Override public long contentLength() { return 9; }
        };
        UploadContent markedThenSwapped = gate.check(
                com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source.FOLDER, "application/pdf",
                new UploadContent() {
                    int reads;
                    @Override public InputStream openStream() {
                        return reads++ < 2 ? fromDisk.openStream() : swapped.openStream();
                    }
                    @Override public long contentLength() { return reads < 2 ? fromDisk.contentLength() : 9; }
                }, null, com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits.NONE, who);
        ValidationException refused = assertThrows(ValidationException.class, () -> service.execute(
                UploadDocumentCommand.of(packageOf(PackageType.FOLDER_INTAKE), "a.pdf", "application/pdf",
                        markedThenSwapped), principal));
        assertEquals("Uploaded content is not a valid readable PDF", refused.getMessage());
    }

    /**
     * With work copies (as installed), a watched-folder file is read from the folder once, at the gate: a change on disk
     * after that is never stored, and what is stored is exactly what was checked and scanned.
     */
    @Test
    void aFolderFileChangedOnDiskAfterIntakeIsStoredExactlyAsScanned() throws Exception {
        byte[] checked = onePagePdf();
        byte[][] onDisk = {checked};
        UploadContent fromDisk = new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(onDisk[0]); }
            @Override public long contentLength() { return onDisk[0].length; }
        };
        java.util.List<byte[]> scanned = new java.util.ArrayList<>();
        FileScanPort antivirus = (in, length) -> {
            try { scanned.add(in.readAllBytes()); } catch (java.io.IOException e) { throw new IllegalStateException(e); }
            return FileScanPort.Verdict.clean();
        };
        int[] open = {0};
        WorkCopyPort copies = in -> {
            byte[] bytes = in.readAllBytes();
            open[0]++;
            return new WorkCopyPort.WorkCopy() {
                @Override public InputStream openStream() { return new ByteArrayInputStream(bytes); }
                @Override public long contentLength() { return bytes.length; }
                @Override public void close() { open[0]--; }
            };
        };
        var gate = new com.securedoc.platform.application.intake.accept.IntakeAcceptGate(realPdfCheck,
                com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT, antivirus, null).withWorkCopies(copies);
        var who = new com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Audit(tenantId,
                principal.actorId(), "WatchedFolderDrop", "folder/drop", CorrelationId.generate());
        var marked = gate.check(com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source.FOLDER,
                "application/pdf", fromDisk, null, com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits.NONE,
                who);
        TenantContextService tenants = tenantsFor(); // before the storage answer below: it stubs the storage too
        java.util.List<byte[]> stored = new java.util.ArrayList<>();
        when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString())).thenAnswer(call -> {
            stored.add(((InputStream) call.getArgument(3)).readAllBytes());
            return ArtifactStorageReference.local("ref-" + stored.size());
        });
        UploadDocumentService service = new UploadDocumentService(tenants, mock(CapabilityEnforcementService.class),
                mock(IntakeLicence.class), packages, mock(DocumentRepository.class), artifacts, storage,
                new com.securedoc.platform.infrastructure.checksum.Sha256ChecksumAdapter(), mock(DomainEventPublisher.class),
                new AuditService(r -> { }), realPdfCheck, erasure).withFileScan(antivirus).withWorkCopies(copies);

        onDisk[0] = "changed in the drop folder after intake".getBytes();
        service.execute(UploadDocumentCommand.of(packageOf(PackageType.FOLDER_INTAKE), "a.pdf", "application/pdf", marked),
                principal);
        assertEquals(1, scanned.size(), "scanned once, at the gate");
        assertArrayEquals(scanned.get(0), stored.get(0), "stored exactly as scanned");
        assertArrayEquals(checked, stored.get(0));
        marked.close();
        assertEquals(0, open[0]);

        // A drop resumed after a restart reaches the upload unchecked: read once into a copy here, stored from it, deleted.
        onDisk[0] = checked;
        service.execute(UploadDocumentCommand.of(packageOf(PackageType.FOLDER_INTAKE), "a.pdf", "application/pdf", fromDisk),
                principal);
        assertEquals(2, scanned.size());
        assertArrayEquals(scanned.get(1), stored.get(1));
        assertEquals(0, open[0], "the upload deletes the copy it made");
    }

    private TenantContextService tenantsFor() {
        TenantContextService tenants = mock(TenantContextService.class);
        when(tenants.resolveAndValidate(any())).thenReturn(Tenant.create("Tenant", "tenant"));
        try {
            when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString()))
                    .thenReturn(ArtifactStorageReference.local("t/p/d/ORIGINAL/a"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return tenants;
    }

    @Test
    void machineIntakeFilesAreNotParsedASecondTime() {
        PdfIntakeValidationPort pdfCheck = mock(PdfIntakeValidationPort.class);
        for (PackageType type : new PackageType[] {PackageType.API_SUBMISSION, PackageType.SCANNER_INTAKE}) {
            PackageId id = packageOf(type);
            service(pdfCheck).execute(UploadDocumentCommand.of(id, "scan.pdf", "application/pdf", content("x".getBytes())), principal);
        }
        verifyNoInteractions(pdfCheck);
    }

    @Test
    void aFileOverTheInstallationsSizeLimitIsRefusedBeforeItIsReadOrStored() {
        UploadContent big = new UploadContent() {
            @Override public InputStream openStream() { throw new AssertionError("never read"); }
            @Override public long contentLength() { return 251L * 1024 * 1024; }
        };
        for (PackageType type : new PackageType[] {PackageType.MANUAL_UPLOAD, PackageType.FOLDER_INTAKE}) {
            PackageId id = packageOf(type);
            ValidationException refused = assertThrows(ValidationException.class, () -> service(realPdfCheck).execute(
                    UploadDocumentCommand.of(id, "big.pdf", "application/pdf", big), principal));
            assertEquals(com.securedoc.platform.domain.error.LvErrorCode.INT_004, refused.lvCode(), type.name());
            assertEquals("The file is larger than 250 MB", refused.getMessage());
        }
        PackageId id = packageOf(PackageType.MANUAL_UPLOAD);
        ValidationException lower = assertThrows(ValidationException.class, () -> service(realPdfCheck)
                .withFileSizeLimit(new com.securedoc.platform.domain.document.FileSizeLimit(1024 * 1024))
                .execute(UploadDocumentCommand.of(id, "big.pdf", "application/pdf", content(new byte[1024 * 1024 + 1])),
                        principal));
        assertEquals("The file is larger than 1 MB", lower.getMessage(), "the installation's own value");
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void anEmptyFileIsSaidToBeEmpty() {
        PackageId id = packageOf(PackageType.MANUAL_UPLOAD);
        ValidationException refused = assertThrows(ValidationException.class, () -> service(realPdfCheck).execute(
                UploadDocumentCommand.of(id, "empty.pdf", "application/pdf", content(new byte[0])), principal));
        assertEquals("The file is empty", refused.getMessage());
    }

    @Test
    void theTypeOrNameSentIsNotRepeated() {
        PackageId id = packageOf(PackageType.MANUAL_UPLOAD);
        ValidationException type = assertThrows(ValidationException.class, () -> service(realPdfCheck).execute(
                UploadDocumentCommand.of(id, "a.docx", "application/x-jane-doe", content("x".getBytes())), principal));
        assertEquals("Only PDF files can be uploaded (application/pdf)", type.getMessage());
        ValidationException name = assertThrows(ValidationException.class, () -> service(realPdfCheck).execute(
                UploadDocumentCommand.of(id, "clients/Jane Doe.pdf", "application/pdf", content("x".getBytes())), principal));
        assertEquals("FileName must not contain path separators", name.getMessage());
    }

    /* Task 0038: the case limits, however the case is filled. */

    @Test
    void aManualOrWatchedPdfOfMoreThanFiveHundredPagesIsRefusedBeforeItIsStored() throws Exception {
        byte[] over = pdfOf(501);
        for (PackageType type : new PackageType[] {PackageType.MANUAL_UPLOAD, PackageType.FOLDER_INTAKE}) {
            PackageId id = packageOf(type);
            ValidationException refused = assertThrows(ValidationException.class, () -> service(realPdfCheck).execute(
                    UploadDocumentCommand.of(id, "big.pdf", "application/pdf", content(over)), principal));
            assertEquals(com.securedoc.platform.domain.error.LvErrorCode.INT_028, refused.lvCode(), type.name());
            assertFalse(refused.getMessage().contains("big"), "never the file name");
        }
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
        PackageId id = packageOf(PackageType.MANUAL_UPLOAD);
        assertNotNull(service(realPdfCheck).execute(
                UploadDocumentCommand.of(id, "limit.pdf", "application/pdf", content(pdfOf(500))), principal).documentId(),
                "500 pages is taken in");
    }

    @Test
    void aCaseHoldsUpToFiftyFilesHoweverItIsFilled() {
        PdfIntakeValidationPort onePage = in -> new PdfIntakeValidationPort.PdfInfo(1);
        for (PackageType type : new PackageType[] {PackageType.MANUAL_UPLOAD, PackageType.FOLDER_INTAKE,
                PackageType.API_SUBMISSION, PackageType.SCANNER_INTAKE}) {
            PackageId id = packageOf(type);
            UploadDocumentService service = service(onePage);
            for (int i = 0; i < 50; i++) {
                service.execute(UploadDocumentCommand.of(id, "f" + i + ".pdf", "application/pdf", content("x".getBytes())),
                        principal);
            }
            ValidationException refused = assertThrows(ValidationException.class, () -> service.execute(
                    UploadDocumentCommand.of(id, "f50.pdf", "application/pdf", content("x".getBytes())), principal));
            assertEquals(com.securedoc.platform.domain.error.LvErrorCode.INT_029, refused.lvCode(), type.name());
            assertEquals("The case already holds 50 files", refused.getMessage());
        }
    }


    /* Task 0104: a file of a delivered case's next batch. */

    private DocumentPackage casIn(com.securedoc.platform.domain.document.PackageStatus status) {
        DocumentPackage pkg = DocumentPackage.reconstitute(PackageId.generate(), tenantId, PackageType.FOLDER_INTAKE, null,
                null, null, principal.actorId(), java.time.Instant.now(), status, PackageMetadata.empty(),
                new java.util.ArrayList<>(), java.time.Instant.now());
        when(packages.findByIdAndTenantId(pkg.id(), tenantId)).thenReturn(Optional.of(pkg));
        return pkg;
    }

    @Test
    void aFileOfTheNextBatchJoinsTheDeliveredCaseUnderTheIdItsBatchGaveIt() throws Exception {
        DocumentPackage delivered = casIn(com.securedoc.platform.domain.document.PackageStatus.COMPLETED);
        DocumentId given = DocumentId.generate();
        var result = service(realPdfCheck).execute(UploadDocumentCommand.forNextBatch(delivered.id(), "v2.pdf",
                "application/pdf", content(onePagePdf()), CorrelationId.generate(), null, given), principal);
        assertEquals(given, result.documentId());
        assertEquals(1, delivered.documents().size());
        assertEquals(given, delivered.documents().getFirst().id());
    }

    @Test
    void aFileOfTheNextBatchIsNotStoredWhileTheCaseIsBusy() throws Exception {
        for (var busy : new com.securedoc.platform.domain.document.PackageStatus[] {
                com.securedoc.platform.domain.document.PackageStatus.PROCESSING,
                com.securedoc.platform.domain.document.PackageStatus.CREATED}) {
            DocumentPackage pkg = casIn(busy);
            byte[] pdf = onePagePdf();
            assertThrows(com.securedoc.platform.domain.error.CodedStateException.class, () -> service(realPdfCheck).execute(
                    UploadDocumentCommand.forNextBatch(pkg.id(), "v2.pdf", "application/pdf", content(pdf),
                            CorrelationId.generate(), null, DocumentId.generate()), principal), busy.name());
        }
        verify(storage, never()).storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void anOrdinaryUploadToADeliveredCaseIsStillRefused() throws Exception {
        DocumentPackage delivered = casIn(com.securedoc.platform.domain.document.PackageStatus.COMPLETED);
        byte[] pdf = onePagePdf();
        assertThrows(com.securedoc.platform.domain.error.CodedStateException.class, () -> service(realPdfCheck).execute(
                UploadDocumentCommand.of(delivered.id(), "v2.pdf", "application/pdf", content(pdf)), principal));
    }
    private static byte[] pdfOf(int pages) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) document.addPage(new PDPage());
            document.save(out);
            return out.toByteArray();
        }
    }

    private static UploadContent content(byte[] bytes) {
        return new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(bytes); }
            @Override public long contentLength() { return bytes.length; }
        };
    }

    private static byte[] onePagePdf() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(out);
            return out.toByteArray();
        }
    }
}
