package com.securedoc.platform.application.casefields.check;

import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.casefields.CaseFieldSettings;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore.State;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.processing.service.CaseFieldGate;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.DocumentText;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Field;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Result;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Task 0107 (owner 2026-11-26): before export, every case field is looked for in the text LexaVault read from the case's
 * documents (no AI). Per case: one document with the value is enough. A look-alike, or a value no document contains, holds
 * the case in Review and blocks export until a person saves corrected values or keeps the entered ones. Checked once per
 * batch (task 0104): a new batch is checked again. Field keys and outcomes are kept; values only in memory.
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

    @Override
    public boolean mayGoOn(DocumentPackage pkg, CorrelationId correlationId) {
        Optional<BusinessRecordId> record = pkg.businessRecordId();
        if (record.isEmpty()) return true; // a case without case fields: nothing to compare
        TenantId tenantId = pkg.tenantId();
        int batch = batchNumber(tenantId, pkg.id());
        Optional<CaseFieldCheckStore.Stored> done = store.find(tenantId, pkg.id(), batch);
        if (done.isPresent()) return done.get().state() != State.HELD;

        Checked checked = check(tenantId, pkg.id(), record.get());
        if (checked.result().fields().stream().allMatch(f -> f.outcome() == Outcome.NOT_CHECKED)) {
            store.record(tenantId, pkg.id(), batch, State.CLEAR, outcomes(checked.result()), clock.instant());
            return true;
        }
        State state = checked.result().held() ? State.HELD : State.CLEAR;
        store.record(tenantId, pkg.id(), batch, state, outcomes(checked.result()), clock.instant());
        // A second gate run may have recorded first: its state stands.
        State stands = store.find(tenantId, pkg.id(), batch).map(CaseFieldCheckStore.Stored::state).orElse(state);
        String detail = "Case field check: batch=" + batch + " " + summary(checked.result());
        audit.recordSuccess(tenantId, SYSTEM_ACTOR,
                stands == State.HELD ? AuditAction.CASE_FIELD_CHECK_HELD : AuditAction.CASE_FIELD_CHECK_CLEAR,
                "DocumentPackage", pkg.id().toString(), correlationId, detail);
        log.info("CASE_FIELD_CHECK package={} batch={} state={} {}", pkg.id(), batch, stands, summary(checked.result()));
        return stands != State.HELD;
    }

    /** The case's newest check is waiting for a person. */
    public boolean held(TenantId tenantId, PackageId packageId) {
        return store.latest(tenantId, packageId).map(s -> s.state() == State.HELD).orElse(false);
    }

    /** The field check as the Review screen shows it: read again from the documents, in memory, when it opens. */
    public record View(String state, int batchNumber, List<FieldView> fields, List<DocumentView> documents) {
        @Override
        public String toString() {
            return "View[" + state + ", batch " + batchNumber + ", " + fields.size() + " field(s)]";
        }
    }

    /**
     * One field. {@code entered} and {@code found} are null for a sensitive field the viewer may not see
     * ({@code hidden}); {@code found} is the look-alike as printed, else null.
     */
    public record FieldView(String key, String label, String type, boolean required, boolean primary, boolean sensitive,
                            boolean hidden, boolean notPrinted, boolean correctable, String outcome, String entered,
                            String found, int documentsWithValue, int documentsRead, List<PlaceView> places) {
        @Override
        public String toString() {
            return "FieldView[" + key + ", " + outcome + "]";
        }
    }

    public record PlaceView(String documentId, int page) { }

    public record DocumentView(String documentId, String fileName, int pageCount) { }

    public Optional<View> view(TenantId tenantId, PackageId packageId, BusinessRecordId record, boolean seesSensitive) {
        Optional<CaseFieldCheckStore.Stored> stored = store.latest(tenantId, packageId);
        if (stored.isEmpty()) return Optional.empty();
        Checked checked = check(tenantId, packageId, record);
        Map<String, CaseFieldTextCheck.FieldResult> byKey = new LinkedHashMap<>();
        checked.result().fields().forEach(f -> byKey.put(f.key(), f));
        List<FieldView> shown = new ArrayList<>();
        for (int i = 0; i < checked.entered().size(); i++) {
            CaseFieldService.Entered e = checked.entered().get(i);
            if (e.values().isEmpty()) continue;
            CaseFieldTextCheck.FieldResult r = byKey.get(e.key());
            var spec = e.definition().spec();
            boolean hidden = e.sensitive() && !seesSensitive;
            boolean notPrinted = checked.fields().get(i).kind() == Kind.NOT_CHECKED;
            boolean correctable = spec.type() != com.documentplatform.fields.FieldType.ADDRESS
                    && spec.type() != com.documentplatform.fields.FieldType.DROPDOWN && !spec.multiValue();
            shown.add(new FieldView(e.key(), spec.label(), spec.type().name(), spec.required(), spec.primary(),
                    e.sensitive(), hidden, notPrinted, correctable, r.outcome().name(),
                    hidden ? null : String.join("; ", e.values()), hidden ? null : r.foundText(),
                    r.documentsWithValue(), r.documentsRead(),
                    r.places().stream().map(p -> new PlaceView(p.documentId().toString(), p.page())).toList()));
        }
        List<DocumentView> docs = checked.documents().stream()
                .map(d -> new DocumentView(d.id().value().toString(), d.fileName().value(), d.pageCount())).toList();
        return Optional.of(new View(stored.get().state().name(), stored.get().batchNumber(), shown, docs));
    }

    int batchNumber(TenantId tenantId, PackageId packageId) {
        return batches.latestBatch(tenantId, packageId).map(CaseBatchStore.BatchState::number).orElse(0);
    }

    /** The entered values against the documents, in memory (the gate, and the Review screen when it opens). */
    Checked check(TenantId tenantId, PackageId packageId, BusinessRecordId record) {
        List<CaseFieldService.Entered> entered = fields.forCheck(record, tenantId);
        List<Field> checked = new ArrayList<>();
        for (CaseFieldService.Entered e : entered) {
            Kind kind = CaseFieldCheckKinds.kind(e.definition().spec(), settings.notPrinted(tenantId, e.definition()),
                    e.values());
            checked.add(new Field(e.key(), kind, CaseFieldCheckKinds.comparable(e.definition().spec(), e.values())));
        }
        List<Document> read = documents.findByPackageIdAndTenantId(packageId, tenantId).stream()
                .filter(d -> d.status() != DocumentStatus.FAILED)
                .toList();
        List<DocumentText> pages = read.stream().map(texts::read).toList();
        Result result = CaseFieldTextCheck.check(checked, pages);
        return new Checked(entered, checked, read, result);
    }

    record Checked(List<CaseFieldService.Entered> entered, List<Field> fields, List<Document> documents, Result result) {
        @Override
        public String toString() {
            return "Checked[" + fields.size() + " field(s), " + documents.size() + " document(s)]";
        }
    }

    static Map<String, Outcome> outcomes(Result result) {
        Map<String, Outcome> out = new LinkedHashMap<>();
        result.fields().forEach(f -> out.put(f.key(), f.outcome()));
        return out;
    }

    /** Keys and outcomes only: "contract_number=LOOKS_ALIKE member_number=MATCHES". */
    static String summary(Result result) {
        return result.fields().stream().map(f -> f.key() + "=" + f.outcome()).collect(Collectors.joining(" "));
    }
}
