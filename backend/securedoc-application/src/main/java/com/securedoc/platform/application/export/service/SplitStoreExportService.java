package com.securedoc.platform.application.export.service;

import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DeliveryPort.*;
import com.securedoc.platform.application.port.out.DeliverySubmissionRepository;
import com.securedoc.platform.application.port.out.DerivedDeliveryRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.RoutingRuleRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.delivery.DeliveryAttempt;
import com.securedoc.platform.domain.delivery.DeliverySubmission;
import com.securedoc.platform.domain.delivery.DeliverySubmissionStatus;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.routing.DerivedDelivery;
import com.securedoc.platform.domain.routing.RoutingRule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.*;

/**
 * Task 0312 (R13; design chat 10 Dec 2026 01:05, Q5 a and Q6 a): the SPLITS part of a case's export cycle. The
 * cycle's splits whose rule also sends to the document store go to the case's main destination, as more documents
 * of the case, in their own submission (part SPLITS) with the same progress, receipts and retries as the main
 * export. Each split is sent under its own fixed id; a profile that lists {@code documentKind} is told it is a SPLIT.
 * The main export is already done and never waits for this.
 */
public final class SplitStoreExportService {
    private static final Logger log = LoggerFactory.getLogger(SplitStoreExportService.class);
    private static final ActorId SYSTEM_ACTOR = ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));
    private static final String PDF_MIME_TYPE = "application/pdf";

    private final PackageRepository packages;
    private final DocumentRepository documents;
    private final RoutingRuleRepository rules;
    private final DerivedDeliveryRepository deliveries;
    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    /** Only the gated port: every send to the document store passes the delivery hold check first. */
    private final DeliveryPort deliveryPort;
    private final DeliverySubmissionRepository submissions;
    private final CaseFieldService caseFields;
    private final AuditService audit;

    /** What one run sent: the number of splits in the part, and whether the store had them already. */
    public record Result(int splits, boolean alreadyReceived) { }

    public SplitStoreExportService(PackageRepository packages, DocumentRepository documents,
                                   RoutingRuleRepository rules, DerivedDeliveryRepository deliveries,
                                   ArtifactRepository artifacts,
                                   StoragePort storage,
                                   com.securedoc.platform.application.lifecycle.hold.HeldSendGate.GatedDeliveryPort deliveryPort,
                                   DeliverySubmissionRepository submissions,
                                   CaseFieldService caseFields, AuditService audit) {
        this.packages = Objects.requireNonNull(packages);
        this.documents = Objects.requireNonNull(documents);
        this.rules = Objects.requireNonNull(rules);
        this.deliveries = Objects.requireNonNull(deliveries);
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.deliveryPort = Objects.requireNonNull(deliveryPort);
        this.submissions = Objects.requireNonNull(submissions);
        this.caseFields = Objects.requireNonNull(caseFields);
        this.audit = Objects.requireNonNull(audit);
    }

    public Result export(TenantId tenantId, PackageId packageId, int exportCycle, CorrelationId correlationId) {
        DocumentPackage pkg = packages.findByIdAndTenantId(packageId, tenantId)
                .orElseThrow(() -> new NotFoundException("DocumentPackage", packageId.toString()));
        DeliveryDescriptor descriptor = deliveryPort.describe(tenantId);

        Map<UUID, DerivedDelivery> splitById = new HashMap<>();
        for (DerivedDelivery d : deliveries.findByTenantIdAndPackageId(tenantId, packageId)) {
            if (d.exportCycle() == exportCycle) splitById.put(d.id(), d);
        }
        Optional<DeliverySubmission> stored = submissions.findSplitsPart(tenantId, packageId, exportCycle);
        DeliverySubmission submission;
        if (stored.isPresent()) {
            // The part was made on an earlier attempt: it keeps its splits and their ids.
            submission = stored.get();
        } else {
            List<DeliverySubmission.NewSplit> splits = splitsToSend(tenantId, splitById.values());
            if (splits.isEmpty()) {
                log.info("SPLIT_STORE_EXPORT_NOTHING_TO_SEND package={} cycle={}", packageId, exportCycle);
                return new Result(0, false);
            }
            submission = DeliverySubmission.createSplits(tenantId, packageId, exportCycle,
                    descriptor.destinationType(), splits, Instant.now());
            submissions.save(submission);
        }
        if (!submission.destinationType().equals(descriptor.destinationType())) {
            throw new ValidationException(LvErrorCode.DLV_011, "Delivery provider cannot change within the same export cycle");
        }

        Map<UUID, SensitivityLevel> levelByDocument = new HashMap<>();
        for (Document document : documents.findByPackageIdAndTenantId(packageId, tenantId)) {
            levelByDocument.put(document.id().value(), document.sensitivityLevel());
        }
        DeliverySource source = new DeliverySource(storage);
        List<DeliveryItem> pending = new ArrayList<>();
        List<DeliveryItem> acknowledged = new ArrayList<>();
        for (DeliverySubmission.DocumentState state : submission.documents()) {
            DerivedDelivery split = splitById.get(state.documentId().value());
            if (split == null) throw new IllegalStateException("The SPLITS part refers to an unknown split");
            Artifact copy = artifacts.findByIdAndTenantId(split.artifactId(), tenantId).filter(Artifact::isAvailable)
                    .orElseThrow(() -> new NotFoundException("Split copy", split.id().toString()));
            SensitivityLevel level = levelByDocument.getOrDefault(split.sourceDocumentId().value(), SensitivityLevel.STANDARD);
            (state.acknowledged() ? acknowledged : pending).add(new DeliveryItem(state.documentId(),
                    state.sourceDocumentId(), state.fileName(), () -> source.open(copy.storageReference()),
                    copy.sizeBytes(), PDF_MIME_TYPE, copy.checksum().algorithm(), copy.checksum().value(), level, true));
        }
        if (submission.status() == DeliverySubmissionStatus.DELIVERED) {
            return new Result(submission.documents().size(), false);
        }

        int attemptNumber = submission.startAttempt(Instant.now());
        submissions.save(submission);
        DeliveryAttempt attempt = DeliveryAttempt.started(submission.id(), attemptNumber, descriptor.connectionId(),
                descriptor.connectionConfigurationVersion(), Instant.now());
        submissions.saveAttempt(attempt);
        DeliveryProgressListener progress = new DeliveryProgressListener() {
            @Override public void submissionAccepted(String reference) {
                submission.recordDestinationSubmissionReference(reference, Instant.now());
                submissions.save(submission);
            }
            @Override public void documentAcknowledged(DeliveryReference reference) {
                submission.acknowledgeDocument(reference.documentId(), reference.destinationDocumentReference(),
                        reference.location(), Instant.now());
                submissions.save(submission);
            }
            @Override public void progressed(String note) {
                submission.recordDestinationProgress(note, Instant.now());
                submissions.save(submission);
            }
        };
        try {
            CaseFieldService.Delivery fields = pkg.businessRecordId()
                    .map(id -> caseFields.forDelivery(id, tenantId))
                    .orElseGet(() -> new CaseFieldService.Delivery(Map.of(), null, null));
            BatchDeliveryReference reference = deliveryPort.deliverBatch(new DeliveryBatch(tenantId, packageId,
                    exportCycle, submission.sourceSubmissionId(), submission.destinationSubmissionReference(),
                    fields.texts(), Map.of("sourceRevision", Integer.toString(exportCycle)), pending, progress,
                    pkg.sensitivityLevel(), fields.document(),
                    new DeliveryContext(submission.destinationProgress(), fields.fieldList(), acknowledged)));
            for (DeliveryReference ref : reference.documents()) {
                submission.acknowledgeDocument(ref.documentId(), ref.destinationDocumentReference(), ref.location(),
                        Instant.now());
            }
            submission.markDelivered(reference.destinationSubmissionReference(), Instant.now());
            if (!submission.allAcknowledged()) {
                throw new IllegalStateException("Delivery completed without acknowledgements for every split");
            }
            submissions.save(submission);
            submissions.saveAttempt(attempt.completeSuccess(Instant.now()));
            audit.recordSuccess(tenantId, SYSTEM_ACTOR, AuditAction.SPLIT_STORE_EXPORTED, "DocumentPackage",
                    packageId.toString(), packageId, correlationId,
                    "Splits sent to the document store: cycle=" + exportCycle + ", splits="
                            + submission.documents().size() + ", destination=" + submission.destinationType()
                            + ", alreadyReceived=" + reference.alreadyReceived());
            log.info("SPLIT_STORE_EXPORT_COMPLETED package={} cycle={} splits={}", packageId, exportCycle,
                    submission.documents().size());
            return new Result(submission.documents().size(), reference.alreadyReceived());
        } catch (TechnicalDependencyException reported) {
            TechnicalDependencyException e = source.failureOr(reported);
            fail(submission, attempt, e.failureCode().name(), e.retryable());
            audit.recordFailure(tenantId, SYSTEM_ACTOR, AuditAction.SPLIT_STORE_EXPORTED, "DocumentPackage",
                    packageId.toString(), packageId, correlationId, "Splits not sent to the document store: "
                            + LvErrorCodes.auditDetail(LvErrorCodes.of(e), e.failureCode().name(),
                            "cycle=" + exportCycle + ", retryable=" + e.retryable()));
            throw e;
        } catch (RuntimeException e) {
            fail(submission, attempt, "DELIVERY_RUNTIME_ERROR", true);
            audit.recordFailure(tenantId, SYSTEM_ACTOR, AuditAction.SPLIT_STORE_EXPORTED, "DocumentPackage",
                    packageId.toString(), packageId, correlationId, "Splits not sent to the document store: "
                            + LvErrorCodes.auditDetail(LvErrorCodes.optional(e).orElse(LvErrorCode.SYS_001),
                            "DELIVERY_RUNTIME_ERROR", "cycle=" + exportCycle + ", exceptionType="
                                    + e.getClass().getSimpleName()));
            throw e;
        }
    }

    private void fail(DeliverySubmission submission, DeliveryAttempt attempt, String category, boolean retryable) {
        submission.markFailure(category, retryable, Instant.now());
        submissions.save(submission);
        submissions.saveAttempt(attempt.completeFailure(category, retryable, Instant.now()));
    }

    /** The cycle's splits whose rule has "Also send to the document store" on, with a stored copy, in a fixed order. */
    private List<DeliverySubmission.NewSplit> splitsToSend(TenantId tenantId, Collection<DerivedDelivery> cycle) {
        Set<UUID> storeRules = new HashSet<>();
        for (RoutingRule rule : rules.findByTenantId(tenantId)) if (rule.alsoToDocumentStore()) storeRules.add(rule.id());
        List<DeliverySubmission.NewSplit> out = new ArrayList<>();
        cycle.stream().filter(d -> d.artifactId() != null && storeRules.contains(d.routingRuleId()))
                .sorted(Comparator.comparing(d -> d.id().toString()))
                .forEach(d -> {
                    Artifact copy = artifacts.findByIdAndTenantId(d.artifactId(), tenantId).filter(Artifact::isAvailable)
                            .orElseThrow(() -> new NotFoundException("Split copy", d.id().toString()));
                    out.add(new DeliverySubmission.NewSplit(d.id(), d.sourceDerivedDocumentId(), d.fileName(),
                            copy.sizeBytes(), copy.checksum()));
                });
        return out;
    }
}
