package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.document.version.DocumentVersionRecognition;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Task 0104: a case's batches and every file it ever received (tables case_batches, case_batch_files, and the version
 * columns of documents; migration 094). Fingerprints and hashes only, never a name or a value.
 */
public interface CaseBatchStore {

    /** Every document version the case holds or held (also one whose original is purged), as recognition compares them. */
    List<DocumentVersionRecognition.Known> knownVersions(TenantId tenantId, PackageId packageId);

    /**
     * The open case of a contract: the newest case on this case-field record that is not rejected and not cancelled. A
     * case whose files were deleted by retention stays open for batches (owner 2026-11-28). Empty when there is none: the
     * arrival makes a new case.
     */
    java.util.Optional<PackageId> openCaseFor(TenantId tenantId, UUID businessRecordId);

    /**
     * Owner 2026-11-28: the open case whose contract has one of these keyed fingerprints (any key version), for an arrival
     * whose case-field record is new because the earlier values were erased. Same rules as {@link #openCaseFor}.
     */
    default java.util.Optional<PackageId> openCaseForContract(TenantId tenantId, List<String> contractKeys) {
        return java.util.Optional.empty();
    }

    /** Keeps the contract's keyed fingerprint with the case (once per key version); it goes when the case goes. */
    default void rememberContract(TenantId tenantId, PackageId packageId, String contractKey) {
    }

    /** Task 0107: a person corrected the case's key fields: its earlier contract fingerprints no longer name it. */
    default void forgetContracts(TenantId tenantId, PackageId packageId) {
    }

    /**
     * Records a case made without batches as its batch 1 (as {@link #openBatch} does first), so an arrival can be
     * compared against its files before any batch is opened. Nothing happens when the case has a batch.
     */
    default void ensureHistory(TenantId tenantId, PackageId packageId) {
    }

    /** The batch joined a case whose earlier batches' files had already been deleted; the case history says so. */
    default void markEarlierFilesDeleted(TenantId tenantId, UUID batchId) {
    }

    /** The contract fingerprints kept with a case (to carry a holding case's to the case it joins). */
    default List<String> contractKeysOf(TenantId tenantId, PackageId packageId) {
        return List.of();
    }

    /**
     * A machine intake for a contract with an open case: its documents arrive into {@code holding} (hidden, never
     * processed) and join {@code target} once all have arrived. Holding cases are never anyone's open case.
     */
    default void hold(TenantId tenantId, PackageId holding, PackageId target) {
        throw new UnsupportedOperationException("holds are not kept here");
    }

    /** The case a holding case's documents are to join, while they have not joined yet. */
    default java.util.Optional<PackageId> heldFor(TenantId tenantId, PackageId holding) {
        return java.util.Optional.empty();
    }

    /** The holding case's documents joined (JOINED) or were all received before (ALL_COPIES). */
    default void holdDone(TenantId tenantId, PackageId holding, String outcome) {
    }

    /** Holding cases whose documents have all arrived and still wait to join (their target was busy). */
    default List<Held> waitingHolds(int limit) {
        return List.of();
    }

    record Held(TenantId tenantId, PackageId holding, PackageId target) {}

    /**
     * The case's history: every batch with its date, source and state, and per file what it was (processed as which
     * version, or skipped as an exact copy). Ids and outcomes only, never a file name. Empty for a case of one batch
     * made before batches.
     */
    default List<HistoryBatch> history(TenantId tenantId, PackageId packageId) {
        return List.of();
    }

    /**
     * Task 0124: of these cases, the ones whose latest batch brought a new version of a document (the dashboard row's
     * "New version" mark; the same rule as the case panel's History). Ids only.
     */
    default java.util.Set<PackageId> withNewVersion(TenantId tenantId, java.util.Collection<PackageId> packageIds) {
        return java.util.Set.of();
    }

    record HistoryBatch(int number, String source, Instant receivedAt, String state, boolean earlierFilesDeleted,
                        List<HistoryFile> files) {}

    /** @param documentId the document the file became, or for a skipped copy the identical one */
    /** @param possibleVersionOf for a possible version: the latest version of the document it may be a version of */
    record HistoryFile(String outcome, String rule, UUID documentId, Integer version, UUID replacesDocumentId,
                       UUID possibleVersionOf) {
        public HistoryFile(String outcome, String rule, UUID documentId, Integer version, UUID replacesDocumentId) {
            this(outcome, rule, documentId, version, replacesDocumentId, null);
        }
    }

    /**
     * Task 0124, "Link as new version": a possible version of this case becomes the next version of the document it may
     * be a version of (rule PERSON). Empty, and nothing changed, when the document is not a possible version of this
     * case, the document it may follow is gone, or other documents already follow it as their version.
     */
    default java.util.Optional<Linked> linkAsVersion(TenantId tenantId, PackageId packageId, UUID documentId) {
        return java.util.Optional.empty();
    }

    record Linked(UUID documentId, UUID lineageId, int version, UUID replacesDocumentId) {}

    /** Keeps the hash of the sender's own id for a stored document (a first drop's manifest {@code documentId}). */
    default void rememberSourceDocumentId(TenantId tenantId, UUID documentId, String sourceDocumentIdHash) {
    }

    /**
     * Opens the case's next batch and gives it; the first batch of a case is number 1. A case made without batches (by an
     * intake before task 0104, or by a first arrival) first gets its documents recorded as batch 1, so the next batch is
     * compared against them and numbered 2.
     */
    Batch openBatch(TenantId tenantId, PackageId packageId, String source, Instant receivedAt);

    /** The case's newest batch, or empty when it has none. */
    java.util.Optional<BatchState> latestBatch(TenantId tenantId, PackageId packageId);

    /** The SHA-256 of every file already recorded in a batch (to resume a batch an interruption cut short). */
    java.util.Set<String> recordedFiles(TenantId tenantId, UUID batchId);

    /** A batch of exact copies only: recorded for the history, nothing to process or deliver. */
    void markNothingNew(TenantId tenantId, UUID batchId);

    /** State of a batch: RECEIVED, DELIVERED or NOTHING_NEW. */
    record BatchState(UUID id, int number, String state) {}

    /** Records one file of a batch and what it was; {@code documentId} is null for a skipped copy. */
    void recordFile(TenantId tenantId, PackageId packageId, UUID batchId, ReceivedFile file);

    /** Sets a stored document's place in its lineage. */
    void setVersion(TenantId tenantId, UUID documentId, UUID batchId, DocumentVersionRecognition.Result result,
                    String pdfIdHash, String xmpIdHash, String sourceDocumentIdHash);

    record Batch(UUID id, int number) {}

    /**
     * @param sha256     of the file's bytes
     * @param sizeBytes  its size
     * @param pageCount  its pages, or null when not read (a skipped copy)
     * @param nameHash   hash of its name, or null
     * @param outcome    what it was
     * @param rule       which rule decided
     * @param documentId the document it became, or the identical one it was skipped for
     */
    record ReceivedFile(String sha256, long sizeBytes, Integer pageCount, String nameHash,
                        DocumentVersionRecognition.Outcome outcome, DocumentVersionRecognition.Rule rule, UUID documentId) {}
}
