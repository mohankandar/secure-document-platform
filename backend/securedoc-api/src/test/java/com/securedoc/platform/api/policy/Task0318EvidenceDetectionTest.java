package com.securedoc.platform.api.policy;

import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.service.CaseOwnValues;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.DiscoveredSensitiveContent;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextExtractionOutput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.domain.finding.CandidateEvidence;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.ArtifactId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0318 through the product's detection service: with the evidence-record switch on, a finding carries one evidence
 * record (shape, proof and its check, words for, reader, the AI's answer); off, none. The record never holds a value,
 * and no decision changes with the switch. Fake values only.
 */
class Task0318EvidenceDetectionTest {

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> saved = new CopyOnWriteArrayList<>();
    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
    private static final SensitiveDataDetectionPort NO_RULES = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
    private String pageText;
    private List<DiscoveredSensitiveContent> aiAnswer = List.of();
    private final boolean lastFourOn = true;
    private boolean evidenceOn = true;
    private com.securedoc.platform.application.detection.service.CaseBusinessNumbers.Fingerprints fingerprints;

    @Test
    void aLabelledValidSsnFoundByTheRulesCarriesItsEvidence() {
        pageText = "Borrower SSN: 287-65-4321";
        Finding f = only(run(rules, EnumSet.of(EntityType.SSN)), EntityType.SSN);
        CandidateEvidence e = f.evidence();
        assertEquals(CandidateEvidence.Shape.MATCHED, e.shape());
        assertEquals(CandidateEvidence.Proof.PASSED, e.proof());
        assertEquals("ssn-rules", e.proofCheck());
        assertEquals(CandidateEvidence.WordsFor.OWN, e.wordsFor());
        assertEquals(CandidateEvidence.Reader.PDF_TEXT, e.reader());
        assertEquals(CandidateEvidence.Repeats.UNKNOWN, e.repeats(), "the case gate fills it later (0320)");
        assertFalse(e.encode().matches(".*[0-9]{3}.*"), "no value in the record: " + e.encode());
    }

    @Test
    void theAisAnswerIsRecorded() {
        pageText = "Borrower SSN: 287-65-4321";
        aiAnswer = List.of(ai("SSN", "287-65-4321", 0.90));
        assertEquals(CandidateEvidence.Ai.AGREED, only(run(NO_RULES, EnumSet.of(EntityType.SSN)), EntityType.SSN)
                .evidence().ai());
    }

    @Test
    void anAiAnswerWithNoPlaceIsRecordedWithoutShapeOrProof() {
        pageText = "Borrower details on file";
        aiAnswer = List.of(ai("SSN", "287-65-4321", 0.90));
        List<Finding> found = run(NO_RULES, EnumSet.of(EntityType.SSN));
        assertFalse(found.isEmpty());
        for (Finding f : found) {
            assertEquals(CandidateEvidence.Shape.UNKNOWN, f.evidence().shape(), "no text to check");
            assertEquals(CandidateEvidence.Proof.UNKNOWN, f.evidence().proof());
        }
    }

    /**
     * Task 0318 fix (design chat 10 Dec 01:05), the pattern of ts1w's 109 OTHER_LABEL_CLAIMS holds: a value of a strong
     * shape under another kind's label was recorded "own label, nothing against" because label words stood beside it.
     * The record now says what the own-label rule decided. General labels, made-up digits.
     */
    @ParameterizedTest
    @ValueSource(strings = {"Service reference: 287-65-4321", "Reservation confirmation No. 287-65-4321",
            "Reference No. 287-65-4321"})
    void aValueAnotherLabelClaimsIsRecordedAsClaimedNotAsOwnLabelled(String page) {
        pageText = page;
        Finding f = only(run(rules, EnumSet.of(EntityType.SSN)), EntityType.SSN);
        assertEquals("OTHER_LABEL_CLAIMS", f.placement().reason(), "the rule's own verdict");
        assertEquals(CandidateEvidence.WordsFor.NONE, f.evidence().wordsFor());
        assertEquals(CandidateEvidence.WordsAgainst.OTHER_LABEL, f.evidence().wordsAgainst());
    }

    @Test
    void aStrongShapeWithNoLabelIsRecordedWithoutAnOwnLabel() {
        pageText = "Notes 287-65-4321 see file";
        Finding f = only(run(rules, EnumSet.of(EntityType.SSN)), EntityType.SSN);
        assertEquals("STRONG_SHAPE_NO_LABEL", f.placement().reason());
        assertEquals(CandidateEvidence.WordsFor.NONE, f.evidence().wordsFor());
        assertEquals(CandidateEvidence.WordsAgainst.NONE, f.evidence().wordsAgainst());
    }

    @Test
    void withKeysEveryTextFindingCarriesAValueFingerprintForTheCaseGate() {
        pageText = "Borrower SSN: 287-65-4321\nAccount number: 4410098765";
        fingerprints = (tenant, value) -> "fp:" + value.length();
        List<Finding> found = run(rules, EnumSet.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER));
        assertEquals(2, found.size());
        for (Finding f : found) assertTrue(f.valueFingerprint() != null && !f.valueFingerprint().contains("4"),
                "a fingerprint, never the value");
        evidenceOn = false;
        for (Finding f : run(rules, EnumSet.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER))) {
            assertNull(f.valueFingerprint(), "record off: no fingerprint");
        }
    }

    @Test
    void offRecordsNothing() {
        pageText = "Borrower SSN: 287-65-4321";
        evidenceOn = false;
        assertNull(only(run(rules, EnumSet.of(EntityType.SSN)), EntityType.SSN).evidence());
    }

    @Test
    void noDecisionChangesWithTheSwitch() {
        String[] pages = {
                "Borrower SSN: 287-65-4321\nAccount number: 4410098765",
                "Notes 287-65-4321 see file",
                "Card number: 4111 1111 1111 1111\nDate of birth: 03/14/1979",
                "Reference: 287-65-4321",
        };
        Set<EntityType> kinds = EnumSet.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER, EntityType.CREDIT_CARD_NUMBER,
                EntityType.DATE_OF_BIRTH);
        for (String page : pages) {
            pageText = page;
            evidenceOn = false;
            List<String> off = outcomes(run(rules, kinds));
            evidenceOn = true;
            List<Finding> withEvidence = run(rules, kinds);
            assertEquals(off, outcomes(withEvidence), page.length() + "-character page");
            assertTrue(withEvidence.stream().allMatch(f -> f.evidence() != null), "every finding recorded");
        }
    }

    private static List<String> outcomes(List<Finding> findings) {
        return findings.stream().map(f -> f.kind() + "@" + f.location().startOffset() + "-" + f.location().endOffset()
                + ":" + f.status() + ":" + f.confidence().value() + ":" + (f.placement() == null ? "" : f.placement().reason()))
                .sorted().toList();
    }

    private static Finding only(List<Finding> found, EntityType kind) {
        List<Finding> of = found.stream().filter(f -> f.entityType() == kind).toList();
        assertEquals(1, of.size(), "one " + kind);
        return of.get(0);
    }

    private static DiscoveredSensitiveContent ai(String kind, String value, double confidence) {
        return new DiscoveredSensitiveContent(kind, 1, value, "", confidence, "ai", "1");
    }

    private List<Finding> run(SensitiveDataDetectionPort detection, Set<EntityType> enabled) {
        saved.clear();
        SensitiveContentAnalysisPort ai = request -> new SensitiveContentAnalysisPort.AnalysisOutput(aiAnswer);
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, enabled, 0.80, ReviewMode.UNCERTAIN_ONLY,
                lastFourOn, Instant.now());
        Fixture fixture = fixture();
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(fixture), new Packages(fixture), new Artifacts(fixture), new Storage(), ai, detection, rules,
                new Policies(policy), new Extraction(), new Findings(), event -> { }, new AuditService(record -> { }));
        service.withEvidenceRecord(evidenceOn).withRepeatFingerprints(fingerprints);
        service.execute(DetectSensitiveDataCommand.of(fixture.document.id(), fixture.pkg.id(), tenantId,
                CorrelationId.generate()));
        return List.copyOf(saved);
    }

    private Fixture fixture() {
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD,
                ActorId.of(UUID.randomUUID()), PackageMetadata.empty());
        Document document = Document.reconstitute(DocumentId.of(UUID.randomUUID()), tenantId, pkg.id(),
                FileName.of("loan.pdf"), MimeType.pdf(), 100, Checksum.sha256("d"), DocumentType.PDF,
                Instant.now(), DocumentStatus.DETECTING,
                new ArrayList<>(IntStream.rangeClosed(1, 1).mapToObj(n -> Page.of(n, 0, 0)).toList()), Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        assertEquals(PackageStatus.PROCESSING, pkg.status());
        Artifact original = Artifact.create(tenantId, document.id(), ArtifactType.ORIGINAL, MimeType.pdf(), 100,
                Checksum.sha256("o"));
        original.markAvailable(ArtifactStorageReference.local("original.pdf"));
        return new Fixture(pkg, document, original);
    }

    private record Fixture(DocumentPackage pkg, Document document, Artifact original) {}

    private final class Findings implements FindingRepository {
        @Override public void save(Finding finding) { saved.add(finding); }
        @Override public void saveAll(List<Finding> findings) { saved.addAll(findings); }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenant) { return Optional.empty(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { return List.of(); }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { }
    }

    private record Policies(TenantRedactionPolicy policy) implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) { return Optional.of(policy); }
        @Override public void save(TenantRedactionPolicy policy) { }
    }

    private record Documents(Fixture fixture) implements DocumentRepository {
        @Override public void save(Document document) { }
        @Override public Optional<Document> findByIdAndTenantId(DocumentId id, TenantId tenant) {
            return fixture.document.id().equals(id) ? Optional.of(fixture.document) : Optional.empty();
        }
        @Override public List<Document> findByPackageIdAndTenantId(PackageId packageId, TenantId tenant) {
            return List.of(fixture.document);
        }
    }

    private record Packages(Fixture fixture) implements PackageRepository {
        @Override public void save(DocumentPackage documentPackage) { }
        @Override public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId tenant) {
            return fixture.pkg.id().equals(id) ? Optional.of(fixture.pkg) : Optional.empty();
        }
        @Override public List<DocumentPackage> findByTenantId(TenantId tenant, int offset, int limit) {
            return List.of(fixture.pkg);
        }
        @Override public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId tenant, String fingerprint) {
            return Optional.empty();
        }
        @Override public List<DocumentPackage> findByStatus(PackageStatus status, int limit) { return List.of(); }
    }

    private record Artifacts(Fixture fixture) implements ArtifactRepository {
        @Override public void save(Artifact artifact) { }
        @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId tenant) {
            return Optional.of(fixture.original);
        }
        @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) {
            return List.of(fixture.original);
        }
    }

    private static final class Storage implements StoragePort {
        @Override public ArtifactStorageReference store(TenantId tenant, String path, InputStream content,
                                                        long sizeBytes, String mimeType) {
            throw new UnsupportedOperationException();
        }
        @Override public InputStream retrieve(ArtifactStorageReference reference) {
            return new ByteArrayInputStream("%PDF-fake".getBytes(StandardCharsets.UTF_8));
        }
        @Override public void delete(ArtifactStorageReference reference) { }
    }

    /** One native-text page with a span per word, so findings get boxes as in a real PDF. */
    private final class Extraction implements TextExtractionPort {
        @Override public TextExtractionOutput extract(InputStream content, String mimeType) {
            List<TextSpan> spans = new ArrayList<>();
            String[] lines = pageText.split("\n", -1);
            int offset = 0;
            for (int line = 0; line < lines.length; line++) {
                java.util.regex.Matcher word = java.util.regex.Pattern.compile("\\S+").matcher(lines[line]);
                while (word.find()) {
                    spans.add(new TextSpan(offset + word.start(), offset + word.end(),
                            0.05 + word.start() * 0.01, 0.05 + line * 0.04, (word.end() - word.start()) * 0.01, 0.03));
                }
                offset += lines[line].length() + 1;
            }
            PageText page = new PageText(1, 612, 792, pageText, spans, ExtractionSource.NATIVE_PDF_TEXT, 1.0);
            return new TextExtractionOutput(List.of(page), pageText.length(), true);
        }
    }
}
