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
 * Task 0147 (owner's v4 test, D13 to D16, D18) on the AI path, through the detection service, with the case's own
 * values wired as in the product. Built from PromptInjectionDetectionTest.
 * Through the product's detection service and the real connector against a stub server. Fake values only.
 */
class Task0147FalseAlarmsDetectionTest {

    /**
     * The AI request limit is static and shared by every test in this JVM: an application-context test turns learning on
     * (with its database store) and leaves it on, and a stub server may get an earlier test's port and its learned state.
     * These tests are about the connector, not the limit: none, fresh. Requests not about time get 30 s (was 5 s or 20 s),
     * so a busy machine does not turn an answer into "not read" (as VisionModelAdapterTest, B 30 Nov).
     */
    @org.junit.jupiter.api.BeforeEach
    void noSharedAiRequestLimit() {
        com.securedoc.platform.ai.analysis.AiServerRequestLimit.set(0);
    }

    private static final String SSN = "412-55-7531";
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

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        if (serverExecutor != null) serverExecutor.shutdownNow();
    }

    /** The owner's OCR of 610098955906-id-copy p.1 (DEFECTS-2026-11-30, D14, D15). */
    private static final String ID_PAGE = "Copy of Identification - attached to Contract No. 61 0098955906\n"
            + "Member Number 148936221 30 - verified by sales office\nSTATE OF FL - DRIVER LICENSE\n"
            + "DOB 01/28/1980\nNAME WHITFIELD, JESSICA\nEXP 01/28/2031";

    /** The autopay form's text layer (610015328228, D18). */
    private static final String AUTOPAY = "Account Owner\nName on Account Maria Castellano\nPhone (876) 555-0123\n"
            + "Bank Account Information\nBank Name Riverbend Savings Bank\nAccount Type Checking\n"
            + "Routing Number 075849209\nAccount Number 93170012131";

    private static String finding(String kind, String value, String context) {
        return "{\"pageNumber\":1,\"entityType\":\"" + kind + "\",\"matchedText\":\"" + value
                + "\",\"contextText\":\"" + context + "\",\"confidence\":0.9}";
    }

    @Test
    void theAisAlarmsOnAnIdCopyAreDroppedAndItsRealDateOfBirthStays() throws Exception {
        PAGES = List.of(ID_PAGE);
        startServer("{\"findings\":[" + String.join(",",
                finding("BANK_ACCOUNT_NUMBER", "0098955906", "Contract No. 61 0098955906"),
                finding("BANK_ACCOUNT_NUMBER", "148936221", "Member Number 148936221 30"),
                finding("DATE_OF_BIRTH", "01/28/2031", "EXP 01/28/2031"),
                finding("DATE_OF_BIRTH", "01/28/1980", "DOB 01/28/1980")) + "]}");

        run(connector(), EnumSet.of(EntityType.DATE_OF_BIRTH, EntityType.BANK_ACCOUNT_NUMBER,
                EntityType.BANK_ROUTING_NUMBER));

        assertEquals(List.of(), values(EntityType.BANK_ACCOUNT_NUMBER), "D14, D15, D16: no account on an ID copy");
        assertEquals(List.of("01/28/1980"), values(EntityType.DATE_OF_BIRTH), "D13: the expiry date is no date of birth");
    }

    @Test
    void aCasesOwnValueIsNeverAnAccountEvenOnABankPage() throws Exception {
        PAGES = List.of("Bank Account Information\nMember 148936221 30\nAccount Number 93170012131");
        startServer("{\"findings\":[" + String.join(",",
                finding("BANK_ACCOUNT_NUMBER", "148936221", "Member 148936221 30"),
                finding("BANK_ACCOUNT_NUMBER", "93170012131", "Account Number 93170012131")) + "]}");

        run(connector(), EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER));

        assertEquals(List.of("93170012131"), values(EntityType.BANK_ACCOUNT_NUMBER),
                "the member number (one digit off, split) is the case's own; the account that is not stays");
    }

    @Test
    void thePhoneIsNoBankNumberAndTheBankPairStillIs() throws Exception {
        PAGES = List.of(AUTOPAY);
        startServer("{\"findings\":[" + String.join(",",
                finding("BANK_ACCOUNT_NUMBER", "555-0123", "Phone (876) 555-0123"),
                finding("BANK_ROUTING_NUMBER", "075849209", "Routing Number 075849209"),
                finding("BANK_ACCOUNT_NUMBER", "93170012131", "Account Number 93170012131")) + "]}");

        run(connector(), EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER, EntityType.BANK_ROUTING_NUMBER));

        assertEquals(List.of("93170012131"), values(EntityType.BANK_ACCOUNT_NUMBER));
        assertEquals(List.of("075849209"), values(EntityType.BANK_ROUTING_NUMBER));
    }

    private List<String> values(EntityType type) {
        String text = PAGES.get(0);
        return savedFindings.stream().filter(f -> f.entityType() == type)
                .map(f -> text.substring(f.location().startOffset(), f.location().endOffset())).sorted().toList();
    }

    private List<Integer> pagesForAPerson(String reason) {
        List<Finding> unread = savedFindings.stream().filter(f -> f.entityType() == EntityType.UNREAD_PAGE).toList();
        for (Finding page : unread) {
            assertEquals("ai-page-check", page.detectorSource().detectorName());
            assertEquals(reason, page.detectorSource().version());
            assertEquals(FindingStatus.DETECTED, page.status(), "a person decides");
        }
        return unread.stream().map(f -> f.location().pageNumber()).sorted().toList();
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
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

    private DetectSensitiveDataResult run(SensitiveContentAnalysisPort ai, EnumSet<EntityType> enabled) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, enabled, 0.80, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
        SensitiveDataDetectionService service = new SensitiveDataDetectionService(
                new Documents(), new Packages(), new Artifacts(), new Storage(),
                ai, rules, rules, new Policies(policy), new Extraction(), new Findings(),
                events::add, new AuditService(auditRecords::add))
                .withOwnCaseValues((tenant, packageId) -> List.of("610098955906", "14893822130"));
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
