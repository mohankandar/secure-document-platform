package com.securedoc.platform.application.casefields.check;

import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldValidator;
import com.documentplatform.fields.FieldValue;
import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.casefields.CaseFieldSettings;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore.State;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.processing.service.CaseFieldGate;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentPages;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Field;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Result;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Source;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.DocumentText;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.PageRoute;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Task 0107 (owner 2026-11-26): before export, every case field is looked for in the text LexaVault read from the case's
 * documents (no AI). Checked once per batch (task 0104): a new batch is checked again. Field keys and outcomes are kept;
 * values only in memory.
 * <p>Task 0156 (owner 30 Nov, D19 and D20): each document gets a result per field ({@link CaseFieldDocumentCheck}), from
 * the PDF's own text or OCR as each page was read (page routes; a page with no route counts as OCR). The case is held
 * only when a document shows another value in the field's own place, or a scan one character off is not confirmed.
 * Each document's result is stored (case_field_check_documents); the outcome per field stays in case_field_checks.
 */
public final class CaseFieldCheckService implements CaseFieldGate {
    private static final Logger log = LoggerFactory.getLogger(CaseFieldCheckService.class);
    static final ActorId SYSTEM_ACTOR = ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));

    private final CaseFieldService fields;
    private final CaseFieldSettings settings;
    private final DocumentRepository documents;
    private final CaseDocumentTexts texts;
    private final CaseBatchStore batches;
    private final CaseFieldCheckStore store;
    private final AuditService audit;
    private final Clock clock;
    private PageRouteRepository pageRoutes;

    public CaseFieldCheckService(CaseFieldService fields, CaseFieldSettings settings, DocumentRepository documents,
                                 CaseDocumentTexts texts, CaseBatchStore batches, CaseFieldCheckStore store,
                                 AuditService audit, Clock clock) {
        this.fields = Objects.requireNonNull(fields);
        this.settings = Objects.requireNonNull(settings);
        this.documents = Objects.requireNonNull(documents);
        this.texts = Objects.requireNonNull(texts);
        this.batches = Objects.requireNonNull(batches);
        this.store = Objects.requireNonNull(store);
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Task 0268 part 6: the owner's name rules ({@code securedoc.casefields.name-comparison}). Off: a name is looked for
     * anywhere on a page, as before.
     */
    private boolean nameComparison;

    public CaseFieldCheckService withNameComparison(boolean on) {
        this.nameComparison = on;
        return this;
    }

    /** Task 0156: how each page was read (typed text or OCR). Without it every page counts as OCR (fail closed). */
    public CaseFieldCheckService withPageRoutes(PageRouteRepository pageRoutes) {
        this.pageRoutes = Objects.requireNonNull(pageRoutes);
        return this;
    }

    @Override
    public boolean mayGoOn(DocumentPackage pkg, CorrelationId correlationId) {
        Optional<BusinessRecordId> record = pkg.businessRecordId();
        if (record.isEmpty()) return true; // a case without case fields: nothing to compare
        TenantId tenantId = pkg.tenantId();
        int batch = batchNumber(tenantId, pkg.id());
        Optional<CaseFieldCheckStore.Stored> done = store.find(tenantId, pkg.id(), batch);
        if (done.isPresent()) {
            if (done.get().state() == State.HELD) return false;
            if (missing(tenantId, fields.forCheck(record.get(), tenantId)).isEmpty()) return true;
            // Task 0268 (design chat 20:47, answer 3): a field newly required at export has no value: the case is held
            // again at its next export, never exported without it. The earlier decision stays in the audit trail.
            Checked again = check(tenantId, pkg.id(), record.get());
            if (store.holdAgain(tenantId, pkg.id(), batch, outcomes(again.result()), clock.instant())) {
                audit.recordSuccess(tenantId, SYSTEM_ACTOR, AuditAction.CASE_FIELD_CHECK_HELD, "DocumentPackage",
                        pkg.id().toString(), correlationId, "Case field check: batch=" + batch + " held again "
                                + summary(again.result()));
                log.info("CASE_FIELD_CHECK_HELD_AGAIN package={} batch={} {}", pkg.id(), batch, summary(again.result()));
            }
            return false;
        }

        Checked checked = check(tenantId, pkg.id(), record.get());
        State state = checked.result().held() ? State.HELD : State.CLEAR;
        store.record(tenantId, pkg.id(), batch, state, outcomes(checked.result()), clock.instant());
        // A second gate run may have recorded first: its state and its documents' results stand.
        store.recordDocuments(tenantId, pkg.id(), batch, checked.result().documents());
        State stands = store.find(tenantId, pkg.id(), batch).map(CaseFieldCheckStore.Stored::state).orElse(state);
        if (checked.result().fields().stream().allMatch(f -> f.outcome() == Outcome.NOT_CHECKED)) {
            return true;
        }
        String detail = "Case field check: batch=" + batch + " " + summary(checked.result());
        audit.recordSuccess(tenantId, SYSTEM_ACTOR,
                stands == State.HELD ? AuditAction.CASE_FIELD_CHECK_HELD : AuditAction.CASE_FIELD_CHECK_CLEAR,
                "DocumentPackage", pkg.id().toString(), correlationId, detail);
        log.info("CASE_FIELD_CHECK package={} batch={} state={} {} documents={}", pkg.id(), batch, stands,
                summary(checked.result()), documentSummary(checked.result()));
        return stands != State.HELD;
    }

    /** The case's newest check is waiting for a person. */
    public boolean held(TenantId tenantId, PackageId packageId) {
        return store.latest(tenantId, packageId).map(s -> s.state() == State.HELD).orElse(false);
    }

    /** Task 0152/0156: the reason codes of the case's newest held check, for the CASE_FINISHED line ("DIFFERENT"). */
    @Override
    public List<String> heldReasons(TenantId tenantId, PackageId packageId) {
        return store.latest(tenantId, packageId).filter(s -> s.state() == State.HELD)
                .map(s -> s.outcomes().values().stream().filter(Outcome::holds).map(Outcome::name).distinct().sorted()
                        .toList())
                .orElse(List.of());
    }

    /** The field check as the Review screen shows it: read again from the documents, in memory, when it opens. */
    public record View(String state, int batchNumber, List<FieldView> fields, List<DocumentView> documents) {
        @Override
        public String toString() {
            return "View[" + state + ", batch " + batchNumber + ", " + fields.size() + " field(s)]";
        }
    }

    /**
     * One field. {@code entered}, {@code found} and the values' texts are null for a sensitive field the viewer may not
     * see ({@code hidden}); {@code found} is the first value read in the field's own place that differs, else null.
     * Task 0156: {@code results} is each document's result, {@code values} each value the documents show with how many
     * documents agree (the entered one first).
     */
    public record FieldView(String key, String label, String type, boolean required, boolean primary, boolean sensitive,
                            boolean hidden, boolean notPrinted, boolean correctable, String outcome, String entered,
                            String found, int documentsWithValue, int documentsRead, List<PlaceView> places,
                            List<DocumentResultView> results, List<ValueView> values) {
        @Override
        public String toString() {
            return "FieldView[" + key + ", " + outcome + "]";
        }
    }

    public record PlaceView(String documentId, int page) { }

    public record DocumentView(String documentId, String fileName, int pageCount) { }

    /** Task 0156: one document's result for a field: MATCHES, CLOSE, ... 0269a: read1/read2 as Python/standard read it. */
    public record DocumentResultView(String documentId, String result, String source, Integer page, String found, String read1, String read2) {
        @Override
        public String toString() {
            return "DocumentResultView[" + documentId + ", " + result + "]";
        }
    }

    /**
     * Task 0156 (D20): a value the documents show for a field. {@code cleaned} is the value in the field's own format
     * (null when it fails the field's rules); {@code offered} is whether "Use this value" may fill it in: it is not the
     * entered one, it passes the field's rules, and a typed document shows it, or (0264) both readers read it the same
     * on the scans ({@code readersAgree}, null unless only scans show it). {@code firstDocumentId} and {@code firstPage} name where it is printed, typed text first, for the reason.
     */
    public record ValueView(String value, String cleaned, boolean entered, int documents, int typed, int scanned,
                            boolean offered, String firstDocumentId, Integer firstPage, Boolean readersAgree) { // 0264
        @Override
        public String toString() {
            return "ValueView[" + (entered ? "entered" : "found") + ", " + documents + " document(s), offered=" + offered + "]";
        }
    }

    public Optional<View> view(TenantId tenantId, PackageId packageId, BusinessRecordId record, boolean seesSensitive) {
        Optional<CaseFieldCheckStore.Stored> stored = store.latest(tenantId, packageId);
        if (stored.isEmpty()) return Optional.empty();
        Checked checked = check(tenantId, packageId, record);
        Map<String, CaseFieldDocumentCheck.FieldOutcome> byKey = new LinkedHashMap<>();
        checked.result().fields().forEach(f -> byKey.put(f.key(), f));
        List<FieldView> shown = new ArrayList<>();
        for (int i = 0; i < checked.entered().size(); i++) {
            CaseFieldService.Entered e = checked.entered().get(i);
            CaseFieldDocumentCheck.FieldOutcome r = byKey.get(e.key());
            boolean missing = r != null && r.outcome() == Outcome.MISSING;
            if (e.values().isEmpty() && !missing) continue;
            FieldSpec spec = e.definition().spec();
            Field field = checked.fields().get(i);
            // Task 0268: a missing field has no stored value to say it is sensitive: its rules say so.
            boolean sensitive = e.sensitive() || (missing && spec.sensitive());
            boolean hidden = sensitive && !seesSensitive;
            boolean notPrinted = field.kind() == Kind.NOT_CHECKED;
            boolean correctable = CaseFieldCheckKinds.enterableInReview(spec);
            List<DocumentResult> results = r.documents();
            List<PlaceView> places = results.stream()
                    .filter(d -> d.result() == Result.DIFFERENT || d.result() == Result.CLOSE)
                    .map(d -> new PlaceView(d.documentId().toString(), d.page())).distinct().toList();
            String found = results.stream().filter(d -> d.found() != null && d.result() == Result.DIFFERENT)
                    .map(DocumentResult::found).findFirst()
                    .orElse(results.stream().map(DocumentResult::found).filter(Objects::nonNull).findFirst().orElse(null));
            int with = (int) results.stream().filter(d -> d.result() == Result.MATCHES).count();
            shown.add(new FieldView(e.key(), spec.label(), spec.type().name(), spec.required(), spec.primary(),
                    sensitive, hidden, notPrinted, correctable, r.outcome().name(),
                    hidden ? null : String.join("; ", e.values()), hidden ? null : found, with, checked.documents().size(),
                    places,
                    results.stream().map(d -> new DocumentResultView(d.documentId().toString(), d.result().name(),
                            d.source() == null ? null : d.source().name(), d.page(), hidden ? null : d.found(), hidden ? null : read(checked, field, d, 0), hidden ? null : read(checked, field, d, 1))).toList(),
                    hidden ? List.of() : missing ? found(spec, field.kind(), results, correctable, agree(checked))
                            : values(spec, field.kind(), e.values(), results, correctable, agree(checked))));
        }
        List<DocumentView> docs = checked.documents().stream()
                .map(d -> new DocumentView(d.id().value().toString(), d.fileName().value(), d.pageCount())).toList();
        return Optional.of(new View(stored.get().state().name(), stored.get().batchNumber(), shown, docs));
    }

    /**
     * Task 0156 (D20): the values the documents show for one field, the entered one first, each with how many documents
     * show it and where it was read; a found value is cleaned to the field's format and offered only when it passes the
     * field's rules and a typed document shows it, or (0264) both readers read it alike on the scans ({@link #readersAgree}).
     */
    static List<ValueView> values(FieldSpec spec, Kind kind, List<String> entered, List<DocumentResult> results,
                                  boolean correctable, java.util.function.Predicate<DocumentResult> readersAgree) {
        List<ValueView> out = new ArrayList<>();
        List<DocumentResult> matching = results.stream().filter(d -> d.result() == Result.MATCHES).toList();
        String enteredValue = String.join("; ", entered);
        out.add(new ValueView(enteredValue, enteredValue, true, matching.size(),
                (int) matching.stream().filter(d -> d.source() == Source.TYPED).count(),
                (int) matching.stream().filter(d -> d.source() == Source.OCR).count(), false,
                first(matching).map(d -> d.documentId().toString()).orElse(null), first(matching).map(DocumentResult::page)
                .orElse(null), null));
        Map<String, List<DocumentResult>> byValue = new LinkedHashMap<>();
        for (DocumentResult d : results) {
            if (d.found() == null || (d.result() != Result.DIFFERENT && d.result() != Result.CLOSE)) continue;
            byValue.computeIfAbsent(cleaned(kind, d.found()), k -> new ArrayList<>()).add(d);
        }
        for (Map.Entry<String, List<DocumentResult>> v : byValue.entrySet()) {
            List<DocumentResult> showing = v.getValue();
            String cleaned = v.getKey();
            boolean valid = !cleaned.isEmpty() && FieldValidator.check(spec, FieldValue.text(cleaned)).ok();
            int typed = (int) showing.stream().filter(d -> d.source() == Source.TYPED).count();
            Boolean agree = readersAgree(correctable && valid && notEntered(kind, entered, cleaned), typed, showing, readersAgree);
            boolean offered = correctable && valid && notEntered(kind, entered, cleaned) && (typed > 0 || Boolean.TRUE.equals(agree));
            DocumentResult where = first(showing).orElseThrow();
            out.add(new ValueView(showing.getFirst().found(), valid ? cleaned : null, false, showing.size(), typed,
                    showing.size() - typed, offered, where.documentId().toString(), where.page(), agree));
        }
        return out;
    }

    /**
     * Task 0268: a missing field's values found in the documents' own place, without an entered one; each is offered by
     * the same rules as a correction (passes the field's rules, a typed document shows it).
     */
    static List<ValueView> found(FieldSpec spec, Kind kind, List<DocumentResult> results, boolean correctable) {
        return found(spec, kind, results, correctable, d -> false);
    }

    /** As above; a value only scans show is offered only when both readers read it alike (task 0264, merge of round 10). */
    static List<ValueView> found(FieldSpec spec, Kind kind, List<DocumentResult> results, boolean correctable,
                                 java.util.function.Predicate<DocumentResult> readersAgree) {
        List<ValueView> all = values(spec, kind, List.of(), results, correctable, readersAgree);
        return all.subList(1, all.size());
    }

    private static Optional<DocumentResult> first(List<DocumentResult> showing) {
        return showing.stream().filter(d -> d.source() == Source.TYPED).findFirst()
                .or(() -> showing.stream().findFirst());
    }

    /**
     * Task 0156 (D20, owner 13:07): a value as the field holds it. A number drops spaces, dashes, dots and slashes
     * ("6100-5022-3890", "148936221 30" become digits only); an id keeps its letters and digits and drops separators.
     * Nothing else is changed: a letter in a number stays, and the field's rules then refuse it.
     */
    static String cleaned(Kind kind, String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        return switch (kind) {
            case DIGITS, IDENTIFIER -> trimmed.replaceAll("[\\s\\-./]", "");
            default -> trimmed;
        };
    }

    /**
     * Task 0311: whether a person decided the case's field check for its latest batch (kept or corrected): a Review
     * stop of its own, counted as system review in the case's REVIEW_DECIDED footprint row.
     */
    public boolean decidedByPerson(TenantId tenantId, PackageId packageId) {
        return store.find(tenantId, packageId, batchNumber(tenantId, packageId))
                .map(s -> s.state() == State.KEPT || s.state() == State.CORRECTED).orElse(false);
    }

    int batchNumber(TenantId tenantId, PackageId packageId) {
        return batches.latestBatch(tenantId, packageId).map(CaseBatchStore.BatchState::number).orElse(0);
    }

    /** The entered values against the documents, in memory (the gate, and the Review screen when it opens). */
    Checked check(TenantId tenantId, PackageId packageId, BusinessRecordId record) {
        List<CaseFieldService.Entered> entered = fields.forCheck(record, tenantId);
        List<Field> checked = new ArrayList<>();
        for (CaseFieldService.Entered e : entered) {
            FieldSpec spec = e.definition().spec();
            Kind kind = CaseFieldCheckKinds.kind(spec, settings.notPrinted(tenantId, e.definition()), e.values());
            if (nameComparison) kind = CaseFieldCheckKinds.withNames(kind, spec);
            checked.add(new Field(e.key(), spec.label(), kind, CaseFieldCheckKinds.comparable(spec, e.values()),
                    spec.primary()));
        }
        List<Document> read = documents.findByPackageIdAndTenantId(packageId, tenantId).stream()
                .filter(d -> d.status() != DocumentStatus.FAILED)
                .toList();
        List<DocumentPages> pages = read.stream().map(this::pages).toList();
        Either either = eitherReader(checked, read, pages); CaseFieldDocumentCheck.Checked result = either.result(); // 0269a
        Set<String> missing = missing(tenantId, entered);
        if (!missing.isEmpty()) {
            // Task 0268: a field required at export with no value is looked for in its own place and always held.
            List<CaseFieldDocumentCheck.FieldOutcome> merged = new ArrayList<>();
            for (int i = 0; i < entered.size(); i++) {
                String key = entered.get(i).key();
                if (missing.contains(key)) {
                    merged.add(CaseFieldDocumentCheck.lookFor(checked.get(i), checked,
                            expected(entered.get(i).definition().spec()), pages));
                } else {
                    result.fields().stream().filter(f -> f.key().equals(key)).findFirst().ifPresent(merged::add);
                }
            }
            result = new CaseFieldDocumentCheck.Checked(merged);
        }
        return new Checked(entered, checked, read, result, either.other());
    }

    /** Task 0268: the keys of fields required at export that the case has no value for. */
    Set<String> missing(TenantId tenantId, List<CaseFieldService.Entered> entered) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (CaseFieldService.Entered e : entered) {
            if (e.values().isEmpty() && settings.requiredAtExport(tenantId, e.definition())) out.add(e.key());
        }
        return out;
    }

    /** The length a missing value must have, from the field's rules; -1 when they set none. */
    private static int expected(FieldSpec spec) {
        Integer exact = spec.exactLength();
        return exact == null ? -1 : exact;
    }

    /** A document's pages with how each was read: OCR when its route says so, or when it has no route (fail closed). */
    private DocumentPages pages(Document document) {
        DocumentText text = texts.read(document);
        Set<Integer> typed = Set.of();
        if (pageRoutes != null) {
            try {
                typed = pageRoutes.findByDocument(document.tenantId(), document.id()).stream()
                        .filter(r -> r.ocrConfidence() == null).map(PageRoute::page).collect(Collectors.toSet());
            } catch (RuntimeException unread) {
                log.info("CASE_FIELD_CHECK_ROUTES_UNREAD document={} error={}", document.id(), unread.getClass().getSimpleName());
            }
        }
        List<CaseFieldDocumentCheck.Page> out = new ArrayList<>();
        for (int p = 0; p < text.pages().size(); p++) {
            out.add(new CaseFieldDocumentCheck.Page(text.pages().get(p), !typed.contains(p + 1)));
        }
        return new DocumentPages(text.documentId(), out);
    }

    record Checked(List<CaseFieldService.Entered> entered, List<Field> fields, List<Document> documents,
                   CaseFieldDocumentCheck.Checked result, Map<java.util.UUID, List<DocumentPages>> other) {
        @Override
        public String toString() {
            return "Checked[" + fields.size() + " field(s), " + documents.size() + " document(s)]";
        }
    }

    static Map<String, Outcome> outcomes(CaseFieldDocumentCheck.Checked result) {
        Map<String, Outcome> out = new LinkedHashMap<>();
        result.fields().forEach(f -> out.put(f.key(), f.outcome()));
        return out;
    }

    /** Keys and outcomes only: "contract_number=DIFFERENT member_number=MATCHES". */
    static String summary(CaseFieldDocumentCheck.Checked result) {
        return result.fields().stream().map(f -> f.key() + "=" + f.outcome()).collect(Collectors.joining(" "));
    }

    /** Counts per result, no ids or values: "MATCHES:3,CLOSE:1,NOT_PRINTED:2". */
    static String documentSummary(CaseFieldDocumentCheck.Checked result) {
        Map<Result, Long> counts = new LinkedHashMap<>();
        for (Result r : Result.values()) {
            long n = result.documents().stream().filter(d -> d.result() == r).count();
            if (n > 0) counts.put(r, n);
        }
        return counts.isEmpty() ? "none" : counts.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue())
                .collect(Collectors.joining(","));
    }
    // ---- Task 0264 (owner 6 Dec 18:06, F-c; design chat 18:42) ----------------------------------------------------------

    /** The scan places of a found value asked of both readers, at most. */
    static final int READERS_PLACES = 3;
    private CaseFieldReadersAgree readersAgree;

    /** Both readers asked for a value only scans show. Without it no such value agrees (fail closed). */
    public CaseFieldCheckService withReadersAgree(CaseFieldReadersAgree readersAgree) {
        this.readersAgree = Objects.requireNonNull(readersAgree);
        return this;
    }

    /** As {@link #values(FieldSpec, Kind, List, List, boolean, java.util.function.Predicate)}, with no reader agreeing. */
    static List<ValueView> values(FieldSpec spec, Kind kind, List<String> entered, List<DocumentResult> results,
                                  boolean correctable) {
        return values(spec, kind, entered, results, correctable, d -> false);
    }

    /** One scan place of a found value: both readers read it there (the case's documents, read again). */
    private java.util.function.Predicate<DocumentResult> agree(Checked checked) {
        Map<java.util.UUID, Document> byId = new LinkedHashMap<>();
        checked.documents().forEach(d -> byId.put(d.id().value(), d));
        return d -> readersAgree != null && readersAgree.agree(byId.get(d.documentId()), d.page(), d.found());
    }

    /**
     * {@link ValueView#readersAgree()}: null for a value a typed document shows; else true only when it could be offered
     * and both readers read exactly its characters at each of its first {@link #READERS_PLACES} scan places. Such a value
     * is then offered as a typed one is.
     */
    static Boolean readersAgree(boolean offerable, int typed, List<DocumentResult> showing,
                                java.util.function.Predicate<DocumentResult> readersAgree) {
        if (typed > 0) return null;
        return offerable && showing.stream().limit(READERS_PLACES).allMatch(readersAgree);
    }

    private static boolean notEntered(Kind kind, List<String> entered, String cleaned) {
        return entered.stream().noneMatch(e -> cleaned(kind, e).equals(cleaned));
    }

    // ---- Task 0269a (owner 6 Dec 22:30; design chat 22:36) ---------------------------------------------------------------

    /** A scan document read again for the either-reader rule: at most this many of its scan pages, else only its results' pages. */
    static final int OTHER_PAGES = 6;
    private CaseFieldPageReadings pageReadings;

    /**
     * Task 0269a (internal switch {@code securedoc.casefields.either-reader}, on by default): a scan document whose result
     * for a field is Close or Different is read again with the Python and the standard reading; if either reads the case
     * value exactly, the document Matches ({@link CaseFieldDocumentCheck#eitherReader}). Without it (switch off): as before.
     */
    public CaseFieldCheckService withEitherReader(CaseFieldPageReadings pageReadings) {
        this.pageReadings = Objects.requireNonNull(pageReadings);
        return this;
    }

    /** The check's result, and the documents as each other reader read them (Python first, then standard), by id. */
    record Either(CaseFieldDocumentCheck.Checked result, Map<java.util.UUID, List<DocumentPages>> other) { }

    private Either eitherReader(List<Field> fields, List<Document> documents, List<DocumentPages> pages) {
        CaseFieldDocumentCheck.Checked first = CaseFieldDocumentCheck.check(fields, pages);
        if (pageReadings == null) return new Either(first, Map.of());
        Map<java.util.UUID, List<DocumentPages>> other = new LinkedHashMap<>();
        for (int i = 0; i < documents.size() && i < pages.size(); i++) {
            Document document = documents.get(i);
            DocumentPages read = pages.get(i);
            Set<Integer> held = first.documents().stream()
                    .filter(r -> r.documentId().equals(read.documentId()) && r.source() == Source.OCR && r.page() != null
                            && (r.result() == Result.CLOSE || r.result() == Result.DIFFERENT))
                    .map(DocumentResult::page).collect(Collectors.toSet());
            if (held.isEmpty()) continue;
            // A match counts anywhere in the document: every scan page, unless there are many (then the results' pages).
            Set<Integer> scans = new java.util.TreeSet<>();
            for (int p = 0; p < read.pages().size(); p++) if (read.pages().get(p).ocr()) scans.add(p + 1);
            Set<Integer> again = scans.size() <= OTHER_PAGES ? scans : held;
            List<DocumentPages> readings = new ArrayList<>();
            for (com.securedoc.platform.application.reading.ReadingEngine engine : List.of(
                    com.securedoc.platform.application.reading.ReadingEngine.PYTHON,
                    com.securedoc.platform.application.reading.ReadingEngine.STANDARD)) {
                List<CaseFieldDocumentCheck.Page> out = new ArrayList<>();
                for (int p = 1; p <= read.pages().size(); p++) {
                    String text = again.contains(p)
                            ? pageReadings.read(document, p, engine).map(t -> t.text()).orElse("") : "";
                    out.add(new CaseFieldDocumentCheck.Page(text, true));
                }
                readings.add(new DocumentPages(read.documentId(), out));
            }
            other.put(read.documentId(), readings);
        }
        if (other.isEmpty()) return new Either(first, other);
        CaseFieldDocumentCheck.Checked second = CaseFieldDocumentCheck.check(fields, pages, other);
        long matched = second.documents().stream().filter(r -> r.result() == Result.MATCHES).count()
                - first.documents().stream().filter(r -> r.result() == Result.MATCHES).count();
        log.info("CASE_FIELD_CHECK_EITHER_READER documents={} nowMatching={}", other.size(), matched);
        return new Either(second, other);
    }

    /**
     * Task 0269a: what reader {@code which} (0 Python, 1 standard) read for one held document result: the value in the
     * field's place (Close or Different), the case value when it Matches, else null. Null when the document was not read
     * again, or its result Matches (then nothing waits for a person).
     */
    private static String read(Checked checked, Field field, DocumentResult d, int which) {
        List<DocumentPages> readings = checked.other().get(d.documentId());
        if (readings == null || readings.size() <= which || d.result() == Result.MATCHES) return null;
        DocumentResult r = CaseFieldDocumentCheck.readOne(field, checked.fields(), readings.get(which));
        return switch (r.result()) {
            case MATCHES -> String.join("; ", field.values());
            case CLOSE, DIFFERENT -> r.found();
            default -> null;
        };
    }
}
