package com.securedoc.platform.application.manual.service;

import com.securedoc.platform.application.audit.query.AuditRecordFilter;
import com.securedoc.platform.application.audit.query.AuditRecordSummary;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.manual.command.AddManualRedactionRegionCommand;
import com.securedoc.platform.application.manual.command.ManualFallbackCommand;
import com.securedoc.platform.application.manual.command.RemoveManualRedactionRegionCommand;
import com.securedoc.platform.application.manual.command.SubmitManualFallbackCommand;
import com.securedoc.platform.application.port.in.GetTechnicalExceptionQuery;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.model.TechnicalExceptionDetail;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.application.port.out.OriginalPdfPagesPort;
import com.securedoc.platform.domain.processing.ProcessingIncident;
import com.securedoc.platform.domain.processing.ProcessingStage;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ManualFallbackServiceTest {
    @Test
    void eligibilityCheckDoesNotMutateAnEligiblePackage() {
        Fixture f = new Fixture("AI_ANALYSIS");
        f.service.validateEligibility(new ManualFallbackCommand(
                f.pkg.id(), f.tenantId, f.actorId, f.correlationId));
        assertEquals(PackageStatus.FAILED, f.pkg.status());
        assertEquals(DocumentStatus.FAILED, f.document.status());
        assertTrue(f.audit.records.isEmpty(), "read-only eligibility must not produce activity");
    }

    /** Task 0151 (owner rule): the step that stopped no longer matters; only the file does. Was: only AI_ANALYSIS. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"SENSITIVE_DETECTION", "REDACTION", "VERIFICATION",
            "AI_ANALYSIS", "UNKNOWN"})
    void aStoppedCaseWhoseFileOpensIsEligibleWhateverStepStopped(String failedStage) {
        Fixture f = new Fixture(failedStage);
        assertDoesNotThrow(() -> f.service.validateEligibility(f.command()));
        assertEquals(PackageStatus.FAILED, f.pkg.status());
        assertEquals(DocumentStatus.FAILED, f.document.status());
        assertEquals(1, f.opened.size(), "the kept original was opened");
    }

    @Test
    void d21sCaseStoppedInFindCanBeContinuedAndSaysTheReferenceItWasGiven() {
        Fixture f = new Fixture("SENSITIVE_DETECTION");
        f.incidents.reference = "R-01JD21";
        assertDoesNotThrow(() -> f.service.validateEligibility(f.command()));
        assertEquals(Optional.of("R-01JD21"), f.service.itReference(f.command()));
        f.service.execute(f.command());
        assertEquals(DocumentStatus.REDACTING, f.document.status());
        assertTrue(f.audit.records.stream().anyMatch(r -> r.detail() != null
                && r.detail().contains("failedStage=SENSITIVE_DETECTION")), "the audit names the real stage");
    }

    @Test
    void aDocumentStoppedWhileItsTextWasReadTakesItsPagesFromTheOriginalAndCanBeRedactedByHand() {
        Fixture f = new Fixture("TEXT_EXTRACTION", false);
        f.originalPages = List.of(Page.of(1, 612, 792), Page.of(2, 612, 792), Page.of(3, 595, 842));
        assertEquals(0, f.document.pageCount(), "TEXT stopped: no pages were read");
        assertDoesNotThrow(() -> f.service.validateEligibility(f.command()));
        assertEquals(0, f.document.pageCount(), "the check changes nothing");

        f.service.execute(f.command());
        assertEquals(DocumentStatus.REDACTING, f.document.status());
        assertEquals(3, f.document.pageCount(), "the pages come from the kept original");
        var region = f.service.execute(new AddManualRedactionRegionCommand(f.pkg.id(), f.document.id(), 3,
                EntityType.SSN, 0.10, 0.20, 0.25, 0.04, f.tenantId, f.actorId, f.correlationId));
        assertEquals(FindingStatus.CONFIRMED, f.findings.findByIdAndTenantId(region.findingId(), f.tenantId).orElseThrow().status());
    }

    @Test
    void refusedWhenTheOriginalIsMissing() {
        Fixture f = new Fixture("SENSITIVE_DETECTION");
        f.artifacts.original.delete();
        assertRefused(f, "it is missing");
    }

    @Test
    void refusedWhenTheStoredFileCannotBeReadBack() {
        Fixture f = new Fixture("SENSITIVE_DETECTION");
        f.storageFails = true;
        assertRefused(f, "it is missing");
    }

    @Test
    void refusedWhenTheOriginalIsDamaged() {
        Fixture f = new Fixture("SENSITIVE_DETECTION");
        f.problem = OriginalPdfPagesPort.Problem.DAMAGED;
        assertRefused(f, "it is damaged");
    }

    @Test
    void refusedWhenTheOriginalIsPasswordProtected() {
        Fixture f = new Fixture("TEXT_EXTRACTION", false);
        f.problem = OriginalPdfPagesPort.Problem.PASSWORD_PROTECTED;
        assertRefused(f, "it is password-protected");
    }

    @Test
    void refusedWhenTheOriginalHasNoPages() {
        Fixture f = new Fixture("TEXT_EXTRACTION", false);
        f.problem = OriginalPdfPagesPort.Problem.NO_PAGES;
        assertRefused(f, "it has no pages");
    }

    @Test
    void refusedWhileAStepOnTheCaseIsStillRunning() {
        Fixture f = new Fixture("SENSITIVE_DETECTION");
        Document running = Document.create(f.tenantId, f.pkg.id(), FileName.of("second.pdf"), MimeType.pdf(), 100,
                Checksum.sha256("second"), DocumentType.PDF);
        running.startExtraction();
        f.documents.others.add(running);
        ValidationException refused = assertThrows(ValidationException.class, () -> f.service.validateEligibility(f.command()));
        assertTrue(refused.getMessage().contains("still running"), refused.getMessage());
    }

    @Test
    void withoutAWayToOpenTheFileUnknownPagesAreRefused() {
        Fixture f = new Fixture("TEXT_EXTRACTION", false);
        ManualFallbackService plain = new ManualFallbackService(f.packages, f.documents, f.findings, f.artifacts,
                new FakePolicyRepository(), f.audit, f.technical, f.dispatcher, new AuditService(f.audit));
        ValidationException refused = assertThrows(ValidationException.class, () -> plain.validateEligibility(f.command()));
        assertTrue(refused.getMessage().contains("no known pages"), refused.getMessage());
    }

    private static void assertRefused(Fixture f, String why) {
        ValidationException refused = assertThrows(ValidationException.class, () -> f.service.validateEligibility(f.command()));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.REV_008, refused.lvCode());
        assertEquals("This case can't be continued by hand: the document itself can't be opened (" + why + ").",
                refused.getMessage());
        assertThrows(ValidationException.class, () -> f.service.execute(f.command()));
        assertEquals(PackageStatus.FAILED, f.pkg.status());
        assertEquals(DocumentStatus.FAILED, f.document.status());
    }

    @Test
    void startsAiFailureFallbackWithoutDiscardingPagesAndCreatesConfirmedManualRegion() {
        Fixture f = new Fixture("AI_ANALYSIS");
        var detail = f.service.execute(new ManualFallbackCommand(f.pkg.id(), f.tenantId, f.actorId, f.correlationId));
        assertEquals(PackageStatus.IN_REVIEW, f.pkg.status());
        assertEquals(DocumentStatus.REDACTING, f.document.status());
        assertEquals(2, f.document.pageCount(), "manual fallback must preserve extraction/OCR page metadata");
        assertEquals(1, detail.documents().size());

        var region = f.service.execute(new AddManualRedactionRegionCommand(
                f.pkg.id(), f.document.id(), 1, EntityType.SSN,
                0.10, 0.20, 0.25, 0.04, f.tenantId, f.actorId, f.correlationId));
        Finding finding = f.findings.findByIdAndTenantId(region.findingId(), f.tenantId).orElseThrow();
        assertEquals(FindingStatus.CONFIRMED, finding.status());
        assertEquals("MANUAL_FALLBACK", finding.detectorSource().detectorName());
        assertTrue(finding.location().hasBoundingBox());
        assertTrue(f.audit.records.stream().noneMatch(r -> r.detail() != null && r.detail().contains("123-45")));
    }

    @Test
    void requiresBusinessReviewAttestationAndDispatchesNormalPipelineExactlyOnce() {
        Fixture f = new Fixture("AI_ANALYSIS");
        f.service.execute(new ManualFallbackCommand(f.pkg.id(), f.tenantId, f.actorId, f.correlationId));
        var region = f.service.execute(new AddManualRedactionRegionCommand(
                f.pkg.id(), f.document.id(), 2, EntityType.CREDIT_SCORE,
                0.25, 0.35, 0.12, 0.04, f.tenantId, f.actorId, f.correlationId));

        assertThrows(ValidationException.class, () -> f.service.execute(new SubmitManualFallbackCommand(
                f.pkg.id(), f.tenantId, f.actorId, f.correlationId, false)));
        assertEquals(0, f.dispatcher.commands.size());

        f.service.execute(new RemoveManualRedactionRegionCommand(
                f.pkg.id(), region.findingId(), f.tenantId, f.actorId, f.correlationId));
        assertEquals(FindingStatus.OVERRIDDEN,
                f.findings.findByIdAndTenantId(region.findingId(), f.tenantId).orElseThrow().status());

        f.service.execute(new SubmitManualFallbackCommand(
                f.pkg.id(), f.tenantId, f.actorId, f.correlationId, true));
        assertEquals(PackageStatus.PROCESSING, f.pkg.status());
        assertEquals(1, f.dispatcher.commands.size());
        assertEquals(f.pkg.id(), f.dispatcher.commands.get(0).packageId());
    }

    private static final class Fixture {
        final TenantId tenantId = TenantId.generate();
        final ActorId actorId = ActorId.generate();
        final CorrelationId correlationId = CorrelationId.generate();
        final DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        final Document document = Document.create(tenantId, pkg.id(), FileName.of("fallback.pdf"), MimeType.pdf(), 100,
                Checksum.sha256("fixture"), DocumentType.PDF);
        final MutablePackageRepository packages = new MutablePackageRepository(pkg);
        final MutableDocumentRepository documents = new MutableDocumentRepository(document);
        final MutableFindingRepository findings = new MutableFindingRepository();
        final MutableArtifactRepository artifacts;
        final MutableAudit audit = new MutableAudit();
        final CapturingDispatcher dispatcher = new CapturingDispatcher();
        final GetTechnicalExceptionQuery technical;
        final ManualFallbackService service;
        final FakeIncidents incidents = new FakeIncidents();
        /** Task 0151: what the kept original holds, as the PDF port reads it. */
        List<Page> originalPages = List.of(Page.of(1, 612, 792), Page.of(2, 612, 792));
        OriginalPdfPagesPort.Problem problem;
        boolean storageFails;
        final List<ArtifactStorageReference> opened = new ArrayList<>();

        Fixture(String failedStage) {
            this(failedStage, true);
        }

        /** {@code pagesRead}: false when the document stopped before or while its text was read. */
        Fixture(String failedStage, boolean pagesRead) {
            pkg.addDocument(document); pkg.submit(); pkg.startProcessing();
            document.startExtraction();
            if (pagesRead) {
                document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic page one"),
                        Page.withText(2, 612, 792, "synthetic page two")));
            }
            document.fail(); pkg.fail();

            Artifact original = Artifact.create(tenantId, document.id(), ArtifactType.ORIGINAL,
                    MimeType.pdf(), 100, Checksum.sha256("original"));
            original.markAvailable(ArtifactStorageReference.local("fallback.pdf"));
            artifacts = new MutableArtifactRepository(original);

            technical = (packageId, queryTenant) -> new TechnicalExceptionDetail(
                    packageId, document.id(), "FAILED", "DEPENDENCY_RESPONSE_ERROR", failedStage,
                    "AI", "AI_INVALID_RESPONSE", false, 2, Instant.now(), correlationId.toString(),
                    Instant.now().plusSeconds(3600), "safe diagnostic");
            com.securedoc.platform.application.port.out.StoragePort storage =
                    new com.securedoc.platform.application.port.out.StoragePort() {
                @Override public ArtifactStorageReference store(TenantId tenant, String path, java.io.InputStream content,
                                                                long sizeBytes, String mimeType) {
                    throw new UnsupportedOperationException();
                }
                @Override public java.io.InputStream retrieve(ArtifactStorageReference reference) {
                    if (storageFails) throw new IllegalStateException("not stored");
                    opened.add(reference);
                    return new java.io.ByteArrayInputStream("%PDF-fake".getBytes());
                }
                @Override public void delete(ArtifactStorageReference reference) { }
            };
            OriginalPdfPagesPort pdf = content -> problem != null ? OriginalPdfPagesPort.Result.refused(problem)
                    : OriginalPdfPagesPort.Result.of(originalPages);
            service = new ManualFallbackService(packages, documents, findings, artifacts,
                    new FakePolicyRepository(), audit, technical, dispatcher, new AuditService(audit),
                    incidents.service()).withOriginalPages(storage, pdf);
        }

        ManualFallbackCommand command() {
            return new ManualFallbackCommand(pkg.id(), tenantId, actorId, correlationId);
        }
    }

    /** The latest incident's reference, as ProcessingIncidentService reads it from its repository. */
    private static final class FakeIncidents {
        String reference;

        com.securedoc.platform.application.technical.service.ProcessingIncidentService service() {
            com.securedoc.platform.application.port.out.ProcessingIncidentRepository none =
                    com.securedoc.platform.application.port.out.ProcessingIncidentRepository.none();
            com.securedoc.platform.application.port.out.ProcessingIncidentRepository latest =
                    (com.securedoc.platform.application.port.out.ProcessingIncidentRepository) java.lang.reflect.Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[]{com.securedoc.platform.application.port.out.ProcessingIncidentRepository.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("findLatestByPackageIdAndTenantId")) {
                                    if (reference == null) return Optional.empty();
                                    return Optional.of(ProcessingIncident.open((TenantId) args[1], (PackageId) args[0], null,
                                            ProcessingStage.SENSITIVE_DETECTION, "DATABASE", "DATABASE_WRITE_REFUSED",
                                            "DATABASE_WRITE_REFUSED", false, 1, CorrelationId.generate(), "Document processing failed",
                                            java.util.Map.of(), java.util.Map.of("reference", reference), Instant.now()));
                                }
                                return method.invoke(none, args);
                            });
            return new com.securedoc.platform.application.technical.service.ProcessingIncidentService(latest,
                    com.securedoc.platform.application.port.out.ProcessingFingerprintProvider.empty());
        }
    }

    private static final class MutablePackageRepository implements PackageRepository {
        private DocumentPackage pkg;
        MutablePackageRepository(DocumentPackage pkg) { this.pkg = pkg; }
        @Override public void save(DocumentPackage value) { pkg = value; }
        @Override public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId tenantId) { return pkg.id().equals(id) && pkg.tenantId().equals(tenantId) ? Optional.of(pkg) : Optional.empty(); }
        @Override public List<DocumentPackage> findByTenantId(TenantId tenantId, int offset, int limit) { return List.of(pkg); }
        @Override public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId tenantId, String fingerprint) { return Optional.empty(); }
        @Override public List<DocumentPackage> findByStatus(PackageStatus status, int limit) { return pkg.status() == status ? List.of(pkg) : List.of(); }
    }

    private static final class MutableDocumentRepository implements DocumentRepository {
        private Document document;
        /** Task 0151: other documents of the case (for example one still running). */
        final List<Document> others = new ArrayList<>();
        MutableDocumentRepository(Document document) { this.document = document; }
        @Override public void save(Document value) { if (value.id().equals(document.id())) document = value; }
        @Override public Optional<Document> findByIdAndTenantId(DocumentId id, TenantId tenantId) { return document.id().equals(id) && document.tenantId().equals(tenantId) ? Optional.of(document) : Optional.empty(); }
        @Override public List<Document> findByPackageIdAndTenantId(PackageId packageId, TenantId tenantId) {
            if (!document.packageId().equals(packageId) || !document.tenantId().equals(tenantId)) return List.of();
            List<Document> all = new ArrayList<>(List.of(document));
            all.addAll(others);
            return all;
        }
    }

    private static final class MutableFindingRepository implements FindingRepository {
        private final List<Finding> values = new ArrayList<>();
        @Override public void save(Finding finding) { values.removeIf(f -> f.id().equals(finding.id())); values.add(finding); }
        @Override public void saveAll(List<Finding> findings) { findings.forEach(this::save); }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenantId) { return values.stream().filter(f -> f.id().equals(id) && f.tenantId().equals(tenantId)).findFirst(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) { return values.stream().filter(f -> f.documentId().equals(documentId) && f.tenantId().equals(tenantId)).toList(); }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) { values.removeIf(f -> f.documentId().equals(documentId) && f.tenantId().equals(tenantId)); }
    }

    private record MutableArtifactRepository(Artifact original) implements ArtifactRepository {
        @Override public void save(Artifact artifact) { }
        @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId tenantId) { return original.id().equals(id) && original.tenantId().equals(tenantId) ? Optional.of(original) : Optional.empty(); }
        @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) { return original.documentId().equals(documentId) && original.tenantId().equals(tenantId) ? List.of(original) : List.of(); }
    }

    private static final class FakePolicyRepository implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenantId) { return Optional.of(TenantRedactionPolicy.defaults(tenantId)); }
        @Override public void save(TenantRedactionPolicy policy) { }
    }

    private static final class CapturingDispatcher implements PackageProcessingDispatcher {
        final List<TriggerPackageProcessingCommand> commands = new ArrayList<>();
        @Override public void dispatch(TriggerPackageProcessingCommand command) { commands.add(command); }
    }

    private static final class MutableAudit implements AuditPort, AuditQueryPort {
        final List<AuditRecord> records = new ArrayList<>();
        @Override public void record(AuditRecord record) { records.add(record); }
        @Override public List<AuditRecordSummary> findByFilter(AuditRecordFilter filter) {
            return records.stream().filter(r -> r.tenantId().equals(filter.tenantId()))
                    .filter(r -> filter.actionOpt().map(v -> r.action().name().equals(v)).orElse(true))
                    .filter(r -> filter.resourceTypeOpt().map(v -> r.resourceType().equals(v)).orElse(true))
                    .filter(r -> filter.resourceIdOpt().map(v -> r.resourceId().equals(v)).orElse(true))
                    .map(r -> new AuditRecordSummary(r.id().toString(), r.actorId().toString(), r.action().name(), r.resourceType(), r.resourceId(), r.outcome().name(), r.correlationId().toString(), r.detail(), r.timestamp()))
                    .limit(filter.limit()).toList();
        }
    }
}
