package com.securedoc.platform.application.casefields.check;

import com.documentplatform.fields.FieldDefinition;
import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.casefields.CaseFieldSnapshot;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.batch.CaseBatchIntake;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore.State;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.review.service.ReviewTextSanitizer;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Task 0107 (owner 2026-11-26 21:44): a person decides a held case-field check. Two choices only: <b>Save</b> (corrected
 * values) or <b>Keep as entered</b>; a reason is required for either and both go to the audit trail. Either way the case
 * then moves on to its next step (approval or export). Never a correction made by LexaVault itself.
 * <p>A corrected value that names another contract re-checks task 0104's case matching: when that contract has another
 * open case, the person is shown that case first, and on confirming, this case's documents join it as its next batch and
 * this case is cancelled (its stored files erased; the documents live on in the other case).
 */
public final class CaseFieldCheckDecisions {
    private static final Logger log = LoggerFactory.getLogger(CaseFieldCheckDecisions.class);

    public enum Choice { SAVE, KEEP }

    public enum Kind {
        /** Decided; the case goes on (or waits for its open findings). */
        DECIDED,
        /** The corrected values belong to another open case: shown to the person, nothing changed. */
        MOVE_NEEDED,
        /** Confirmed: the documents joined the other case, this one is cancelled. */
        MOVED
    }

    /** @param otherCase the other open case (MOVE_NEEDED, MOVED), else null */
    public record Outcome(Kind kind, PackageId otherCase, boolean resumed) { }

    private final CaseFieldCheckService checks;
    private final CaseFieldCheckStore store;
    private final CaseFieldService fields;
    private final CaseBatchStore batchStore;
    private final CaseBatchIntake batches;
    private final PackageRepository packages;
    private final FindingRepository findings;
    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final ErasurePort erasure;
    private final PackageProcessingDispatcher dispatcher;
    private final AuditService audit;
    private final Clock clock;

    public CaseFieldCheckDecisions(CaseFieldCheckService checks, CaseFieldCheckStore store, CaseFieldService fields,
                                   CaseBatchStore batchStore, CaseBatchIntake batches, PackageRepository packages,
                                   FindingRepository findings, ArtifactRepository artifacts, StoragePort storage,
                                   ErasurePort erasure, PackageProcessingDispatcher dispatcher, AuditService audit,
                                   Clock clock) {
        this.checks = Objects.requireNonNull(checks);
        this.store = Objects.requireNonNull(store);
        this.fields = Objects.requireNonNull(fields);
        this.batchStore = Objects.requireNonNull(batchStore);
        this.batches = Objects.requireNonNull(batches);
        this.packages = Objects.requireNonNull(packages);
        this.findings = Objects.requireNonNull(findings);
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.erasure = Objects.requireNonNull(erasure);
        this.dispatcher = Objects.requireNonNull(dispatcher);
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * @param corrected   for SAVE: the corrected values by field key (only the changed ones are needed); ignored for KEEP
     * @param confirmMove true when the person confirmed moving the documents to the other open case shown before
     */
    public Outcome decide(AuthenticatedPrincipal principal, PackageId packageId, Choice choice,
                          Map<String, String> corrected, String reason, boolean confirmMove, CorrelationId correlationId) {
        TenantId tenant = principal.tenantId();
        if (reason == null || reason.isBlank()) {
            throw new ValidationException(LvErrorCode.REV_002, "A reason is required for either choice");
        }
        String why = ReviewTextSanitizer.sanitizeReason(reason);
        DocumentPackage pkg = packages.findByIdAndTenantId(packageId, tenant)
                .orElseThrow(() -> new ValidationException(LvErrorCode.REV_002, "Case not found"));
        if (pkg.status() != PackageStatus.PENDING_REVIEW && pkg.status() != PackageStatus.IN_REVIEW) {
            throw new ValidationException(LvErrorCode.REV_002, "The case is not waiting in Review");
        }
        int batch = checks.batchNumber(tenant, packageId);
        if (store.find(tenant, packageId, batch).map(s -> s.state() != State.HELD).orElse(true)) {
            throw new ValidationException(LvErrorCode.REV_002, "The case-field check of this case is not waiting for a person");
        }
        BusinessRecordId record = pkg.businessRecordId()
                .orElseThrow(() -> new ValidationException(LvErrorCode.REV_002, "The case has no case fields"));

        // Task 0268 (owner 20:57): a field required at export with no value is filled by the printed value or entered by
        // the reviewer; it is never kept empty. Reject stays the reviewer's own choice.
        Set<String> missing = checks.missing(tenant, fields.forCheck(record, tenant));
        if (!missing.isEmpty()) {
            Set<String> left = new java.util.LinkedHashSet<>(missing);
            if (choice == Choice.SAVE && corrected != null) {
                corrected.forEach((key, value) -> { if (value != null && !value.isBlank()) left.remove(key); });
            }
            if (!left.isEmpty()) {
                throw new ValidationException(LvErrorCode.REV_002, labels(tenant, left) + (left.size() == 1 ? " is" : " are")
                        + " needed before export: use the printed value, enter it from the documents, or reject the case");
            }
        }

        Set<String> changedKeys = Set.of();
        Set<String> enteredKeys = Set.of();
        if (choice == Choice.SAVE) {
            Correction correction = correction(tenant, record, corrected);
            changedKeys = correction.changed().keySet();
            enteredKeys = new java.util.LinkedHashSet<>(missing);
            if (correction.changed().isEmpty()) {
                throw new ValidationException(LvErrorCode.REV_002, "Nothing was corrected: choose Keep as entered");
            }
            Optional<PackageId> other = apply(principal, pkg, record, correction, confirmMove, correlationId, why);
            if (other.isPresent()) { // V6 (owner 6 Dec 17:59): the refusal is logged too, never silent (ids only)
                if (!confirmMove) log.info("CASE_FIELD_CHECK_MOVE_NEEDED package={} batch={} otherCase={}", packageId, batch, other.get());
                return new Outcome(confirmMove ? Kind.MOVED : Kind.MOVE_NEEDED, other.get(), false);
            }
        }

        State decided = choice == Choice.SAVE ? State.CORRECTED : State.KEPT;
        if (!store.decide(tenant, packageId, batch, decided, principal.actorId(), clock.instant())) {
            throw new ValidationException(LvErrorCode.REV_002, "The case-field check was decided meanwhile");
        }
        audit.recordSuccess(tenant, principal.actorId(), AuditAction.CASE_FIELD_CHECK_DECIDED, "DocumentPackage",
                packageId.toString(), correlationId, "Case field check decided: choice=" + choice + " batch=" + batch
                        + (changedKeys.isEmpty() ? "" : " corrected=" + String.join(",", changedKeys))
                        + (enteredKeys.isEmpty() ? "" : " enteredByReviewer=" + String.join(",", enteredKeys))
                        + " reason=" + why);
        log.info("CASE_FIELD_CHECK_DECIDED package={} batch={} choice={} corrected={}", packageId, batch, choice,
                changedKeys.size());
        return new Outcome(Kind.DECIDED, null, resume(pkg, principal, correlationId));
    }

    /** The fields' names, as the screen shows them, for a refusal (never a value). */
    private String labels(TenantId tenant, Set<String> keys) {
        return fields.active(tenant).stream().filter(d -> keys.contains(d.key().value())).map(d -> d.spec().label())
                .collect(java.util.stream.Collectors.joining(", "));
    }

    /** The values after the person's correction, and which keys changed. Lists and addresses are not corrected here. */
    record Correction(Map<String, String> before, Map<String, String> after, Map<String, String> changed) {
        @Override
        public String toString() {
            return "Correction[" + changed.keySet() + "]";
        }
    }

    private Correction correction(TenantId tenant, BusinessRecordId record, Map<String, String> corrected) {
        Map<String, String> before = fields.supplied(record, tenant);
        Map<String, FieldDefinition> active = new LinkedHashMap<>();
        fields.active(tenant).forEach(d -> active.put(d.key().value(), d));
        Map<String, String> after = new LinkedHashMap<>(before);
        Map<String, String> changed = new LinkedHashMap<>();
        if (corrected != null) {
            for (Map.Entry<String, String> e : corrected.entrySet()) {
                FieldDefinition definition = active.get(e.getKey());
                if (definition == null) {
                    throw new ValidationException(LvErrorCode.REV_002, "Unknown case field");
                }
                String value = e.getValue() == null ? "" : e.getValue().trim();
                if (value.equals(Objects.toString(before.get(e.getKey()), ""))) continue;
                if (!CaseFieldCheckKinds.enterableInReview(definition.spec())) {
                    throw new ValidationException(LvErrorCode.REV_002,
                            "Case field " + definition.spec().label() + " is corrected on the case, not here");
                }
                if (value.isEmpty()) {
                    throw new ValidationException(LvErrorCode.REV_002,
                            "Case field " + definition.spec().label() + " can't be emptied here");
                }
                after.put(e.getKey(), value);
                changed.put(e.getKey(), value);
            }
        }
        return new Correction(before, after, changed);
    }

    /**
     * Task 0268 part 5 (owner 11:24): the other open case of this entity that the Primary field's printed value belongs
     * to, so Review warns before the person decides. The same lookup as saving ({@link #apply}), read only: it never
     * creates or claims a record and never moves anything. Empty when the Primary field needs no person, is hidden, has no
     * printed value that may be used, or the value belongs to no other open case.
     */
    public Optional<PackageId> otherCaseFor(TenantId tenant, PackageId packageId, BusinessRecordId record,
                                            List<CaseFieldCheckService.FieldView> checked) {
        CaseFieldCheckService.FieldView primary = checked.stream()
                .filter(f -> f.primary() && !f.hidden()
                        && com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome.valueOf(f.outcome()).holds())
                .findFirst().orElse(null);
        if (primary == null || primary.values() == null) return Optional.empty();
        String printed = primary.values().stream().filter(CaseFieldCheckService.ValueView::offered)
                .map(CaseFieldCheckService.ValueView::cleaned).filter(Objects::nonNull).findFirst().orElse(null);
        if (printed == null) return Optional.empty();
        Correction correction;
        try {
            correction = correction(tenant, record, Map.of(primary.key(), printed));
        } catch (ValidationException notHere) {
            return Optional.empty();
        }
        if (correction.changed().isEmpty()) return Optional.empty();
        Optional<PackageId> other = fields.findByPrimary(tenant, correction.after())
                .flatMap(target -> batchStore.openCaseFor(tenant, target.value()))
                .filter(id -> !id.equals(packageId));
        if (other.isEmpty()) {
            List<String> keysBefore = fields.contractKeys(tenant, correction.before());
            List<String> keysAfter = fields.contractKeys(tenant, correction.after());
            if (!keysAfter.equals(keysBefore) && !keysAfter.isEmpty()) {
                other = batchStore.openCaseForContract(tenant, keysAfter).filter(id -> !id.equals(packageId));
            }
        }
        return other;
    }

    /**
     * Applies a correction. Returns the other open case when the corrected values belong to it (and, when confirmed, the
     * documents joined it); empty when this case keeps them.
     */
    private Optional<PackageId> apply(AuthenticatedPrincipal principal, DocumentPackage pkg, BusinessRecordId record,
                                      Correction correction, boolean confirmMove, CorrelationId correlationId,
                                      String why) {
        TenantId tenant = principal.tenantId();
        List<FieldDefinition> active = fields.active(tenant);
        String primary = active.stream().filter(d -> d.spec().primary()).map(d -> d.key().value()).findFirst().orElse(null);
        boolean primaryChanged = primary != null && correction.changed().containsKey(primary);
        List<String> keysBefore = fields.contractKeys(tenant, correction.before());
        List<String> keysAfter = fields.contractKeys(tenant, correction.after());

        BusinessRecordId target = record;
        if (primaryChanged) {
            // Another contract: the record with that Primary value (refused when its other values differ), or a new one.
            CaseFieldSnapshot resolved = fields.resolveOrCreate(tenant, correction.after());
            target = resolved.businessRecordId();
        }
        Optional<PackageId> other = batchStore.openCaseFor(tenant, target.value()).filter(id -> !id.equals(pkg.id()));
        if (other.isEmpty() && !keysAfter.equals(keysBefore) && !keysAfter.isEmpty()) {
            other = batchStore.openCaseForContract(tenant, keysAfter).filter(id -> !id.equals(pkg.id()));
        }
        if (other.isPresent()) {
            if (confirmMove) move(principal, pkg, other.get(), target, keysAfter, correlationId, why);
            return other;
        }
        if (primaryChanged) {
            pkg.correctBusinessRecord(target);
            packages.save(pkg);
        } else {
            fields.correct(record, tenant, correction.after());
        }
        if (!keysAfter.equals(keysBefore)) {
            batchStore.forgetContracts(tenant, pkg.id());
            if (!keysAfter.isEmpty()) batchStore.rememberContract(tenant, pkg.id(), keysAfter.getFirst());
        }
        return Optional.empty();
    }

    /** The person confirmed: this case's documents join the other case as its next batch; this case is cancelled. */
    /** Task 0154: a cancelled case is closed like a rejected one (its files follow the keep settings from the cancel). */
    private com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases;

    public CaseFieldCheckDecisions withCancelledCases(com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases) {
        this.cancelledCases = java.util.Objects.requireNonNull(cancelledCases);
        return this;
    }

    private void closedByCancel(DocumentPackage pkg, com.securedoc.platform.domain.identity.ActorId actor,
                                CorrelationId correlationId) {
        if (cancelledCases != null) cancelledCases.cancelled(pkg.id(), pkg.tenantId(), actor, correlationId);
    }

    private void move(AuthenticatedPrincipal principal, DocumentPackage pkg, PackageId otherId, BusinessRecordId record,
                      List<String> keys, CorrelationId correlationId, String why) {
        TenantId tenant = principal.tenantId();
        DocumentPackage other = packages.findByIdAndTenantId(otherId, tenant)
                .orElseThrow(() -> new ValidationException(LvErrorCode.REV_002, "The other case is not readable"));
        List<CaseBatchIntake.IncomingFile> files = new ArrayList<>();
        for (Document document : pkg.documents()) {
            Artifact original = artifacts.findByDocumentIdAndTenantId(document.id(), tenant).stream()
                    .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable()).findFirst()
                    .orElseThrow(() -> new ValidationException(LvErrorCode.REV_002,
                            "A document of this case has no stored original to move"));
            files.add(new CaseBatchIntake.IncomingFile(document.fileName().value(), document.mimeType().value(),
                    content(original, document.sizeBytes()), null, null));
        }
        CaseBatchIntake.Result joined = batches.join(principal, other, "UPLOAD", files, correlationId,
                new CaseBatchIntake.Contract(record.value(), keys));
        if (joined.kind() == CaseBatchIntake.Kind.BUSY) {
            throw new ValidationException(LvErrorCode.REV_002,
                    "The other case is being processed or reviewed; move the documents when it is done");
        }
        int batch = checks.batchNumber(tenant, pkg.id());
        store.decide(tenant, pkg.id(), batch, State.CORRECTED, principal.actorId(), clock.instant());
        pkg.cancel();
        packages.save(pkg);
        closedByCancel(pkg, principal.actorId(), correlationId);
        for (Document document : pkg.documents()) {
            for (Artifact artifact : artifacts.findByDocumentIdAndTenantId(document.id(), tenant)) {
                if (artifact.status() == ArtifactStatus.DELETED) continue;
                erasure.eraseArtifact(artifact, ErasurePort.Reason.rule("moved-to-contract-case"));
            }
        }
        audit.recordSuccess(tenant, principal.actorId(), AuditAction.CASE_FIELD_CHECK_DECIDED, "DocumentPackage",
                pkg.id().toString(), correlationId, "Case field check decided: choice=SAVE moved to=" + otherId
                        + " batch=" + joined.batchNumber() + " reason=" + why);
        log.info("CASE_FIELD_CHECK_MOVED package={} to={} kind={} batch={}", pkg.id(), otherId, joined.kind(),
                joined.batchNumber());
        if (joined.kind() == CaseBatchIntake.Kind.JOINED) {
            dispatcher.dispatch(TriggerPackageProcessingCommand.of(otherId, tenant, principal.actorId(), correlationId));
        }
    }

    private com.securedoc.platform.application.review.service.ReviewDecidedFootprint footprint =
            com.securedoc.platform.application.review.service.ReviewDecidedFootprint.NONE;

    /**
     * Task 0311: when the field check was the last open item, the case's REVIEW_DECIDED footprint row is written with
     * the case leaving Review, in the decision's own transaction (the caller runs {@link #decide} in one).
     */
    public CaseFieldCheckDecisions withFootprint(com.securedoc.platform.application.review.service.ReviewDecidedFootprint footprint) {
        this.footprint = Objects.requireNonNull(footprint);
        return this;
    }

    /** After the decision the case goes on, unless findings still wait for a person. */
    private boolean resume(DocumentPackage pkg, AuthenticatedPrincipal principal, CorrelationId correlationId) {
        TenantId tenant = principal.tenantId();
        boolean findingsOpen = pkg.documents().stream().anyMatch(d -> findings.findByDocumentIdAndTenantId(d.id(), tenant)
                .stream().anyMatch(f -> f.status() == FindingStatus.DETECTED));
        if (findingsOpen) return false;
        pkg.resumeProcessingAfterReview();
        if (!packages.changeStatus(pkg, Set.of(PackageStatus.PENDING_REVIEW, PackageStatus.IN_REVIEW))) {
            throw new ValidationException(LvErrorCode.REV_002, "Package is not awaiting manual review");
        }
        footprint.record(pkg, principal.actorId(),
                com.securedoc.platform.application.review.service.ReviewDecidedFootprint.Outcome.APPROVED);
        audit.recordSuccess(tenant, principal.actorId(), AuditAction.PACKAGE_PROCESSING_STARTED, "DocumentPackage",
                pkg.id().toString(), correlationId, "Package processing resumed after the case field check");
        dispatcher.dispatch(TriggerPackageProcessingCommand.of(pkg.id(), tenant, principal.actorId(), correlationId));
        return true;
    }

    private UploadContent content(Artifact original, long size) {
        return new UploadContent() {
            @Override
            public InputStream openStream() {
                return storage.retrieve(original.storageReference());
            }

            @Override
            public long contentLength() {
                return size;
            }
        };
    }
}
