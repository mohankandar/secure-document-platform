package com.securedoc.platform.application.record;

import com.securedoc.platform.application.audit.query.AuditRecordSummary;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.RedactionRecordRepository;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingDecision;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0294 (R7): writes the redaction record of a delivered document, once, from rows already there (its findings and
 * the case's audit rows): no page is read again, so a bulk night costs one insert per document. The record holds kinds,
 * pages, places, how each item was found, who or what decided it and why it was held, the pages a person finished and
 * the checks on the delivered file. Never a value, a file name or a name read from the document.
 */
public final class RedactionRecordService {

    private static final Logger log = LoggerFactory.getLogger(RedactionRecordService.class);

    /** Audit actions read for the record: the checks on each document, people's decisions and finished pages. */
    static final Set<String> CHECKS = Set.of("DOCUMENT_REDACTION_VERIFIED", "DOCUMENT_FINAL_CHECK", "DOCUMENT_SECOND_CHECK");
    static final Set<String> PERSON_ROWS = Set.of("FINDING_CONFIRMED", "FINDING_DISMISSED", "FINDING_BOUNDING_BOX_UPDATED",
            "REVIEW_PAGE_CHECKED", "REVIEW_PAGE_FINISHED");
    /**
     * Only these keys of a checks audit detail reach the record, and only as a count, a flag or a code word (never free
     * text, never a list): pages checked, boxes expected and covered, how the text was checked, values checked, pages
     * a person checked before, pages sent to a person, pages read again.
     */
    static final Set<String> FACT_KEYS = Set.of("pages", "expectedRedactions", "coveredRedactions", "redactedPagesText",
            "redactedPagesExtractableText", "valuesChecked", "checkedByAPersonBefore", "pagesToCheck", "readAgain");
    private static final Pattern FACT = Pattern.compile("\\b([a-zA-Z]{1,40})=(\\d{1,6}|true|false|[A-Z][A-Z_]{0,30})(?=[,;\\s)]|$)");
    private static final Pattern PAGE = Pattern.compile("\\bpage=(\\d{1,6})\\b");
    private static final String SYSTEM = "00000000-0000-0000-0000-000000000000";

    private final RedactionRecordRepository records;
    private final FindingRepository findings;
    private final AuditQueryPort audit;
    private final com.securedoc.platform.application.port.out.DocumentRepository documents;
    private final com.securedoc.platform.application.service.AuditService auditService;
    private final com.securedoc.platform.application.port.out.RedactionRecordPdfPort pdf;

    public RedactionRecordService(RedactionRecordRepository records, FindingRepository findings, AuditQueryPort audit,
                                  com.securedoc.platform.application.port.out.DocumentRepository documents,
                                  com.securedoc.platform.application.service.AuditService auditService,
                                  com.securedoc.platform.application.port.out.RedactionRecordPdfPort pdf) {
        this.records = Objects.requireNonNull(records);
        this.findings = Objects.requireNonNull(findings);
        this.audit = Objects.requireNonNull(audit);
        this.documents = Objects.requireNonNull(documents);
        this.auditService = Objects.requireNonNull(auditService);
        this.pdf = Objects.requireNonNull(pdf);
    }

    private com.securedoc.platform.application.port.out.CaseIntakeTypes intakeTypes;
    private com.securedoc.platform.application.port.out.RoutingRuleRepository routingRules;

    /**
     * Task 0307 (R12, owner Q4): a migration case's record says 'routing: skipped: migration' when split routing will
     * leave out live-only rules. Worked out here as the routing filter does (routing runs after this record is written).
     */
    public RedactionRecordService withRouting(com.securedoc.platform.application.port.out.CaseIntakeTypes intakeTypes,
                                              com.securedoc.platform.application.port.out.RoutingRuleRepository routingRules) {
        this.intakeTypes = Objects.requireNonNull(intakeTypes);
        this.routingRules = Objects.requireNonNull(routingRules);
        return this;
    }

    /** Live-only rules a migration case leaves out; 0 for a live case or with no routing wired. */
    private int liveRulesLeftOut(TenantId tenantId, PackageId packageId) {
        if (intakeTypes == null) return 0;
        if (intakeTypes.of(tenantId, packageId) != com.securedoc.platform.domain.intake.IntakeType.MIGRATION) return 0;
        return (int) routingRules.findEnabledByTenantId(tenantId).stream()
                .filter(r -> !r.appliesTo(com.securedoc.platform.domain.intake.IntakeType.MIGRATION)).count();
    }

    /**
     * A document's records, newest delivery first, for the entity the person is signed in to. Empty with
     * {@code documentKnown} true: the document is the entity's but has no record (delivered before task 0294, or not
     * delivered yet): the screen says 'not recorded', never a made-up record.
     */
    public record DocumentRecords(List<RedactionRecord> records, boolean documentKnown) { }

    /** Who reads, for the audit row. */
    public record Reader(TenantId tenantId, com.securedoc.platform.domain.identity.ActorId actorId,
                         com.securedoc.platform.domain.identity.CorrelationId correlationId) { }

    /** Every view is audited; another entity's document is not found (NotFound, nothing told about it). */
    public DocumentRecords ofDocument(Reader reader, DocumentId documentId) {
        List<RedactionRecord> found = records.ofDocument(reader.tenantId().value(), documentId.value());
        boolean known = !found.isEmpty() || documents.findByIdAndTenantId(documentId, reader.tenantId()).isPresent();
        if (!known) throw new com.securedoc.platform.application.exception.NotFoundException("Document", documentId.toString());
        viewed(reader, documentId, found.isEmpty() ? null : found.get(0), "view");
        return new DocumentRecords(found, true);
    }

    /** The case's records, newest delivery first (no audit row: a list of ids and dates, no record is opened). */
    public List<RedactionRecord> ofCase(TenantId tenantId, PackageId packageId) {
        return records.ofCase(tenantId.value(), packageId.value());
    }

    /** The PDF of one delivery's record (the newest when {@code cycle} is null); audited. */
    public byte[] pdf(Reader reader, DocumentId documentId, Integer cycle) {
        RedactionRecord record = records.ofDocument(reader.tenantId().value(), documentId.value()).stream()
                .filter(r -> cycle == null || r.exportCycle() == cycle)
                .findFirst()
                .orElseThrow(() -> new com.securedoc.platform.application.exception.NotFoundException(
                        "RedactionRecord", documentId.toString()));
        byte[] bytes = pdf.render(record);
        viewed(reader, documentId, record, "pdf");
        return bytes;
    }

    private void viewed(Reader reader, DocumentId documentId, RedactionRecord record, String how) {
        String detail = "Redaction record " + how + ": document=" + documentId
                + (record == null ? ", recorded=false" : ", cycle=" + record.exportCycle() + ", recordSha256=" + record.recordSha256());
        if (record == null) {
            auditService.recordSuccess(reader.tenantId(), reader.actorId(),
                    com.securedoc.platform.domain.audit.AuditAction.REDACTION_RECORD_VIEWED, "Document",
                    documentId.toString(), reader.correlationId(), detail);
        } else {
            auditService.recordSuccess(reader.tenantId(), reader.actorId(),
                    com.securedoc.platform.domain.audit.AuditAction.REDACTION_RECORD_VIEWED, "Document",
                    documentId.toString(), PackageId.of(record.packageId()), reader.correlationId(), detail);
        }
    }

    /** What was delivered, as the delivery step knows it. */
    public record Delivered(DocumentId documentId, int pageCount, Checksum checksum, long sizeBytes) { }

    /**
     * Task 0362 (leak playbook GAP 2b): the document type the sender declared for a case (its case metadata key
     * {@link #DOCUMENT_TYPE_KEY}), raw; empty when none was declared.
     */
    @FunctionalInterface
    public interface DocumentTypes {
        java.util.Optional<String> of(TenantId tenantId, PackageId packageId);
    }

    /** Task 0362: the case metadata key a sender declares the document type in. */
    public static final String DOCUMENT_TYPE_KEY = "documentType";
    /** Task 0362: a declared type with other characters: never copied, so no free text (and no value) enters a record. */
    public static final String UNSAFE = "UNSAFE";
    /** Task 0362: the declared type could not be read; the record is still written. */
    public static final String UNREAD = "UNREAD";
    private static final java.util.regex.Pattern SAFE_TYPE = java.util.regex.Pattern.compile("[A-Za-z0-9 _.-]{1,40}");

    private DocumentTypes documentTypes;

    /** Task 0362: where the declared document type is read (unset: no key in the record). */
    public RedactionRecordService withDocumentTypes(DocumentTypes types) {
        this.documentTypes = types;
        return this;
    }

    /** Task 0362: the declared type as the record holds it: itself when safe, {@link #UNSAFE} otherwise, null if none. */
    static String safeDocumentType(String declared) {
        if (declared == null || declared.isBlank()) return null;
        String t = declared.strip();
        return SAFE_TYPE.matcher(t).matches() ? t : UNSAFE;
    }

    private String documentType(TenantId tenantId, PackageId packageId) {
        if (documentTypes == null) return null;
        try {
            return safeDocumentType(documentTypes.of(tenantId, packageId).orElse(null));
        } catch (RuntimeException e) {
            log.warn("REDACTION_RECORD_DOCUMENT_TYPE_NOT_READ package={} type={}", packageId, e.getClass().getSimpleName());
            return UNREAD;
        }
    }

    /**
     * Writes one record per delivered document of this cycle; a document that already has one for this cycle (a retry
     * after the acknowledgement) is left as it is. A failure is logged per document and never undoes the delivery.
     *
     * @return the records written
     */
    public int writeAtDelivery(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                               Instant deliveredAt, List<Delivered> delivered) {
        List<AuditRecordSummary> rows;
        int leftOut;
        try {
            java.util.Set<String> wanted = new java.util.HashSet<>(CHECKS);
            wanted.addAll(PERSON_ROWS);
            rows = audit.caseRecords(tenantId, packageId.toString(), wanted);
        } catch (RuntimeException e) {
            log.error("REDACTION_RECORD_NOT_WRITTEN package={} cycle={} reason=AUDIT_READ_FAILED type={}",
                    packageId, exportCycle, e.getClass().getSimpleName());
            return 0;
        }
        try {
            leftOut = liveRulesLeftOut(tenantId, packageId);
        } catch (RuntimeException e) {
            // Task 0307: never a record that leaves out a routing skip it should show: 'not recorded' instead.
            log.error("REDACTION_RECORD_NOT_WRITTEN package={} cycle={} reason=ROUTING_READ_FAILED type={}",
                    packageId, exportCycle, e.getClass().getSimpleName());
            return 0;
        }
        com.securedoc.platform.application.settings.engine.EngineProfile engine;
        try {
            engine = engineProfiles == null ? null : engineProfiles.ofCase(tenantId, packageId).orElse(null);
        } catch (RuntimeException e) {
            // Task 0351: never a record that leaves out the engine settings the case ran with: 'not recorded' instead.
            log.error("REDACTION_RECORD_NOT_WRITTEN package={} cycle={} reason=ENGINE_READ_FAILED type={}",
                    packageId, exportCycle, e.getClass().getSimpleName());
            return 0;
        }
        String documentType = documentType(tenantId, packageId);
        int written = 0;
        for (Delivered d : delivered) {
            try {
                if (records.exists(tenantId.value(), d.documentId().value(), exportCycle)) continue;
                records.add(build(tenantId, packageId, exportCycle, destination, deliveredAt, d,
                        findings.findByDocumentIdAndTenantId(d.documentId(), tenantId), rows, Instant.now(),
                        kindsListVersions == null ? null : kindsListVersions.of(tenantId, packageId).orElse(null),
                        settings(tenantId, deliveredAt), leftOut, engine, documentType));
                written++;
            } catch (RuntimeException e) {
                // The document is delivered; the record view then says 'not recorded' for it (never made up).
                log.error("REDACTION_RECORD_NOT_WRITTEN document={} package={} cycle={} type={}",
                        d.documentId(), packageId, exportCycle, e.getClass().getSimpleName());
            }
        }
        log.info("REDACTION_RECORDS_WRITTEN package={} cycle={} records={}", packageId, exportCycle, written);
        return written;
    }

    private com.securedoc.platform.application.port.out.CaseKindsListVersion kindsListVersions;

    private com.securedoc.platform.application.port.out.EngineProfiles engineProfiles;

    /** Task 0351: the record's body carries the engine settings the case started with (a case from before 0351: none). */
    public RedactionRecordService withEngineProfiles(com.securedoc.platform.application.port.out.EngineProfiles profiles) {
        this.engineProfiles = profiles;
        return this;
    }

    /** Task 0317: the record's body names the kinds list version that searched the case (R7, R15). */
    public RedactionRecordService withKindsListVersions(
            com.securedoc.platform.application.port.out.CaseKindsListVersion versions) {
        this.kindsListVersions = versions;
        return this;
    }

    /** Task 0322: the entity's sensitive-data settings in force at a time (kinds on, presets on). */
    @FunctionalInterface
    public interface SettingsAt {
        Settings at(TenantId tenantId, Instant at);
    }

    /** Task 0322: the kinds and presets switched on, by key, for the record's settings line. */
    public record Settings(Set<String> kindsOn, Set<String> presetsOn) {
        public Settings {
            kindsOn = kindsOn == null ? Set.of() : Set.copyOf(kindsOn);
            presetsOn = presetsOn == null ? Set.of() : Set.copyOf(presetsOn);
        }
    }

    private SettingsAt settingsAt;

    /** Task 0322: the record's body names the settings in force when the case was redacted and delivered. */
    public RedactionRecordService withSettingsAt(SettingsAt settings) {
        this.settingsAt = settings;
        return this;
    }

    /** The settings at delivery, or null when unknown (never made up; a read failure leaves the key out). */
    private Settings settings(TenantId tenantId, Instant at) {
        if (settingsAt == null) return null;
        try {
            return settingsAt.at(tenantId, at);
        } catch (RuntimeException e) {
            log.warn("REDACTION_RECORD_SETTINGS_UNKNOWN tenant={} type={}", tenantId, e.getClass().getSimpleName());
            return null;
        }
    }

    /** The record, built from the document's findings and the case's audit rows (package-private for tests). */
    static RedactionRecord build(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                                 Instant deliveredAt, Delivered d, List<Finding> documentFindings,
                                 List<AuditRecordSummary> caseRows, Instant now) {
        return build(tenantId, packageId, exportCycle, destination, deliveredAt, d, documentFindings, caseRows, now,
                null, 0);
    }

    /**
     * As above; {@code kindsListVersion} (task 0317) is the kinds list that searched the case, written in the body as
     * {@code kindsListVersion} when known (no key for a case searched before 0317).
     */
    static RedactionRecord build(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                                 Instant deliveredAt, Delivered d, List<Finding> documentFindings,
                                 List<AuditRecordSummary> caseRows, Instant now, String kindsListVersion) {
        return build(tenantId, packageId, exportCycle, destination, deliveredAt, d, documentFindings, caseRows, now,
                kindsListVersion, null, 0);
    }

    /** As above; {@code settings} (task 0322), when known, is written as {@code settings: {kindsOn, presetsOn}}. */
    static RedactionRecord build(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                                 Instant deliveredAt, Delivered d, List<Finding> documentFindings,
                                 List<AuditRecordSummary> caseRows, Instant now, String kindsListVersion,
                                 Settings settings) {
        return build(tenantId, packageId, exportCycle, destination, deliveredAt, d, documentFindings, caseRows, now,
                kindsListVersion, settings, 0);
    }

    /** As above; {@code routingRulesLeftOut} > 0 adds 'routing: skipped: migration' (task 0307); 0 adds nothing. */
    static RedactionRecord build(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                                 Instant deliveredAt, Delivered d, List<Finding> documentFindings,
                                 List<AuditRecordSummary> caseRows, Instant now, int routingRulesLeftOut) {
        return build(tenantId, packageId, exportCycle, destination, deliveredAt, d, documentFindings, caseRows, now,
                null, null, routingRulesLeftOut);
    }

    /** Both: the kinds list version (task 0317) and the routing rules left out (task 0307). */
    static RedactionRecord build(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                                 Instant deliveredAt, Delivered d, List<Finding> documentFindings,
                                 List<AuditRecordSummary> caseRows, Instant now, String kindsListVersion,
                                 int routingRulesLeftOut) {
        return build(tenantId, packageId, exportCycle, destination, deliveredAt, d, documentFindings, caseRows, now,
                kindsListVersion, null, routingRulesLeftOut);
    }

    /** All three: the kinds list version (0317), the settings in force (0322) and the routing rules left out (0307). */
    static RedactionRecord build(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                                 Instant deliveredAt, Delivered d, List<Finding> documentFindings,
                                 List<AuditRecordSummary> caseRows, Instant now, String kindsListVersion,
                                 Settings settings, int routingRulesLeftOut) {
        return build(tenantId, packageId, exportCycle, destination, deliveredAt, d, documentFindings, caseRows, now,
                kindsListVersion, settings, routingRulesLeftOut, null, null);
    }

    /**
     * As above; {@code engine} (task 0351), when the case has one, is written as {@code engine: {profile, <choice>: value}}
     * for every choice, in the page's order: the engine settings the case started with.
     * {@code documentType} (task 0362, leak playbook GAP 2b) is the document type the sender declared for the
     * case, already made safe ({@link #safeDocumentType}), written as {@code documentType}; null: no key.
     */
    static RedactionRecord build(TenantId tenantId, PackageId packageId, int exportCycle, String destination,
                                 Instant deliveredAt, Delivered d, List<Finding> documentFindings,
                                 List<AuditRecordSummary> caseRows, Instant now, String kindsListVersion,
                                 Settings settings, int routingRulesLeftOut,
                                 com.securedoc.platform.application.settings.engine.EngineProfile engine,
                                 String documentType) {
        String document = d.documentId().toString();
        Map<String, String> names = new HashMap<>();
        for (AuditRecordSummary r : caseRows) {
            if (r.actorId() != null && !SYSTEM.equals(r.actorId()) && r.actorDisplayName() != null
                    && !r.actorDisplayName().isBlank()) {
                names.put(r.actorId(), r.actorDisplayName());
            }
        }

        Json json = new Json();
        json.open();
        json.field("format", RedactionRecord.FORMAT_VERSION);
        json.field("case", packageId.toString());
        json.field("document", document);
        json.field("cycle", exportCycle);
        json.field("pages", d.pageCount());
        json.field("fileChecksum", d.checksum().value());
        json.field("fileChecksumAlgorithm", d.checksum().algorithm());
        json.field("fileSize", d.sizeBytes());
        json.field("destination", destination);
        json.field("deliveredAt", deliveredAt.toString());
        if (kindsListVersion != null) json.field("kindsListVersion", kindsListVersion);
        if (documentType != null) json.field("documentType", documentType);
        if (settings != null) {
            json.object("settings");
            json.array("kindsOn");
            settings.kindsOn().stream().sorted().forEach(json::value);
            json.close(']');
            json.array("presetsOn");
            settings.presetsOn().stream().sorted().forEach(json::value);
            json.close(']');
            json.close('}');
        }
        if (engine != null) {
            json.object("engine");
            json.field("profile", engine.id().toString());
            for (var choice : com.securedoc.platform.application.settings.engine.EngineChoice.values()) {
                json.field(choice.key(), engine.value(choice));
            }
            json.close('}');
        }
        if (routingRulesLeftOut > 0) {
            json.field("routing", "skipped: migration");
            json.field("routingRulesLeftOut", routingRulesLeftOut);
        }

        json.array("items");
        documentFindings.stream()
                .filter(f -> f.status() != FindingStatus.DETECTED)
                .sorted(Comparator.comparingInt((Finding f) -> f.location().pageNumber())
                        .thenComparing(f -> f.location().hasBoundingBox() ? f.location().boundingBox().top() : 0.0)
                        .thenComparing(f -> f.id().toString()))
                .forEach(f -> item(json, f, names));
        json.close(']');

        json.array("pagesFinished");
        for (AuditRecordSummary r : caseRows) {
            if (!"REVIEW_PAGE_FINISHED".equals(r.action()) || !document.equals(r.resourceId())) continue;
            Matcher page = PAGE.matcher(r.detail() == null ? "" : r.detail());
            json.open();
            json.field("page", page.find() ? Integer.parseInt(page.group(1)) : null);
            person(json, r.actorId(), names);
            json.field("at", r.occurredAt() == null ? null : r.occurredAt().toString());
            json.close('}');
        }
        json.close(']');

        json.array("checks");
        for (AuditRecordSummary r : caseRows) {
            if (!CHECKS.contains(r.action()) || !document.equals(r.resourceId())) continue;
            json.open();
            json.field("check", r.action());
            json.field("result", r.outcome());
            json.field("at", r.occurredAt() == null ? null : r.occurredAt().toString());
            json.object("facts");
            Matcher fact = FACT.matcher(r.detail() == null ? "" : r.detail());
            Map<String, String> facts = new LinkedHashMap<>();
            while (fact.find()) {
                if (FACT_KEYS.contains(fact.group(1))) facts.putIfAbsent(fact.group(1), fact.group(2));
            }
            facts.forEach(json::field);
            json.close('}');
            json.close('}');
        }
        json.close(']');
        json.close('}');

        String body = json.toString();
        return new RedactionRecord(UUID.randomUUID(), tenantId.value(), packageId.value(), d.documentId().value(),
                exportCycle, d.pageCount(), d.checksum().value(), d.checksum().algorithm(), d.sizeBytes(), destination,
                deliveredAt, RedactionRecord.FORMAT_VERSION, body, sha256(body), now);
    }

    /** Task 0318: the kind's name in the kinds list (its key when the list has none). */
    public static String kindName(Finding f) {
        return com.securedoc.platform.domain.kinds.KindsList.builtIn().kind(f.kind())
                .map(com.securedoc.platform.domain.kinds.KindsList.Kind::name).orElse(f.kind());
    }

    private static void item(Json json, Finding f, Map<String, String> names) {
        json.open();
        json.field("page", f.location().pageNumber());
        json.field("kind", f.kind());
        if (f.location().hasBoundingBox()) {
            FindingLocation.BoundingBox box = f.location().boundingBox();
            json.object("box");
            json.field("left", box.left());
            json.field("top", box.top());
            json.field("width", box.width());
            json.field("height", box.height());
            json.close('}');
        }
        json.field("outcome", outcome(f.status()));
        json.field("shown", f.status() == FindingStatus.DISMISSED ? null : f.redactionStyle().name());
        json.field("foundBy", f.origin().encodePaths());
        json.field("detector", f.detectorSource().detectorName());
        // Task 0318: the evidence record (names and numbers only) and its reason sentence, when recorded.
        if (f.evidence() != null) {
            json.field("evidence", f.evidence().encode());
            json.field("because", com.securedoc.platform.application.detection.kinds.EvidenceWords.because(kindName(f),
                    f.evidence()));
        }
        FindingPlacement p = f.placement();
        if (p != null) {
            json.field("reader", p.reader().name());
            json.field("method", p.method().name());
            json.field("placed", p.how().name());
            if (p.placedBy() != null) {
                json.field("placedBy", names.getOrDefault(p.placedBy().value().toString(), "PERSON"));
            }
        }
        FindingDecision decision = f.decision();
        if (decision == null) {
            json.field("decidedBy", "NOT_RECORDED");
        } else if (decision.automatic()) {
            json.field("decidedBy", "AUTOMATIC");
            json.field("rule", decision.rule());
            json.field("decidedAt", decision.decidedAt().toString());
        } else {
            json.field("decidedBy", "PERSON");
            json.field("person", names.getOrDefault(decision.decidedBy(), null));
            json.field("personId", decision.decidedBy());
            json.field("decidedAt", decision.decidedAt().toString());
            json.field("heldReason", decision.heldReason());
        }
        json.close('}');
    }

    private static void person(Json json, String actorId, Map<String, String> names) {
        json.field("person", actorId == null ? null : names.get(actorId));
        json.field("personId", actorId);
    }

    /** Hidden (covered), or looked at and left visible. */
    private static String outcome(FindingStatus status) {
        return switch (status) {
            case DISMISSED -> "NOT_HIDDEN";
            case OVERRIDDEN -> "REMOVED_BY_PERSON";
            default -> "HIDDEN";
        };
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** A small JSON writer: the application module has no JSON library, and the record's layout is fixed. */
    static final class Json {
        private final StringBuilder out = new StringBuilder();
        private final List<Boolean> first = new ArrayList<>();

        void open() {
            comma();
            out.append('{');
            first.add(true);
        }

        void array(String name) {
            key(name);
            out.append('[');
            first.add(true);
        }

        void object(String name) {
            key(name);
            out.append('{');
            first.add(true);
        }

        void close(char c) {
            out.append(c);
            first.remove(first.size() - 1);
        }

        void value(String value) {
            comma();
            string(value);
        }

        void field(String name, Object value) {
            key(name);
            if (value == null) out.append("null");
            else if (value instanceof Number || value instanceof Boolean) out.append(value);
            else string(value.toString());
        }

        private void key(String name) {
            comma();
            string(name);
            out.append(':');
        }

        private void comma() {
            if (first.isEmpty()) return;
            int top = first.size() - 1;
            if (!first.get(top)) out.append(',');
            first.set(top, false);
        }

        private void string(String s) {
            out.append('"');
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> out.append("\\\"");
                    case '\\' -> out.append("\\\\");
                    case '\n' -> out.append("\\n");
                    case '\r' -> out.append("\\r");
                    case '\t' -> out.append("\\t");
                    default -> {
                        if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                        else out.append(c);
                    }
                }
            }
            out.append('"');
        }

        @Override
        public String toString() {
            return out.toString();
        }
    }
}
