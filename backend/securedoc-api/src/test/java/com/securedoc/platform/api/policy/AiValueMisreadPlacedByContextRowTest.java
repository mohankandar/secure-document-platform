package com.securedoc.platform.api.policy;

import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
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
import com.securedoc.platform.application.detection.service.ContextRowPlace;
import com.securedoc.platform.application.settings.DetectionSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * An AI date of birth that OCR misread stands nowhere in the page's text. Its context names the licence-number line
 * above it, which stands on the page: with the switch on, the date is placed on the one date-shaped word of the row
 * below, held for a person (never covered on its own); off, it stays a value with no place, as before. Made-up licence
 * page and values.
 */
class AiValueMisreadPlacedByContextRowTest {

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> saved = new CopyOnWriteArrayList<>();
    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
    private static final String PAGE = "DRIVER LICENSE\n4d OLN 123HU4567\npon Q12/03/1966\n9 CLASS C";
    private String pageText = PAGE;
    private List<DiscoveredSensitiveContent> aiAnswer = List.of(new DiscoveredSensitiveContent("DATE_OF_BIRTH", 1,
            "07/08/1951", "4d OLN 123HU4567\n3DOB 07/08/1951", 0.90, "ai", "1"));

    @BeforeEach
    void startOff() {
        ContextRowPlace.on(false);
    }

    @AfterEach
    void backToDefault() {
        ContextRowPlace.on(Boolean.parseBoolean(DetectionSettings.CONTEXT_ROW_PLACEMENT_DEFAULT));
    }

    @Test
    void theMisreadDateIsHeldForAPersonOnItsWordAndStaysAValueNotPlaced() {
        ContextRowPlace.on(true);
        List<Finding> dobs = run(rules, EnumSet.of(EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER)).stream()
                .filter(f -> f.entityType() == EntityType.DATE_OF_BIRTH).toList();
        assertEquals(2, dobs.size(), "the held box and the value not placed: " + dobs);
        assertEquals(1, dobs.stream().filter(f -> !f.location().hasBoundingBox()).count(),
                "a wrong guess must never hide the value: it stays a value not placed");
        Finding dob = dobs.stream().filter(f -> f.location().hasBoundingBox()).findFirst().orElseThrow();
        assertEquals("Q12/03/1966", PAGE.substring(dob.location().startOffset(), dob.location().endOffset()));
        assertEquals("CHARACTERS_UNSURE", dob.placement().reason(), "for a person, never covered on its own");
    }

    @Test
    void switchedOffTheDateHasNoPlaceAsBefore() {
        Finding dob = only(run(rules, EnumSet.of(EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER)));
        assertFalse(dob.location().hasBoundingBox(), "no place: " + dob.location());
    }

    private static Finding only(List<Finding> found) {
        List<Finding> of = found.stream().filter(f -> f.entityType() == EntityType.DATE_OF_BIRTH).toList();
        assertEquals(1, of.size(), "one date of birth: " + found);
        return of.get(0);
    }

    private List<Finding> run(SensitiveDataDetectionPort detection, Set<EntityType> enabled) {
        saved.clear();
        SensitiveContentAnalysisPort ai = request -> new SensitiveContentAnalysisPort.AnalysisOutput(aiAnswer);
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, enabled, 0.80, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
        Fixture fixture = fixture();
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(fixture), new Packages(fixture), new Artifacts(fixture), new Storage(), ai, detection, rules,
                new Policies(policy), new Extraction(), new Findings(), event -> { }, new AuditService(record -> { }));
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
