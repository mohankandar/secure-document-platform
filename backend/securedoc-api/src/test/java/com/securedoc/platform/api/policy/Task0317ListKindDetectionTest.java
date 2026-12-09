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
 * Task 0317 through the product's detection service: a <b>data-only</b> kind of the kinds list (here a made-up "Medical
 * record number", added as data) is found by its shape after its own label, only with the kinds-list switch on and the
 * kind on for the entity; it is a CUSTOM finding carrying its key, covered, or held for a person when its proof fails.
 * Off, or the kind off: nothing, as before 0317. Fake values only.
 */
class Task0317ListKindDetectionTest {

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> saved = new CopyOnWriteArrayList<>();
    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
    private static final SensitiveDataDetectionPort NO_RULES = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
    private String pageText;
    private final List<DiscoveredSensitiveContent> aiAnswer = List.of();
    private final boolean lastFourOn = false;
    private boolean switchOn = true;
    private Set<String> on = Set.of("MEDICAL_RECORD_NUMBER", "TEST_CHECKED_REF");
    private final com.securedoc.platform.application.port.out.ListKindSettings settings =
            new com.securedoc.platform.application.port.out.ListKindSettings() {
                @Override public Set<String> enabled(TenantId t) { return on; }
                @Override public void save(TenantId t, Set<String> e, Instant at) { }
            };
    private com.securedoc.platform.domain.kinds.KindsList kinds = testList();
    private java.util.function.Function<String, List<List<String>>> labels = KindLabelsForTest::labels;

    @Test
    void aLabelledValueOfADataOnlyKindIsFoundAndCovered() {
        pageText = "Patient: see file\nMedical record number: MR-4471023\nVisit 3";
        List<Finding> found = run(NO_RULES, EnumSet.of(EntityType.SSN));
        assertEquals(1, found.size());
        Finding f = found.get(0);
        assertEquals(EntityType.CUSTOM, f.entityType());
        assertEquals("MEDICAL_RECORD_NUMBER", f.kind());
        assertEquals(FindingStatus.CONFIRMED, f.status(), "own label and shape: covered");
        assertTrue(f.location().hasBoundingBox());
        assertEquals("medical record number", f.placement().labelWords());
        assertEquals("MR-4471023", pageText.substring(f.location().startOffset(), f.location().endOffset()));
    }

    @Test
    void theShapeAloneIsNotEnough() {
        pageText = "Order MR-4471023 shipped\nReference: MR-4471023";
        assertEquals(List.of(), run(NO_RULES, EnumSet.of(EntityType.SSN)), "no own label: not this kind");
    }

    @Test
    void aLabelOnAnotherLineIsNotItsLabel() {
        pageText = "Medical record number:\n\nTotal MR-4471023";
        assertEquals(List.of(), run(NO_RULES, EnumSet.of(EntityType.SSN)));
    }

    @Test
    void aFailedProofGoesToAPerson() {
        pageText = "Checked ref: 4111111111111112";
        List<Finding> found = run(NO_RULES, EnumSet.of(EntityType.SSN));
        assertEquals(1, found.size());
        assertEquals("TEST_CHECKED_REF", found.get(0).kind());
        assertEquals(FindingStatus.DETECTED, found.get(0).status(), "proof failed: a person decides");
        assertEquals("KIND_UNSURE", found.get(0).placement().reason());
        pageText = "Checked ref: 4111111111111111";
        assertEquals(FindingStatus.CONFIRMED, run(NO_RULES, EnumSet.of(EntityType.SSN)).get(0).status());
    }

    @Test
    void switchOffOrKindOffFindsNothing() {
        pageText = "Medical record number: MR-4471023";
        switchOn = false;
        assertEquals(List.of(), run(NO_RULES, EnumSet.of(EntityType.SSN)), "switch off: as before 0317");
        switchOn = true;
        on = Set.of();
        assertEquals(List.of(), run(NO_RULES, EnumSet.of(EntityType.SSN)), "kind off for the entity");
    }

    @Test
    void builtInKindsAreFoundAsBeforeBesideIt() {
        pageText = "Borrower SSN: 287-65-4321\nMRN: MR-4471023";
        List<Finding> found = run(rules, EnumSet.of(EntityType.SSN));
        assertEquals(1, found.stream().filter(f -> f.entityType() == EntityType.SSN).count());
        assertEquals(1, found.stream().filter(f -> "MEDICAL_RECORD_NUMBER".equals(f.kind())).count());
        assertTrue(found.stream().filter(f -> f.entityType() == EntityType.SSN).allMatch(f -> f.kind().equals("SSN")));
    }

    @Test
    void aLabelAloneOnTheLineAboveIsItsLabel() {
        pageText = "Medical record number\nMR-4471023\nNotes";
        assertEquals("MEDICAL_RECORD_NUMBER", run(NO_RULES, EnumSet.of(EntityType.SSN)).get(0).kind());
        pageText = "Medical record number\nTotal MR-4471023";
        assertEquals(List.of(), run(NO_RULES, EnumSet.of(EntityType.SSN)), "the value does not begin its line");
    }

    // ------------------------------------------------------------------ the plug-in test (design chat 9 Dec 16:15)

    /**
     * A made-up kind and a tiny made-up language, both as data files only (test resources {@code plugin-0317/}), with no
     * code change: the kind is in the list (checked like the shipped one), appears in the endpoint in that language, is
     * found under that language's label and covered, and its small set has no leak and nothing covered wrongly.
     */
    @Test
    void aPlugInKindAndLanguageWorkAsDataOnly() {
        kinds = com.securedoc.platform.domain.kinds.KindsList.builtIn().withPlugIn("plugin-0317/medical-record-number.properties");
        com.securedoc.platform.application.detection.kinds.KindsListCheck.verify(kinds, com.securedoc.platform
                .application.detection.ownlabel.LanguagePacks.builtIn());
        var packs = com.securedoc.platform.application.detection.ownlabel.LanguagePacks.builtIn()
                .with("qx", "plugin-0317/labels-qx.properties");
        labels = packs::list;
        assertEquals(com.securedoc.platform.domain.kinds.KindsList.builtIn().version() + "+mrn-1", kinds.version());

        com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(true);
        var endpoint = new com.securedoc.platform.api.controller.KindsListController(kinds, packs).kinds("qx").getBody();
        var view = endpoint.kinds().stream().filter(k -> k.key().equals("MEDICAL_RECORD_NUMBER")).findFirst().orElseThrow();
        assertEquals("Zorvi kantel", view.name(), "named in the test language");
        assertEquals(false, view.locked());
        assertEquals("Medical record number", new com.securedoc.platform.api.controller.KindsListController(kinds, packs)
                .kinds("en").getBody().kinds().stream().filter(k -> k.key().equals("MEDICAL_RECORD_NUMBER")).findFirst()
                .orElseThrow().name(), "English falls back to the list's own name");

        // The small set: [page text, the values that must be covered (empty: nothing may be covered)].
        String[][] set = {
                {"Zorvi kantel: MR-4471023\nVisit 3", "MR-4471023"},
                {"ZK nummo 30551872", "30551872"},
                {"Zorvi kantel\nMR-1029384", "MR-1029384"},
                {"Order MR-4471023 shipped\nInvoice 30551872", ""},
                {"Zorvi kantel:\n\nTotal 30551872", ""},
                {"Borrower SSN: 287-65-4321\nZorvi kantel MR-77665544", "MR-77665544"},
        };
        int leaks = 0;
        int wronglyCovered = 0;
        for (String[] page : set) {
            pageText = page[0];
            List<Finding> found = run(NO_RULES, EnumSet.of(EntityType.SSN)).stream()
                    .filter(f -> "MEDICAL_RECORD_NUMBER".equals(f.kind())).toList();
            List<String> covered = found.stream().filter(f -> f.status() == FindingStatus.CONFIRMED)
                    .map(f -> pageText.substring(f.location().startOffset(), f.location().endOffset())).toList();
            List<String> must = page[1].isEmpty() ? List.of() : List.of(page[1]);
            leaks += (int) must.stream().filter(v -> !covered.contains(v)).count();
            wronglyCovered += (int) covered.stream().filter(v -> !must.contains(v)).count();
            assertTrue(found.stream().allMatch(f -> f.location().hasBoundingBox()), "every finding is placed");
            assertTrue(found.stream().allMatch(f -> f.confidence().value() >= 0.80), "scored at the covering line");
        }
        com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(false);
        assertEquals(0, leaks, "no leak in the plug-in's small set");
        assertEquals(0, wronglyCovered, "nothing covered wrongly");
    }

    @org.junit.jupiter.api.AfterEach
    void switchBack() {
        com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(false);
    }

    // ------------------------------------------------------------------ card expiry, the shipped data-only kind

    private List<String> cardExpiries(String text) {
        kinds = com.securedoc.platform.domain.kinds.KindsList.builtIn();
        labels = com.securedoc.platform.application.detection.ownlabel.LanguagePacks.builtIn()::list;
        on = Set.of("CARD_EXPIRY");
        pageText = text;
        return run(NO_RULES, EnumSet.of(EntityType.SSN)).stream().filter(f -> "CARD_EXPIRY".equals(f.kind()))
                .filter(f -> f.status() == FindingStatus.CONFIRMED)
                .map(f -> pageText.substring(f.location().startOffset(), f.location().endOffset())).toList();
    }

    @Test
    void aCardsExpiryIsCoveredOnAPageNamingACardNumber() {
        assertEquals(List.of("08/27"), cardExpiries("Card number: 4111 1111 1111 1111\nExp: 08/27"));
        assertEquals(List.of("08/27/2029"), cardExpiries("Credit card 4111 1111 1111 1111\nValid thru 08/27/2029"),
                "the whole date, never a part");
        assertEquals(List.of("08/2027"), cardExpiries("Número de tarjeta 4111\nFecha de vencimiento: 08/2027"
                .replace("Número de tarjeta", "Card number")), "a pack's other language");
    }

    @Test
    void anExpiryIsNotACardsOffACardPageOrOnAnIdCard() {
        assertEquals(List.of(), cardExpiries("Exp: 08/27"), "no card number named on the page");
        assertEquals(List.of(), cardExpiries("DRIVER LICENSE\nCard number 0387134909\nExp: 08/2030"), "an ID card");
        assertEquals(List.of(), cardExpiries("Card number: 4111 1111 1111 1111\nStatement date 08/27"), "no own label");
    }

    @Test
    void cardExpiryIsNotLookedForWithTheSwitchOff() {
        switchOn = false;
        assertEquals(List.of(), cardExpiries("Card number: 4111 1111 1111 1111\nExp: 08/27"));
    }

    @Test
    void theEndpointShowsCardExpiryOnlyWithTheSwitchOn() {
        var list = com.securedoc.platform.domain.kinds.KindsList.builtIn();
        assertTrue(new com.securedoc.platform.api.controller.KindsListController(list).kinds(null).getBody().kinds()
                .stream().noneMatch(k -> k.key().equals("CARD_EXPIRY")), "off: it cannot be found or saved");
        com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(true);
        var view = new com.securedoc.platform.api.controller.KindsListController(list).kinds(null).getBody().kinds()
                .stream().filter(k -> k.key().equals("CARD_EXPIRY")).findFirst().orElseThrow();
        assertEquals("Card expiry date", view.name());
        assertEquals(false, view.suggested(), "owner 16:14: off at install");
        assertEquals("card", view.group());
        assertEquals(List.of(), view.presets(), "in no preset (design chat 16:36)");
    }

    @Test
    void aPlugInThatChangesTheListIsRefused() {
        var list = com.securedoc.platform.domain.kinds.KindsList.builtIn();
        java.util.Properties p = new java.util.Properties();
        p.setProperty("plugin.kinds", "SSN");
        p.setProperty("plugin.version", "x-1");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> list.withPlugIn(p), "a built-in kind");
        p.setProperty("plugin.kinds", "MEDICAL_RECORD_NUMBER");
        p.setProperty("kind.SSN.default", "off");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> list.withPlugIn(p), "another kind's key");
        p.remove("kind.SSN.default");
        p.setProperty("preset.PCI_DSS.name", "x");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> list.withPlugIn(p), "a preset");
    }

    private static final class KindLabelsForTest {
        static List<List<String>> labels(String key) {
            return switch (key) {
                case "kind.MEDICAL_RECORD_NUMBER.words-for" -> List.of(List.of("medical", "record", "number"), List.of("mrn"));
                case "kind.TEST_CHECKED_REF.words-for" -> List.of(List.of("checked", "ref"));
                default -> List.of();
            };
        }
    }

    private static com.securedoc.platform.domain.kinds.KindsList testList() {
        java.util.Properties p = new java.util.Properties();
        try (var in = com.securedoc.platform.domain.kinds.KindsList.class.getClassLoader()
                .getResourceAsStream(com.securedoc.platform.domain.kinds.KindsList.RESOURCE)) {
            p.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        p.setProperty("kinds.order", p.getProperty("kinds.order") + "|MEDICAL_RECORD_NUMBER|TEST_CHECKED_REF");
        add(p, "MEDICAL_RECORD_NUMBER", "Medical record number", "AA-N{6,8}|N{8}", "label-only");
        add(p, "TEST_CHECKED_REF", "Checked reference", "N{16}", "luhn");
        return com.securedoc.platform.domain.kinds.KindsList.read(p);
    }

    private static void add(java.util.Properties p, String key, String name, String shapes, String proof) {
        p.setProperty("kind." + key + ".name", name);
        p.setProperty("kind." + key + ".group", "identity");
        p.setProperty("kind." + key + ".detection", "pattern");
        p.setProperty("kind." + key + ".finders", "pattern");
        p.setProperty("kind." + key + ".proof", proof);
        p.setProperty("kind." + key + ".shapes", shapes);
        p.setProperty("kind." + key + ".whose", "person");
        p.setProperty("kind." + key + ".default", "off");
        p.setProperty("kind." + key + ".suggested", "off");
        p.setProperty("kind." + key + ".locked", "false");
        p.setProperty("kind." + key + ".styles", "remove");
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
        service.withListKindsWhen(switchOn, kinds, settings, labels);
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
