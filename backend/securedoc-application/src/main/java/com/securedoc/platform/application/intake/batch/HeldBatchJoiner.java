package com.securedoc.platform.application.intake.batch;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.PackageDashboardVisibilityPort;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Task 0104: a machine intake (API, polling, scanner) sends its documents one request at a time. For a contract with an
 * open case they are received into a <b>holding case</b> (hidden from the dashboard, never processed), so an attempt that
 * expires only ever cancels the holding case. When every document has arrived they join the contract's case as its next
 * batch ({@link CaseBatchIntake#join}): exact copies are skipped, new documents and versions are processed.
 *
 * <ul>
 *   <li>The contract's case is busy (processing, in Review, being filled): nothing changes; the documents wait and a
 *   later pass ({@link #joinWaiting}) joins them once the running batch is delivered.</li>
 *   <li>Every file was received before: {@link Outcome#ALL_COPIES}; the intake refuses it as "already received"
 *   (LV-INT-017).</li>
 *   <li>The contract's case was rejected or cancelled meanwhile: the holding case becomes the contract's new case (rule
 *   6) and is processed as an ordinary case.</li>
 * </ul>
 * After a join or a refusal the holding case is cancelled and its stored files are erased; the documents live on in the
 * contract's case.
 */
public class HeldBatchJoiner {
    private static final Logger log = LoggerFactory.getLogger(HeldBatchJoiner.class);

    public enum Outcome { NOT_HELD, JOINED, ALL_COPIES, WAITING, OWN_CASE }

    private final CaseBatchStore store;
    private final CaseBatchIntake batches;
    private final PackageRepository packages;
    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final ErasurePort erasure;
    private final PackageDashboardVisibilityPort visibility;
    private final PackageProcessingDispatcher dispatcher;

    public HeldBatchJoiner(CaseBatchStore store, CaseBatchIntake batches, PackageRepository packages,
                           ArtifactRepository artifacts, StoragePort storage, ErasurePort erasure,
                           PackageDashboardVisibilityPort visibility, PackageProcessingDispatcher dispatcher) {
        this.store = Objects.requireNonNull(store);
        this.batches = Objects.requireNonNull(batches);
        this.packages = Objects.requireNonNull(packages);
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.erasure = Objects.requireNonNull(erasure);
        this.visibility = Objects.requireNonNull(visibility);
        this.dispatcher = Objects.requireNonNull(dispatcher);
    }

    /** Whether a new machine intake is held for the contract's open case. */
    public void hold(TenantId tenantId, PackageId holding, PackageId target, com.securedoc.platform.domain.identity.ActorId actor) {
        // Read through the case store first: the holding case may be made in this same transaction and not be written to
        // the database yet; the read writes it, so the hold below can refer to it.
        packages.findByIdAndTenantId(holding, tenantId)
                .orElseThrow(() -> new IllegalStateException("The holding case is not readable"));
        batches.pendingWrites().flush();
        visibility.hide(holding, tenantId, actor, Instant.now());
        store.hold(tenantId, holding, target);
    }

    public boolean held(TenantId tenantId, PackageId holding) {
        return store.heldFor(tenantId, holding).isPresent();
    }

    /**
     * All documents of the holding case have arrived: they join the contract's case now, or wait while it is busy.
     *
     * @param sourceDocumentIds the source's id per received document (the API's externalSourceDocumentId), for version
     *                          recognition; may be empty
     */
    public Outcome complete(AuthenticatedPrincipal principal, PackageId holdingId, String source,
                            Map<DocumentId, String> sourceDocumentIds, CorrelationId correlationId) {
        TenantId tenant = principal.tenantId();
        Optional<PackageId> targetId = store.heldFor(tenant, holdingId);
        if (targetId.isEmpty()) return Outcome.NOT_HELD;
        DocumentPackage holding = packages.findByIdAndTenantId(holdingId, tenant).orElse(null);
        if (holding == null || holding.status() != PackageStatus.CREATED) return Outcome.NOT_HELD;
        Optional<DocumentPackage> target = packages.findByIdAndTenantId(targetId.get(), tenant)
                .filter(DocumentPackage::isOpenForBatches);
        if (target.isEmpty()) {
            // The contract's case was rejected or cancelled meanwhile: this arrival is the contract's new case.
            store.holdDone(tenant, holdingId, "OWN_CASE");
            visibility.show(holdingId, tenant);
            return Outcome.OWN_CASE;
        }

        List<CaseBatchIntake.IncomingFile> files = new ArrayList<>();
        for (Document document : holding.documents()) {
            Artifact original = original(document, tenant);
            CaseBatchIntake.IncomingFile file = new CaseBatchIntake.IncomingFile(document.fileName().value(),
                    document.mimeType().value(), content(original, document.sizeBytes()),
                    sourceDocumentIds.get(document.id()), null);
            files.add(CaseBatchIntake.keptAsReceived(artifacts.findByDocumentIdAndTenantId(document.id(), tenant))
                    .map(kept -> file.withAsReceived(content(kept, kept.sizeBytes()))).orElse(file));
        }
        var contract = new CaseBatchIntake.Contract(holding.businessRecordId().map(r -> r.value()).orElse(null),
                store.contractKeysOf(tenant, holdingId));
        CaseBatchIntake.Result result = batches.join(principal, target.get(), source, files, correlationId, contract);
        switch (result.kind()) {
            case BUSY -> {
                log.info("HELD_BATCH_WAITS holding={} packageId={}", holdingId, result.packageId());
                return Outcome.WAITING;
            }
            case ALL_COPIES -> {
                retire(holding, tenant, principal.actorId(), correlationId);
                store.holdDone(tenant, holdingId, "ALL_COPIES");
                log.info("HELD_BATCH_ALL_COPIES holding={} packageId={} files={}", holdingId, result.packageId(),
                        result.skipped());
                return Outcome.ALL_COPIES;
            }
            default -> {
                retire(holding, tenant, principal.actorId(), correlationId);
                store.holdDone(tenant, holdingId, "JOINED");
                log.info("HELD_BATCH_JOINED holding={} packageId={} batch={} processed={} skipped={}", holdingId,
                        result.packageId(), result.batchNumber(), result.processed(), result.skipped());
                dispatcher.dispatch(TriggerPackageProcessingCommand.of(result.packageId(), tenant, principal.actorId(),
                        correlationId));
                return Outcome.JOINED;
            }
        }
    }

    /** Task 0154: a cancelled case is closed like a rejected one (its files follow the keep settings from the cancel). */
    private com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases;

    public HeldBatchJoiner withCancelledCases(com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases) {
        this.cancelledCases = java.util.Objects.requireNonNull(cancelledCases);
        return this;
    }

    private void closedByCancel(DocumentPackage pkg, com.securedoc.platform.domain.identity.ActorId actor,
                                CorrelationId correlationId) {
        if (cancelledCases != null) cancelledCases.cancelled(pkg.id(), pkg.tenantId(), actor, correlationId);
    }

    /** Holding cases whose contract's case was busy: they join once it is free. */
    public List<CaseBatchStore.Held> waiting(int limit) {
        return store.waitingHolds(limit);
    }

    /** The holding case's work is done: cancelled (kept for the history) and its stored files erased. */
    private void retire(DocumentPackage holding, TenantId tenant, com.securedoc.platform.domain.identity.ActorId actor,
                        CorrelationId correlationId) {
        holding.cancel();
        packages.save(holding);
        closedByCancel(holding, actor, correlationId);
        for (Document document : holding.documents()) {
            for (Artifact artifact : artifacts.findByDocumentIdAndTenantId(document.id(), tenant)) {
                if (artifact.status() == ArtifactStatus.DELETED) continue;
                erasure.eraseArtifact(artifact, ErasurePort.Reason.rule("joined-contract-case"));
            }
        }
    }

    private Artifact original(Document document, TenantId tenant) {
        return artifacts.findByDocumentIdAndTenantId(document.id(), tenant).stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("A held document has no stored original"));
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
