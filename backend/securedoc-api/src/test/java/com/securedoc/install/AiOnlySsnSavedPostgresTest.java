package com.securedoc.install;

import com.securedoc.platform.ai.analysis.AiServerRequestLimit;
import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextExtractionOutput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.resilience.ResilientSensitiveContentAnalysisPort;
import com.securedoc.platform.application.resilience.SelectiveRetryExecutor;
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
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0150 (D21): an SSN only the AI found, valid, its own label on its line, no rule finding. Its detector version is
 * "1.5.0;validation=SUPPORTS;plausibility=PASS;label=OWN" (53 characters); the old {@code findings.detector_version}
 * (VARCHAR(50)) refused it with 22001 and three of the owner's v6 cases stopped in FIND. Through the product's
 * detection service and the real connector against a stub server, then the saved finding written to a
 * {@code findings} table the install's schema step made on a throwaway PostgreSQL. Fails on the old column.
 * The rule reader is replaced by one that finds nothing, so the SSN is the AI's alone (as in the owner's three
 * documents); the rules still check the value (validation and own label). Fake values only.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class AiOnlySsnSavedPostgresTest {

    private static final String SSN = "412-55-7531";
    private static final String PAGE = "Credit Authorization\nApplicant SSN: " + SSN + "\nI authorize the lender to obtain my credit report.";

    private static ThrowawayDatabase db;

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> savedFindings = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private ExecutorService serverExecutor;
    private Fixture fixture;

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("d21");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        if (serverExecutor != null) serverExecutor.shutdownNow();
    }

    @Test
    void anSsnOnlyTheAiFoundIsSavedCoveredAndTheCaseGoesOn() throws Exception {
        AiServerRequestLimit.set(0);
        startServer("{\"findings\":[{\"pageNumber\":1,\"entityType\":\"SSN\",\"matchedText\":\"" + SSN
                + "\",\"contextText\":\"Applicant SSN: " + SSN + "\",\"confidence\":0.9}]}");

        // Task 0152: every line the product writes while it runs, at DEBUG, holds no value, page text or file name.
        ch.qos.logback.classic.Logger product = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("com.securedoc");
        ch.qos.logback.classic.Level levelBefore = product.getLevel();
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> lines = new ch.qos.logback.core.read.ListAppender<>();
        lines.start();
        product.setLevel(ch.qos.logback.classic.Level.DEBUG);
        product.addAppender(lines);
        try {
            assertDoesNotThrow(this::run, "FIND goes on");
        } finally {
            product.detachAppender(lines);
            product.setLevel(levelBefore);
        }
        java.util.List<String> written = lines.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage).toList();
        assertTrue(written.stream().anyMatch(l -> l.startsWith("AI_REQUEST kind=TEXT ms=")), "the AI request line: " + written);
        for (String value : new String[]{SSN, SSN.replace("-", ""), "Applicant", "Credit Authorization", "credit-authorisation.pdf"}) {
            assertTrue(written.stream().noneMatch(l -> l.contains(value)), value + " in the log");
        }

        List<Finding> ssn = savedFindings.stream().filter(f -> f.entityType() == EntityType.SSN).toList();
        assertEquals(1, ssn.size(), "the AI's SSN is a finding");
        Finding finding = ssn.get(0);
        assertEquals(SSN, PAGE.substring(finding.location().startOffset(), finding.location().endOffset()));
        String version = finding.detectorSource().version();
        assertEquals("1.5.0;validation=SUPPORTS;plausibility=PASS;label=OWN", version, "AI alone, own label");
        assertTrue(version.length() > 50, "the version the old column refused");
        assertTrue(finding.confidence().value() >= 0.80, "covered: at or above the redaction line");
        assertNotEquals(FindingStatus.DISMISSED, finding.status());

        // Saved: the row the case's FIND step writes, in the table the schema step made.
        PackageId pkg = fixture.pkg.id();
        DocumentId document = fixture.document.id();
        try (Connection c = db.connect()) {
            try (Statement s = c.createStatement()) {
                s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenantId
                        + "', 'D21', 'd21-" + tenantId + "', 'ACTIVE', now(), now())");
                s.executeUpdate("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at,"
                        + " updated_at) values ('" + pkg + "', '" + tenantId + "', 'MANUAL_UPLOAD', 'PROCESSING', '"
                        + UUID.randomUUID() + "', now(), now())");
                s.executeUpdate("insert into documents (id, tenant_id, package_id, file_name, mime_type, size_bytes,"
                        + " checksum_algorithm, checksum_value, document_type, status, created_at, updated_at) values ('"
                        + document + "', '" + tenantId + "', '" + pkg + "', 'a.pdf', 'application/pdf', 1, 'SHA-256', 'x',"
                        + " 'PDF', 'DETECTING', now(), now())");
            }
            try (PreparedStatement insert = c.prepareStatement("insert into findings (id, tenant_id, document_id,"
                    + " entity_type, page_number, start_offset, end_offset, confidence, detector_name, detector_version,"
                    + " status, detected_at, updated_at, version) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)")) {
                insert.setObject(1, finding.id().value());
                insert.setObject(2, tenantId.value());
                insert.setObject(3, document.value());
                insert.setString(4, finding.entityType().name());
                insert.setInt(5, finding.location().pageNumber());
                insert.setInt(6, finding.location().startOffset());
                insert.setInt(7, finding.location().endOffset());
                insert.setDouble(8, finding.confidence().value());
                insert.setString(9, finding.detectorSource().detectorName());
                insert.setString(10, version);
                insert.setString(11, finding.status().name());
                insert.setTimestamp(12, Timestamp.from(Instant.now()));
                insert.setTimestamp(13, Timestamp.from(Instant.now()));
                assertEquals(1, insert.executeUpdate(), "the old VARCHAR(50) refused this row with 22001");
            }
            try (Statement s = c.createStatement();
                 var rs = s.executeQuery("select detector_version from findings where id = '" + finding.id().value() + "'")) {
                assertTrue(rs.next());
                assertEquals(version, rs.getString(1));
            }
        }
    }

    // --- wiring (as Task0147FalseAlarmsDetectionTest) ----------------------------------------

    private void run() {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        SensitiveDataDetectionPort noRuleFinding = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, EnumSet.of(EntityType.SSN), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        SensitiveContentAnalysisPort ai = new ResilientSensitiveContentAnalysisPort(
                new OpenAiCompatibleSensitiveContentAnalysisAdapter("http://127.0.0.1:" + server.getAddress().getPort(),
                        "text-model", "", Duration.ofSeconds(30), 1, 2, Duration.ZERO),
                null, new SelectiveRetryExecutor(2, Duration.ZERO));
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(), new Packages(), new Artifacts(), new Storage(),
                ai, noRuleFinding, rules, new Policies(policy), new Extraction(), new Findings(),
                event -> { }, new AuditService(record -> { }));
        fixture();
        service.execute(DetectSensitiveDataCommand.of(fixture.document.id(), fixture.pkg.id(), tenantId,
                CorrelationId.generate()));
    }

    private void startServer(String content) throws java.io.IOException {
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"");
        String envelope = "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"" + escaped
                + "\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5}}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverExecutor = Executors.newCachedThreadPool();
        server.setExecutor(serverExecutor);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = envelope.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    private void fixture() {
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD,
                ActorId.of(UUID.randomUUID()), PackageMetadata.empty());
        Document document = Document.reconstitute(DocumentId.of(UUID.randomUUID()), tenantId, pkg.id(),
                FileName.of("credit-authorisation.pdf"), MimeType.pdf(), 100, Checksum.sha256("d"), DocumentType.PDF,
                Instant.now(), DocumentStatus.DETECTING, List.of(Page.of(1, 0, 0)), Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        Artifact original = Artifact.create(tenantId, document.id(), ArtifactType.ORIGINAL,
                MimeType.pdf(), 100, Checksum.sha256("o"));
        original.markAvailable(ArtifactStorageReference.local("original.pdf"));
        fixture = new Fixture(pkg, document, original);
    }

    private record Policies(TenantRedactionPolicy policy) implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) { return Optional.of(policy); }
        @Override public void save(TenantRedactionPolicy policy) { }
    }

    private record Fixture(DocumentPackage pkg, Document document, Artifact original) {}

    private final class Findings implements FindingRepository {
        @Override public void save(Finding finding) { savedFindings.add(finding); }
        @Override public void saveAll(List<Finding> findings) { savedFindings.addAll(findings); }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenant) { return Optional.empty(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { return List.of(); }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { }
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
        @Override public List<DocumentPackage> findByStatus(com.securedoc.platform.domain.document.PackageStatus status,
                                                           int limit) {
            return List.of();
        }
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

    /** One native-text page with a span per word. */
    private static final class Extraction implements TextExtractionPort {
        @Override public TextExtractionOutput extract(InputStream content, String mimeType) {
            List<TextSpan> spans = new ArrayList<>();
            String[] lines = PAGE.split("\n", -1);
            int offset = 0;
            for (int line = 0; line < lines.length; line++) {
                java.util.regex.Matcher word = java.util.regex.Pattern.compile("\\S+").matcher(lines[line]);
                while (word.find()) {
                    spans.add(new TextSpan(offset + word.start(), offset + word.end(),
                            0.05 + word.start() * 0.01, 0.05 + line * 0.04, (word.end() - word.start()) * 0.01, 0.03));
                }
                offset += lines[line].length() + 1;
            }
            return new TextExtractionOutput(List.of(new PageText(1, 612, 792, PAGE, spans,
                    ExtractionSource.NATIVE_PDF_TEXT, 1.0)), PAGE.length(), true);
        }
    }
}
