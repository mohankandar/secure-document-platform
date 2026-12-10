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
 * Task 0313 (design chat 9 Dec 12:32/13:00) through the detection service, both switches in both positions:
 * {@code securedoc.detection.other-label-beats-shape.enabled} (a) and {@code securedoc.detection.date-role.enabled} (b).
 * The product's rules, the real connector against a stub AI server. Made-up values.
 */
class Task0313DetectionServiceTest {

    @org.junit.jupiter.api.BeforeEach
    void noSharedAiRequestLimit() {
        com.securedoc.platform.ai.analysis.AiServerRequestLimit.set(0);
    }

    private static final String NOTHING = "{\"findings\":[]}";
    private static List<String> PAGES = List.of();
    private final List<String> requestBodies = new CopyOnWriteArrayList<>();

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> savedFindings = new CopyOnWriteArrayList<>();
    private final List<AuditRecord> auditRecords = new CopyOnWriteArrayList<>();
    private final List<DomainEvent> events = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private ExecutorService serverExecutor;
    private Fixture fixture;
    private SensitiveDataDetectionService service;

    @AfterEach
    void stop() {
        if (service != null) service.withDateRole(false); // the vision check's switch is the JVM's: back to the default
        if (server != null) server.stop(0);
        if (serverExecutor != null) serverExecutor.shutdownNow();
    }

    /** A points contract's reservation box: a business's number in an SSN's shape, under its own caption. */
    private static final String CONTRACT = "Points Contract\nOwner Sample Owner\nService Reference: 412-55-7310\n";

    /** A licence whose dates carry only the card's field codes. */
    private static final String LICENCE = "CARTEIRA NACIONAL DE HABILITACAO\nSAMPLE OWNER\n3 14/07/1983\n"
            + "4a 02/05/2015\n4b 02/05/2025\n";

    private static String finding(String kind, String value, String context) {
        return "{\"pageNumber\":1,\"entityType\":\"" + kind + "\",\"matchedText\":\"" + value
                + "\",\"contextText\":\"" + context + "\",\"confidence\":0.9}";
    }

    /** Task 0298 (same-value copies) with 0313: a value held as a business number gives no copies. */
    private boolean sameValue;

    private static final String CONTRACT_WITH_COPY = CONTRACT + "filed 412-557-310 ref\n";

    @Test
    void withSameValueCopiesAHeldBusinessReferenceGivesNoCopy() throws Exception {
        sameValue = true;
        PAGES = List.of(CONTRACT_WITH_COPY);
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), true);
        assertEquals(List.of(), values(EntityType.SSN), "no reference, no copy of it");

        stop();
        savedFindings.clear();
        fingerprints = (tenant, digits) -> "k1:" + Integer.toHexString(digits.hashCode());
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), true);
        assertEquals(List.of("412-55-7310"), values(EntityType.SSN), "with keys: the hold only, no copy");
        assertFalse(savedFindings.stream().anyMatch(f -> "same-value".equals(f.detectorSource().detectorName())));
    }

    @Test
    void withSameValueCopiesAndThisSwitchOffTheHeldValueGivesItsCopyAsBefore() throws Exception {
        sameValue = true;
        PAGES = List.of(CONTRACT_WITH_COPY);
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), false);
        assertEquals(List.of("412-55-7310", "412-557-310"), values(EntityType.SSN), "0298 alone: the copy too");
        assertTrue(savedFindings.stream().filter(f -> f.entityType() == EntityType.SSN)
                .allMatch(f -> f.status() == FindingStatus.DETECTED), "a person decides both");
    }

    @Test
    void offAnSsnShapedServiceReferenceIsHeldForAPerson() throws Exception {
        PAGES = List.of(CONTRACT);
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), false);
        assertEquals(List.of("412-55-7310"), values(EntityType.SSN), "held, as before 0313");
        assertTrue(savedFindings.stream().filter(f -> f.entityType() == EntityType.SSN)
                .allMatch(f -> f.status() == FindingStatus.DETECTED), "a person decides");
    }

    @Test
    void onAnSsnShapedServiceReferenceIsNoFinding() throws Exception {
        PAGES = List.of(CONTRACT);
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), true);
        assertEquals(List.of(), values(EntityType.SSN));
    }

    @Test
    void onTheSameDigitsUnderAnSsnLabelKeepTheirHoldAndCover() throws Exception {
        PAGES = List.of(CONTRACT + "SSN: 412-55-7310\n");
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), true);
        assertEquals(List.of("412-55-7310", "412-55-7310"), values(EntityType.SSN));
    }

    @Test
    void theLicencesIssueAndExpiryDatesAreNoDatesOfBirthOnlyWhenOn() throws Exception {
        PAGES = List.of(LICENCE);
        String answer = "{\"findings\":[" + String.join(",",
                finding("DATE_OF_BIRTH", "14/07/1983", "3 14/07/1983"),
                finding("DATE_OF_BIRTH", "02/05/2015", "4a 02/05/2015"),
                finding("DATE_OF_BIRTH", "02/05/2025", "4b 02/05/2025")) + "]}";
        startServer(answer);
        run(connector(), EnumSet.of(EntityType.DATE_OF_BIRTH), true);
        List<String> on = values(EntityType.DATE_OF_BIRTH);
        assertFalse(on.contains("02/05/2015") || on.contains("02/05/2025"), "4a and 4b: " + on);

        stop();
        savedFindings.clear();
        startServer(answer);
        run(connector(), EnumSet.of(EntityType.DATE_OF_BIRTH), false);
        List<String> off = values(EntityType.DATE_OF_BIRTH);
        assertTrue(off.contains("02/05/2015"), "off: as before 0313, the AI's issue date is offered: " + off);
    }

    /** Task 0313 (a) with keys: a stand-in keyed fingerprint (never the digits). */
    private com.securedoc.platform.application.detection.service.CaseBusinessNumbers.Fingerprints fingerprints;

    @Test
    void withKeysTheServiceReferenceIsHeldAndMarkedForTheCaseGate() throws Exception {
        fingerprints = (tenant, digits) -> "k1:" + Integer.toHexString(digits.hashCode());
        PAGES = List.of(CONTRACT);
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), true);
        assertEquals(List.of("412-55-7310"), values(EntityType.SSN), "kept for the case gate, not dropped here");
        Finding hold = savedFindings.stream().filter(f -> f.entityType() == EntityType.SSN).findFirst().orElseThrow();
        assertEquals(FindingStatus.DETECTED, hold.status());
        assertTrue(hold.valueFingerprint().startsWith("B:"), "a business hold");
        assertFalse(hold.valueFingerprint().contains("4125573"), "never the digits");
    }

    @Test
    void withKeysTheSameDigitsUnderAnSsnLabelInTheDocumentAreNoBusinessHold() throws Exception {
        fingerprints = (tenant, digits) -> "k1:" + Integer.toHexString(digits.hashCode());
        PAGES = List.of(CONTRACT + "SSN: 412-55-7310\n");
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), true);
        List<String> marks = savedFindings.stream().filter(f -> f.entityType() == EntityType.SSN)
                .map(Finding::valueFingerprint).sorted().toList();
        assertEquals(2, marks.size(), marks.toString());
        assertEquals(marks.get(0), marks.get(1), "the same digits, the same fingerprint: " + marks);
        assertFalse(marks.get(0).startsWith("B:"), "an SSN in the document: the reference is no business hold: " + marks);
    }

    @Test
    void offNoFindingCarriesAFingerprint() throws Exception {
        fingerprints = (tenant, digits) -> "k1:" + Integer.toHexString(digits.hashCode());
        PAGES = List.of(CONTRACT);
        startServer(NOTHING);
        run(connector(), EnumSet.of(EntityType.SSN), false);
        assertTrue(savedFindings.stream().allMatch(f -> f.valueFingerprint() == null));
    }

    private List<String> values(EntityType type) {
        String text = PAGES.get(0);
        return savedFindings.stream().filter(f -> f.entityType() == type)
                .map(f -> text.substring(f.location().startOffset(), f.location().endOffset())).sorted().toList();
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

    private DetectSensitiveDataResult run(SensitiveContentAnalysisPort ai, EnumSet<EntityType> enabled, boolean on) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, enabled, 0.80, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(), new Packages(), new Artifacts(), new Storage(),
                ai, rules, rules, new Policies(policy), new Extraction(), new Findings(),
                events::add, new AuditService(auditRecords::add))
                .withOtherLabelBeatsShape(on)
                .withValueFingerprints(fingerprints)
                .withDateRole(on)
                .withSameValueCopies(sameValue);
        this.service = service;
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
                FileName.of("loan.pdf"), MimeType.pdf(), 100, Checksum.sha256("d"), DocumentType.PDF,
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

    /** Native-text pages with a span per word, so findings get boxes as in a real PDF. */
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
                                (word.end() - word.start()) * 0.01, 0.03));
                    }
                    offset += lines[line].length() + 1;
                }
                pages.add(new PageText(number, 612, 792, text, spans, ExtractionSource.NATIVE_PDF_TEXT, 1.0));
                characters += text.length();
            }
            return new TextExtractionOutput(pages, characters, true);
        }
    }
}
