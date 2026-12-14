package com.securedoc.platform.api.policy;

import com.securedoc.platform.ai.analysis.AiNotConfiguredAnalysisAdapter;
import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.result.DetectSensitiveDataResult;
import com.securedoc.platform.application.detection.service.EmptyAnswerCheck;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.IdBarcodePort;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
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
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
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
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0375 (audit G1): through the product's detection service, the barcode on a page with a licence number finding is
 * covered whole (removed fully, as a picture, even where the entity keeps a licence number's last four), with the switch on; one placed only in part, or a page the barcode finder
 * could not look at, goes to a person. Pages with no ID finding are never looked at; off, nothing is looked at. Made-up
 * pages, and a fake barcode finder (the real one: {@code Task0375IdBarcodeRegionsTest}).
 */
class Task0375IdBarcodeCoverDetectionTest {

    @org.junit.jupiter.api.BeforeEach
    void noSharedAiRequestLimit() {
        com.securedoc.platform.ai.analysis.AiServerRequestLimit.set(0);
    }

    private static List<String> PAGES = List.of();
    private final List<String> requestBodies = new CopyOnWriteArrayList<>();

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> savedFindings = new CopyOnWriteArrayList<>();
    private final List<AuditRecord> auditRecords = new CopyOnWriteArrayList<>();
    private final List<DomainEvent> events = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private ExecutorService serverExecutor;
    private Fixture fixture;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        if (serverExecutor != null) serverExecutor.shutdownNow();
    }

    /** A licence page (made up) and a page with no ID. */
    private static final String LICENCE = "DRIVER LICENSE\nDriver License Number: D8812345\nClass C";
    private static final String DISCLOSURE = "Federal disclosure\nAnnual percentage rate 14.99%\nPage 2";
    private static final IdBarcodePort.Region WHOLE = new IdBarcodePort.Region("PDF_417", true, 0.25, 0.42, 0.42, 0.10);
    private static final IdBarcodePort.Region PART = new IdBarcodePort.Region("PDF_417", false, 0.25, 0.42, 0.42, 0.10);

    private final List<java.util.Set<Integer>> asked = new CopyOnWriteArrayList<>();

    private IdBarcodePort finder(IdBarcodePort.Region region) {
        return (pdf, pages) -> {
            asked.add(java.util.Set.copyOf(pages));
            java.util.Map<Integer, List<IdBarcodePort.Region>> out = new java.util.TreeMap<>();
            for (int page : pages) out.put(page, page == 1 ? List.of(region) : List.of());
            return out;
        };
    }

    @Test
    void switchOn_theLicencePagesBarcodeIsCoveredWholeAndRemovedFully() throws Exception {
        PAGES = List.of(LICENCE, DISCLOSURE);
        startServer("{\"findings\":[]}");

        run(connector(), finder(WHOLE));

        assertEquals(List.of(java.util.Set.of(1)), asked, "only the licence page is looked at");
        Finding code = barcode();
        assertEquals(EntityType.DRIVERS_LICENSE_NUMBER, code.entityType(), "the page's ID kind");
        assertEquals(1, code.location().pageNumber());
        assertEquals(0.25, code.location().boundingBox().left(), 1e-9);
        assertEquals(0.42, code.location().boundingBox().width(), 1e-9);
        assertEquals(null, code.placement().reason());
        assertEquals(FindingStatus.CONFIRMED, code.status());
        assertEquals(com.securedoc.platform.domain.business.RedactionStyle.REMOVE_FULLY, code.redactionStyle());
        assertTrue(savedFindings.stream().anyMatch(f -> f.entityType() == EntityType.DRIVERS_LICENSE_NUMBER
                        && f.redactionStyle() == com.securedoc.platform.domain.business.RedactionStyle.KEEP_LAST_FOUR),
                "the printed number keeps its last four, as the entity says: " + savedFindings);
    }

    @Test
    void switchOn_aBarcodePlacedOnlyInPartGoesToAPersonWithItsBox() throws Exception {
        PAGES = List.of(LICENCE, DISCLOSURE);
        startServer("{\"findings\":[]}");

        run(connector(), finder(PART));

        Finding code = barcode();
        assertEquals("ID_BARCODE_NOT_WHOLE", code.placement().reason());
        assertEquals(FindingStatus.DETECTED, code.status());
        assertTrue(code.location().boundingBox() != null);
    }

    @Test
    void switchOn_aPageTheFinderCannotLookAtGoesToAPersonWhole() throws Exception {
        PAGES = List.of(LICENCE, DISCLOSURE);
        startServer("{\"findings\":[]}");

        run(connector(), (pdf, pages) -> {
            throw new IOException("cannot draw the page");
        });

        List<Finding> held = savedFindings.stream()
                .filter(f -> "id-barcode".equals(f.detectorSource().detectorName())).toList();
        assertEquals(1, held.size(), "one page held: " + savedFindings);
        assertEquals(EntityType.UNREAD_PAGE, held.get(0).entityType());
        assertEquals(1, held.get(0).location().pageNumber());
        assertEquals("ID_BARCODE_NOT_CHECKED", held.get(0).placement().reason());
        assertEquals(FindingStatus.DETECTED, held.get(0).status());
    }

    @Test
    void aDocumentWithNoIdFindingIsNeverLookedAt() throws Exception {
        PAGES = List.of(DISCLOSURE);
        startServer("{\"findings\":[]}");

        run(connector(), finder(WHOLE));

        assertTrue(asked.isEmpty(), "not looked at: " + asked);
        assertTrue(savedFindings.stream().noneMatch(f -> "id-barcode".equals(f.detectorSource().detectorName())));
    }

    @Test
    void switchOff_nothingIsLookedAt() throws Exception {
        PAGES = List.of(LICENCE, DISCLOSURE);
        startServer("{\"findings\":[]}");

        run(connector(), null);

        assertTrue(savedFindings.stream().noneMatch(f -> "id-barcode".equals(f.detectorSource().detectorName())),
                "off: " + savedFindings);
        assertTrue(savedFindings.stream().anyMatch(f -> f.entityType() == EntityType.DRIVERS_LICENSE_NUMBER),
                "the licence number itself is still found: " + savedFindings);
    }

    private Finding barcode() {
        assertTrue(savedFindings.stream().anyMatch(f -> f.entityType() == EntityType.DRIVERS_LICENSE_NUMBER
                && !"id-barcode".equals(f.detectorSource().detectorName())), "the page's licence finding: " + savedFindings);
        List<Finding> codes = savedFindings.stream()
                .filter(f -> "id-barcode".equals(f.detectorSource().detectorName())).toList();
        assertEquals(1, codes.size(), "one barcode finding: " + savedFindings);
        return codes.get(0);
    }

    // --- wiring ------------------------------------------------------------------------------

    /** The production shape: the connector inside the document-level resilience decorator. */
    private SensitiveContentAnalysisPort connector() {
        return new ResilientSensitiveContentAnalysisPort(new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(), "text-model", "", Duration.ofSeconds(30), 1, 2,
                Duration.ZERO), null, new SelectiveRetryExecutor(2, Duration.ZERO));
    }

    private void startServer(String content) throws IOException {
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"");
        String envelope = "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"" + escaped
                + "\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5}}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverExecutor = Executors.newCachedThreadPool();
        server.setExecutor(serverExecutor);
        server.createContext("/v1/chat/completions", exchange -> {
            requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = envelope.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    private DetectSensitiveDataResult run(SensitiveContentAnalysisPort ai, IdBarcodePort finder) {
        EnumSet<EntityType> enabled = EnumSet.of(EntityType.DRIVERS_LICENSE_NUMBER, EntityType.DATE_OF_BIRTH);
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        // The entity keeps a licence number's last four: the barcode is still removed whole.
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, enabled, 0.80, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now(), true, com.securedoc.platform.domain.business.PageBatchSettings.DEFAULTS,
                java.util.Set.of(), java.util.Set.of(EntityType.DRIVERS_LICENSE_NUMBER), true);
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(), new Packages(), new Artifacts(), new Storage(),
                ai, rules, rules, new Policies(policy), new Extraction(), new Findings(),
                events::add, new AuditService(auditRecords::add))
                .withIdBarcodes(finder);
        fixture();
        return service.execute(DetectSensitiveDataCommand.of(
                fixture.document.id(), fixture.pkg.id(), tenantId, CorrelationId.generate()));
    }

    private void fixture() {
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD,
                ActorId.of(UUID.randomUUID()), PackageMetadata.empty());
        List<Page> pages = new ArrayList<>();
        for (int n = 1; n <= PAGES.size(); n++) pages.add(Page.of(n, 0, 0));
        Document document = Document.reconstitute(DocumentId.of(UUID.randomUUID()), tenantId, pkg.id(),
                FileName.of("licence.pdf"), MimeType.pdf(), 100, Checksum.sha256("d"), DocumentType.PDF,
                Instant.now(), DocumentStatus.DETECTING, pages, Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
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
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { return List.of(); }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { }
    }

    private record Policies(TenantRedactionPolicy policy) implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) { return Optional.of(policy); }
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

    /** OCR-read pages with a span per word. */
    private static final class Extraction implements TextExtractionPort {
        @Override public TextExtractionOutput extract(InputStream content, String mimeType) {
            List<PageText> pages = new ArrayList<>();
            int characters = 0;
            for (int number = 1; number <= PAGES.size(); number++) {
                String text = PAGES.get(number - 1);
                List<TextSpan> spans = new ArrayList<>();
                String[] lines = text.split("\n", -1);
                int offset = 0;
                for (int line = 0; line < lines.length; line++) {
                    java.util.regex.Matcher word = java.util.regex.Pattern.compile("\\S+").matcher(lines[line]);
                    while (word.find()) {
                        spans.add(new TextSpan(offset + word.start(), offset + word.end(),
                                0.05 + word.start() * 0.01, 0.05 + line * 0.04,
                                (word.end() - word.start()) * 0.01, 0.03, word.group().contains("?") ? 0.31 : 0.95));
                    }
                    offset += lines[line].length() + 1;
                }
                pages.add(new PageText(number, 612, 792, text, spans, ExtractionSource.OCR, 0.6));
                characters += text.length();
            }
            return new TextExtractionOutput(pages, characters, true);
        }
    }
}
