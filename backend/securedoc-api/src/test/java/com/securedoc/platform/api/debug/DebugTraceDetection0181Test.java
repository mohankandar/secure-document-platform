package com.securedoc.platform.api.debug;

import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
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
import com.securedoc.platform.application.debug.DebugTrace;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0181: with the debug trace on, a detection run through the product's detection service writes the page's words,
 * the rules' and the AI's readings and every decision (values included) to the bundle, while the logs keep codes only.
 * Fake values.
 */
class DebugTraceDetection0181Test {
    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> saved = new CopyOnWriteArrayList<>();
    private List<String[]> rows;
    private Fixture fixture;
    private SensitiveContentAnalysisPort ai = request -> new SensitiveContentAnalysisPort.AnalysisOutput(List.of());

    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path dir;

    @org.junit.jupiter.api.AfterEach
    void off() {
        DebugTrace.uninstall();
    }

    private static final String SSN = "512-38-4471";
    private static final String AI_DATE = "11/23/1981";

    @Test
    void theBundleHoldsTheValuesAndTheDecisionsAndTheLogsDoNot() throws Exception {
        rows = List.of(new String[]{"Employee", "Statement"},
                new String[]{"SSN:", SSN + ":0.93"},
                new String[]{"Date", "of", "Birth:", AI_DATE});
        ai = request -> new SensitiveContentAnalysisPort.AnalysisOutput(List.of(
                new SensitiveContentAnalysisPort.DiscoveredSensitiveContent("DATE_OF_BIRTH", 1, AI_DATE,
                        "Date of Birth: " + AI_DATE, 0.9, "openai-compatible:test", "v1")));
        DebugTrace.install(new DebugTraceWriter(dir), false);
        ch.qos.logback.classic.Logger product =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("com.securedoc");
        ch.qos.logback.classic.Level levelBefore = product.getLevel();
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> lines =
                new ch.qos.logback.core.read.ListAppender<>();
        lines.start();
        product.setLevel(ch.qos.logback.classic.Level.DEBUG);
        product.addAppender(lines);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6-test", "statement.pdf"), true)) {
            run();
        } finally {
            product.detachAppender(lines);
            product.setLevel(levelBefore);
        }
        String json = Files.readString(dir.resolve("v6-test").resolve("statement.pdf").resolve("page-1")
                .resolve("trace.json"));
        for (String step : List.of("ai.proposals", "rules.found", "ownLabel.proposal", "merged", "finding")) {
            assertTrue(json.contains("\"" + step + "\""), step + " in " + json);
        }
        assertTrue(json.contains(SSN) && json.contains(AI_DATE), "values in the bundle");
        assertTrue(json.contains("\"COVER\""), "decisions in the bundle");
        assertFalse(lines.list.isEmpty(), "the run logged its lines");
        for (var line : lines.list) {
            String text = line.getFormattedMessage();
            assertFalse(text.contains(SSN) || text.contains("4471") || text.contains(AI_DATE), "a value in a log: " + text);
        }
    }

    @Test
    void offTheSameRunWritesNothing() throws Exception {
        rows = List.<String[]>of(new String[]{"SSN:", SSN});
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6-test", "statement.pdf"), true)) {
            run();
        }
        try (java.util.stream.Stream<java.nio.file.Path> files = Files.list(dir)) {
            assertEquals(0, files.count());
        }
        assertFalse(saved.isEmpty(), "the run itself is unchanged");
    }

    private Finding only(EntityType type) {
        List<Finding> found = saved.stream().filter(f -> f.entityType() == type).toList();
        assertEquals(1, found.size(), found.toString());
        return found.get(0);
    }

    private void run() {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(), new Packages(), new Artifacts(), new Storage(), ai, rules, rules, new Policies(),
                new Extraction(), new Findings(), event -> { }, new AuditService(record -> { }));
        fixture();
        service.execute(DetectSensitiveDataCommand.of(fixture.document.id(), fixture.pkg.id(), tenantId,
                CorrelationId.generate()));
    }

    private void fixture() {
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD,
                ActorId.of(UUID.randomUUID()), PackageMetadata.empty());
        Document document = Document.reconstitute(DocumentId.of(UUID.randomUUID()), tenantId, pkg.id(),
                FileName.of("statement.pdf"), MimeType.pdf(), 100, Checksum.sha256("d"), DocumentType.PDF,
                Instant.now(), DocumentStatus.DETECTING, new ArrayList<>(List.of(Page.of(1, 0, 0))), Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        assertEquals(PackageStatus.PROCESSING, pkg.status());
        Artifact original = Artifact.create(tenantId, document.id(), ArtifactType.ORIGINAL, MimeType.pdf(), 100,
                Checksum.sha256("o"));
        original.markAvailable(ArtifactStorageReference.local("original.pdf"));
        fixture = new Fixture(pkg, document, original);
    }

    private record Fixture(DocumentPackage pkg, Document document, Artifact original) { }

    private final class Findings implements FindingRepository {
        @Override public void save(Finding finding) { saved.add(finding); }
        @Override public void saveAll(List<Finding> findings) { saved.addAll(findings); }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenant) { return Optional.empty(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { return List.of(); }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { }
    }

    private static final class Policies implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) { return Optional.empty(); }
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

    /** One OCR page: each row's words left to right, "word:confidence" (0.95 without one). */
    private final class Extraction implements TextExtractionPort {
        @Override public TextExtractionOutput extract(InputStream content, String mimeType) {
            StringBuilder text = new StringBuilder();
            List<TextSpan> spans = new ArrayList<>();
            for (int r = 0; r < rows.size(); r++) {
                if (r > 0) text.append('\n');
                double left = 0.38;
                for (int w = 0; w < rows.get(r).length; w++) {
                    String[] parts = rows.get(r)[w].split(":(?=[0-9.]+$)");
                    double confidence = parts.length > 1 ? Double.parseDouble(parts[1]) : 0.95;
                    if (w > 0) text.append(' ');
                    int start = text.length();
                    text.append(parts[0]);
                    double width = 0.0075 * parts[0].length();
                    spans.add(new TextSpan(start, text.length(), left, 0.12 + r * 0.03, width, 0.012, confidence));
                    left += width + 0.02;
                }
            }
            PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
            return new TextExtractionOutput(List.of(page), text.length(), true);
        }
    }
}
