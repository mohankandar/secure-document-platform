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

/**
 * Task 0130 through the product's detection service: owner decision 2 (an AI-alone value bound to its own label on its
 * line that passes its kind's check is not held at 0.75) and owner decision 6 (a case's own field value is not a
 * finding of an ID-like kind). The real rule adapter is the validator; for the AI-alone cases the rule reader finds
 * nothing, so only the AI's reading counts. Fake values only; no test prints one.
 */
class DetectionScoring0130Test {

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> saved = new CopyOnWriteArrayList<>();
    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
    private static final SensitiveDataDetectionPort NO_RULES = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
    private String pageText;
    private List<DiscoveredSensitiveContent> aiAnswer = List.of();
    private CaseOwnValues ownValues;
    private boolean lastFourOn = true;

    // ------------------------------------------------------------------ owner decision 2: the 0.75 cap

    @Test
    void anAiAloneSsnBoundToItsLabelOnItsLineIsRedactedAutomatically() {
        Finding f = aiAlone("Borrower SSN: 287-65-4321", "SSN", "287-65-4321", 0.90, EntityType.SSN);
        assertTrue(f.confidence().value() >= 0.80, "keeps its validated score");
        assertEquals(FindingStatus.CONFIRMED, f.status());
    }

    @Test
    void evenAtAModestModelScoreTheBoundValueReachesTheDefaultLine() {
        Finding f = aiAlone("Routing number: 021000021", "BANK_ROUTING_NUMBER", "021000021", 0.55,
                EntityType.BANK_ROUTING_NUMBER);
        assertEquals(0.80, f.confidence().value(), 1e-9);
        assertEquals(FindingStatus.CONFIRMED, f.status());
    }

    @Test
    void anIndianaLicenceTheAiFindsWithItsLabelIsRedactedAutomatically() {
        Finding f = aiAlone("Driver's License: 0387-13-4909", "DRIVERS_LICENSE_NUMBER", "0387-13-4909", 0.90,
                EntityType.DRIVERS_LICENSE_NUMBER);
        assertEquals(FindingStatus.CONFIRMED, f.status(), "D12: licence format supported, label on its line");
    }

    /**
     * Task 0163, audit bug 1 (0160 O21), DET-05: the same AI reading one labelled value twice (two overlapping answers)
     * merged into one finding and lost its own-label mark, so the cap sent a labelled value to a person.
     */
    @Test
    void twoReadingsOfOneLabelledValueByTheSameAiKeepItsOwnLabel() {
        pageText = "Borrower SSN: 287-65-4321";
        aiAnswer = List.of(ai("SSN", "287-65-4321", 0.90), ai("SSN", "287-65-4321", 0.85));
        List<Finding> ssn = run(NO_RULES, EnumSet.of(EntityType.SSN)).stream()
                .filter(f -> f.entityType() == EntityType.SSN).toList();
        assertEquals(1, ssn.size(), "one value, one finding");
        assertTrue(ssn.get(0).detectorSource().version().contains(";label=OWN"), "the mark survives the merge");
        assertEquals(FindingStatus.CONFIRMED, ssn.get(0).status());
    }

    /** Task 0163 (D4): the label directly above the value (a form field) is its own label: covered (was: a person). */
    @Test
    void aLabelOnTheLineAboveIsItsOwnLabel() {
        Finding f = aiAlone("Social Security Number\n287-65-4321", "SSN", "287-65-4321", 0.90, EntityType.SSN);
        assertEquals(FindingStatus.CONFIRMED, f.status());
        assertEquals("Social Security Number", f.placement().labelWords());
    }

    @Test
    void anUnlabelledValueStillGoesToAPerson() {
        Finding f = aiAlone("Notes 287-65-4321 see file", "SSN", "287-65-4321", 0.90, EntityType.SSN);
        assertEquals(FindingStatus.DETECTED, f.status());
        assertTrue(f.confidence().value() <= 0.75);
    }

    /**
     * Task 0163 (D1), DET-05: an account number with its own label and an account's shape is covered, though it has no
     * check digit (was: a person, at the AI-alone 0.75). The score no longer decides.
     */
    @Test
    void aLabelledAccountNumberIsCoveredThoughItHasNoCheckDigit() {
        Finding f = aiAlone("Account number: 4410098765", "BANK_ACCOUNT_NUMBER", "4410098765", 0.90,
                EntityType.BANK_ACCOUNT_NUMBER);
        assertEquals(FindingStatus.CONFIRMED, f.status());
        assertEquals(null, f.placement().reason());
    }

    /**
     * Task 0163 (D2, D3), DET-06: the AI only proposes; a strong unlabelled value waits for a person. Task 0168 part 3
     * (owner 2 Dec 07:51; it was dropped): a weak one with no label the rules know waits too, LABEL_NOT_RECOGNISED.
     */
    @Test
    void anUnlabelledAiValueIsDecidedByTheStrengthOfItsShape() {
        Finding weak = aiAlone("Notes 4410098765 see file", "BANK_ACCOUNT_NUMBER", "4410098765", 0.95,
                EntityType.BANK_ACCOUNT_NUMBER);
        assertEquals(FindingStatus.DETECTED, weak.status(), "weak, no label: a person, never covered");
        assertEquals("LABEL_NOT_RECOGNISED", weak.placement().reason());
        Finding ssn = aiAlone("Notes 287-65-4321 see file", "SSN", "287-65-4321", 0.95, EntityType.SSN);
        assertEquals(FindingStatus.DETECTED, ssn.status());
        assertEquals("STRONG_SHAPE_NO_LABEL", ssn.placement().reason());
    }

    @Test
    void aNameStillAlwaysGoesToAPerson() {
        Finding f = aiAlone("Borrower name: Delphine Quarrington", "PERSON_NAME", "Delphine Quarrington", 0.99,
                EntityType.PERSON_NAME);
        assertEquals(FindingStatus.DETECTED, f.status());
    }

    // ------------------------------------------------------------------ owner decision 6: the case's own values

    @Test
    void aCaseFieldValueIsNotABankAccountOnTheRulesPath() {
        pageText = "Member Number: 4410098765\nAccount number: 4410098765";
        ownValues = (tenant, pkg) -> List.of("4410-098765");
        assertEquals(List.of(), run(rules, EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER)), "dashes ignored");
    }

    @Test
    void aCaseFieldValueIsNotABankAccountOnTheAiPath() {
        pageText = "Member Number: 4410098765";
        aiAnswer = List.of(ai("BANK_ACCOUNT_NUMBER", "4410098765", 0.90));
        ownValues = (tenant, pkg) -> List.of("4410098765");
        assertEquals(List.of(), run(NO_RULES, EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER)));
    }

    @Test
    void anotherValueAndOtherKindsAreStillFound() {
        pageText = "Account number: 4410098765\nBorrower SSN: 287-65-4321";
        ownValues = (tenant, pkg) -> List.of("9999988888", "287654321");
        List<Finding> found = run(rules, EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER, EntityType.SSN));
        assertEquals(1, found.stream().filter(f -> f.entityType() == EntityType.BANK_ACCOUNT_NUMBER).count(),
                "a value that is not the case's own");
        assertEquals(0, found.stream().filter(f -> f.entityType() == EntityType.SSN).count(),
                "an SSN-shaped value equal to a (non-sensitive) case field is the case's own number");
    }

    @Test
    void withoutTheCasesValuesNothingIsDropped() {
        pageText = "Account number: 4410098765";
        ownValues = (tenant, pkg) -> { throw new IllegalStateException("fields unavailable"); };
        assertEquals(1, run(rules, EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER)).size(), "fail closed: still found");
        ownValues = (tenant, pkg) -> List.of("441");
        assertEquals(1, run(rules, EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER)).size(), "fewer than 4 characters: ignored");
    }

    // ------------------------------------------------------------------ wiring

    // ------------------------------------------------------------------ task 0169 follow-up (design chat 12:58)

    private static final String PAYSTUB = """
            EARNINGS STATEMENT
            Employee R. Sample SSN XXX-XX-2022 Pay Date 11/06/2026
            SSN (last four only): 2022
            Verified by phone: 2022 (last four of SSN)""";

    /**
     * v7x's paystub: the AI proposed "XXX-XX-2022" and line 2's "2022" as SSNs. Judged as full SSNs they fail the shape
     * check, and 0163's merge (a reader that sends a value to a person wins) overrode the rules' cover of the same places,
     * so the case waited for a person. On a place the rules read as a labelled last four the AI's SSN is that last four.
     */
    @Test
    void anAiSsnOnALabelledLastFourIsThatLastFourAndCovered() {
        pageText = PAYSTUB;
        // As the model answers: each with the words around it (a last four counts only with an SSN word there).
        aiAnswer = List.of(aiIn("SSN", "XXX-XX-2022", "Employee R. Sample SSN XXX-XX-2022 Pay Date"),
                aiIn("SSN", "2022", "SSN (last four only): 2022"));
        List<Finding> ssn = run(rules, EnumSet.of(EntityType.SSN)).stream()
                .filter(f -> f.entityType() == EntityType.SSN).toList();
        assertEquals(3, ssn.size(), "the three last fours");
        assertEquals(List.of(FindingStatus.CONFIRMED, FindingStatus.CONFIRMED, FindingStatus.CONFIRMED),
                ssn.stream().map(Finding::status).toList(), "covered automatically, none to a person");
    }

    @Test
    void withoutTheRulesLastFourTheAisShapeStillSendsItToAPerson() {
        // Last-four switch off: the rules' last fours are not findings, so nothing overrides the AI's own reading.
        lastFourOn = false;
        pageText = PAYSTUB;
        aiAnswer = List.of(aiIn("SSN", "XXX-XX-2022", "Employee R. Sample SSN XXX-XX-2022 Pay Date"));
        List<Finding> ssn = run(rules, EnumSet.of(EntityType.SSN)).stream()
                .filter(f -> f.entityType() == EntityType.SSN).toList();
        assertTrue(ssn.stream().noneMatch(f -> f.status() == FindingStatus.CONFIRMED), "never covered on the AI's word");
    }

    @Test
    void aFullSsnTheAiReadsWhereTheRulesSeeALastFourStillGoesToAPersonForAnyOtherReason() {
        // A nine-digit SSN after "phone:" with "(SSN)": the rules say TWO_LABELS_CLAIM (a person); the AI agrees on the
        // kind. Only SHAPE_NOT_VALID against a rules' last-four cover is settled by the last four.
        pageText = "Verified by phone: 412557531 (SSN)";
        aiAnswer = List.of(ai("SSN", "412557531", 0.90));
        List<Finding> ssn = run(rules, EnumSet.of(EntityType.SSN)).stream()
                .filter(f -> f.entityType() == EntityType.SSN).toList();
        assertEquals(1, ssn.size());
        assertEquals(FindingStatus.DETECTED, ssn.get(0).status(), "both labels stand: a person decides");
    }

    private Finding aiAlone(String text, String kind, String value, double confidence, EntityType enabled) {
        pageText = text;
        aiAnswer = List.of(ai(kind, value, confidence));
        List<Finding> found = run(NO_RULES, EnumSet.of(enabled));
        List<Finding> ofKind = found.stream().filter(f -> f.entityType() == enabled).toList();
        assertEquals(1, ofKind.size(), "one finding of the kind");
        return ofKind.get(0);
    }

    private static DiscoveredSensitiveContent aiIn(String kind, String value, String context) {
        return new DiscoveredSensitiveContent(kind, 1, value, context, 0.90, "ai", "1");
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
        if (ownValues != null) service.withOwnCaseValues(ownValues);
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
