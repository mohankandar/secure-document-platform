package com.securedoc.platform.application.find;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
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
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.RedactionStyle;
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
import com.securedoc.platform.domain.event.DomainEvent;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CheckOne: one call that searches a document with the entity's kinds and answers with every value seen, covered, left
 * visible (with why) or for a person, never a value. Made-up values only.
 */
class CheckOneTest {

    private static final String PAGE = """
            Loan application
            Borrower SSN: 123-45-6789
            Routing Number 021000021
            Reference No. 078-05-1120
            Date of birth: 03/14/1961
            ITIN: 912-78-1234
            End of page""";
    private static final List<String> VALUES = List.of("123-45-6789", "123456789", "021000021", "078-05-1120",
            "078051120", "03/14/1961", "912-78-1234", "912781234");

    private final DocumentId DOCUMENT = DocumentId.of(UUID.randomUUID());
    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> savedFindings = new CopyOnWriteArrayList<>();
    private final List<AuditRecord> auditRecords = new CopyOnWriteArrayList<>();
    private final List<DomainEvent> events = new CopyOnWriteArrayList<>();
    private TenantRedactionPolicy storedPolicy = new TenantRedactionPolicy(tenantId,
            EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.CREDIT_CARD_NUMBER), 0.80,
            ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    private final String pageText = PAGE;

    @Test
    void everyValueSeenIsThereWithItsOutcomeAndNoneOfTheValues() {
        FindResult result = run();
        assertTrue(result.count(EntityType.SSN, Outcome.COVER) >= 1, result.toString());
        assertTrue(result.count(EntityType.DATE_OF_BIRTH, Outcome.COVER) >= 1, result.toString());
        assertTrue(result.seen().stream().anyMatch(s -> s.kind() == EntityType.SSN && s.outcome() == Outcome.VISIBLE
                && s.reason() != null), "a nine-digit number under another label is seen and left visible: " + result);
        String all = result.toString();
        for (String value : VALUES) assertFalse(all.contains(value), "a value in the record: " + value);
        assertEquals(DOCUMENT, result.document());
        assertNotNull(result.kindsListVersion());
    }

    @Test
    void aKindThatIsOffNeverAppears() {
        FindResult result = run();
        assertTrue(result.seen().stream().noneMatch(s -> s.kind() == EntityType.ITIN), result.toString());
    }

    @Test
    void theSameDocumentGivesTheSameResult() {
        FindResult one = run();
        savedFindings.clear();
        FindResult two = run();
        assertEquals(one, two);
    }

    @Test
    void countsAddUpToTheValuesSeen() {
        FindResult result = run();
        int counted = result.counts().values().stream().flatMap(byPage -> byPage.values().stream())
                .flatMap(byOutcome -> byOutcome.values().stream()).mapToInt(Integer::intValue).sum();
        assertEquals(result.seen().size(), counted);
    }

    @Test
    void aKeptResultHoldsNoneOfTheValuesAsStored() {
        FindResult result = run().withSearchRecord(java.util.UUID.randomUUID());
        MemoryFiles memory = new MemoryFiles();
        memory.findResultFiles().keep(fixture.pkg.id(), tenantId, com.securedoc.platform.domain.identity.CorrelationId
                .generate(), result);
        assertEquals(java.util.Optional.of(result), memory.findResultFiles().kept(tenantId, DOCUMENT));
        assertFalse(memory.stored.isEmpty());
        for (byte[] bytes : memory.stored.values()) {
            String text = new String(bytes, StandardCharsets.ISO_8859_1);
            for (String value : VALUES) assertFalse(text.contains(value), "a value in the stored result: " + value);
        }
    }

    @Test
    void theVersionsAreTheSavedFindingsDetectorsWithoutTheirMarks() {
        FindResult result = run();
        assertFalse(result.versions().isEmpty(), result.toString());
        result.versions().forEach((name, version) -> {
            assertTrue(name.matches("[A-Z][A-Z0-9_]*"), name);
            assertFalse(version.contains(";"), version);
        });
    }

    /** The thread-carried record is scaffolding: only Find's entry point opens it, and only these finders record. */
    @Test
    void theRecordIsNamedOnlyByCheckOneAndTheFindersThatRecord() throws Exception {
        java.nio.file.Path backend = java.nio.file.Path.of("").toAbsolutePath().getParent();
        Set<String> allowed = Set.of("FindLog.java", "CheckOne.java", "VisionFindings.java", "OwnLabelRuleReader.java");
        List<String> others;
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(backend)) {
            others = files.filter(f -> f.toString().endsWith(".java") && f.toString().contains("src" + java.io.File.separator + "main"))
                    .filter(f -> !allowed.contains(f.getFileName().toString()))
                    .filter(f -> {
                        try {
                            return java.nio.file.Files.readString(f).contains("FindLog");
                        } catch (java.io.IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    })
                    .map(f -> backend.relativize(f).toString()).sorted().toList();
        }
        assertEquals(List.of(), others);
    }

    private FindResult run() {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        SensitiveContentAnalysisPort ai = request -> new SensitiveContentAnalysisPort.AnalysisOutput(List.of());
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(), new Packages(), new Artifacts(), new Storage(),
                ai, rules, rules, new Policies(), new Extraction(), new Findings(),
                events::add, new AuditService(auditRecords::add));
        fixture();
        return new CheckOne(service, new Findings(), new Policies(), new MapFindParts()).run(DetectSensitiveDataCommand.of(
                fixture.document.id(), fixture.pkg.id(), tenantId, CorrelationId.generate()));
    }

    private Fixture fixture;

    private void fixture() {
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD,
                ActorId.of(UUID.randomUUID()), PackageMetadata.empty());
        Document document = Document.reconstitute(DOCUMENT, tenantId, pkg.id(),
                FileName.of("loan.pdf"), MimeType.pdf(), 100, Checksum.sha256("d"), DocumentType.PDF,
                Instant.now(), DocumentStatus.DETECTING,
                new ArrayList<>(IntStream.rangeClosed(1, 1).mapToObj(n -> Page.of(n, 0, 0)).toList()),
                Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        assertEquals(PackageStatus.PROCESSING, pkg.status());
        Artifact original = Artifact.create(tenantId, document.id(), ArtifactType.ORIGINAL,
                MimeType.pdf(), 100, Checksum.sha256("o"));
        original.markAvailable(ArtifactStorageReference.local("original.pdf"));
        fixture = new Fixture(pkg, document, original);
    }

    private record Fixture(DocumentPackage pkg, Document document, Artifact original) {}

    private final class Findings implements FindingRepository {
        @Override public void save(Finding finding) { savedFindings.add(finding); }
        @Override public void saveAll(List<Finding> findings) { savedFindings.addAll(findings); }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenant) { return Optional.empty(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) {
            return List.copyOf(savedFindings);
        }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { }
    }

    private final class Policies implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) {
            return Optional.ofNullable(storedPolicy);
        }
        @Override public void save(TenantRedactionPolicy policy) { }
    }

    private final class Documents implements DocumentRepository {
        @Override public void save(Document document) { }
        @Override public Optional<Document> findByIdAndTenantId(DocumentId id, TenantId tenant) {
            return fixture.document.id().equals(id) ? Optional.of(fixture.document) : Optional.empty();
        }
        @Override public List<Document> findByPackageIdAndTenantId(PackageId packageId, TenantId tenant) {
            return List.of(fixture.document);
        }
    }

    private final class Packages implements PackageRepository {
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

    private final class Artifacts implements ArtifactRepository {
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
                            0.05 + word.start() * 0.01, 0.05 + line * 0.04,
                            (word.end() - word.start()) * 0.01, 0.03));
                }
                offset += lines[line].length() + 1;
            }
            PageText page = new PageText(1, 612, 792, pageText, spans, ExtractionSource.NATIVE_PDF_TEXT, 1.0);
            return new TextExtractionOutput(List.of(page), pageText.length(), true);
        }
    }
}
