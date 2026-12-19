package com.securedoc.platform.application.intake.watched;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.intake.batch.CaseBatchIntake;
import com.securedoc.platform.application.intake.batch.CaseBatchService;
import com.securedoc.platform.application.intake.command.*;
import com.securedoc.platform.application.port.in.*;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.document.version.DocumentVersionRecognition;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.lifecycle.PackageLifecycle;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0104: a folder drop for a contract with an open case joins that case as its next batch instead of making a new
 * case; while the case is busy the drop is given back to wait, untouched. Synthetic content only.
 */
class WatchedFolderBatchTest {

    private final TenantId tenantId = TenantId.generate();
    private final ActorId actorId = ActorId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(
            actorId, tenantId, "watched-folder-system", Set.of("PLATFORM_OPERATIONS_ADMIN"));
    private final UUID record = UUID.randomUUID();

    @Test
    void aDropForADeliveredCaseJoinsItAndOnlyItsNewFileIsProcessed() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-2", doc("first.pdf", "first"), doc("second.pdf", "second")));

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertEquals(1, result.accepted());
        assertEquals(0, h.creates, "no new case for the contract");
        assertEquals(List.of("second.pdf"), h.uploaded, "the delivered first.pdf is an exact copy: not stored again");
        assertEquals(PackageStatus.SUBMITTED, h.pkg.status());
        assertEquals(1, h.dispatched, "the batch goes to processing as it arrives");
        assertEquals(IntakeDisposition.ACCEPTED, h.source.disposition);
        assertEquals(List.of(DocumentVersionRecognition.Outcome.SKIPPED_IDENTICAL, DocumentVersionRecognition.Outcome.NEW_DOCUMENT),
                h.recordedOutcomes);
    }

    @Test
    void aDropForACaseInReviewWaitsUntouchedAndIsNotRefused() {
        Harness h = new Harness(PackageStatus.IN_REVIEW, candidate("drop-2", doc("second.pdf", "second")));

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertEquals(0, result.accepted());
        assertEquals(0, result.rejected(), "never refused");
        assertEquals(1, result.waitingForTrigger());
        assertEquals(1, h.source.released, "given back to the incoming folder for a later scan");
        assertNull(h.source.disposition, "not archived, not moved to problems");
        assertNull(h.observations.latest, "nothing recorded while it waits");
        assertTrue(h.uploaded.isEmpty());
        assertEquals(0, h.creates);
        assertEquals(PackageStatus.IN_REVIEW, h.pkg.status());
    }

    /** Task 0125: while a server that stopped a moment ago still counts, a drop waits untouched and is not refused. */
    @Test
    void aDropThatMeetsAServerStartingWaitsUntouchedAndIsNotRefused() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-2", doc("second.pdf", "second")));
        h.storageSettling = true;

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertEquals(0, result.rejected(), "never refused");
        assertEquals(1, result.waitingForTrigger());
        assertEquals(1, h.source.released, "given back to the incoming folder for a later scan");
        assertNull(h.source.disposition, "not archived, not moved to problems");
        assertNull(h.observations.latest, "nothing recorded while it waits");

        h.storageSettling = false;
        h.source.released = 0;
        ScanWatchedFolderResult later = h.service.scan(principal, CorrelationId.generate());
        assertEquals(1, later.accepted(), "the next scan takes it");
        assertEquals(0, later.rejected());
    }

    /** While the antivirus does not answer, a drop waits untouched: never taken in unscanned, never refused for it. */
    @Test
    void aDropTheAntivirusDidNotAnswerForWaitsUntouchedAndIsNotRefused() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-2", doc("second.pdf", "second")));
        h.antivirusSilent = true;

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertEquals(0, result.rejected(), "never refused");
        assertEquals(0, result.accepted(), "never taken in unscanned");
        assertEquals(1, result.waitingForTrigger());
        assertEquals(1, h.source.released, "given back to the incoming folder for a later scan");
        assertNull(h.source.disposition, "not archived, not moved to problems");
        assertNull(h.observations.latest, "nothing recorded while it waits");
        assertEquals(1, h.copiesMade, "read from the folder once, into its work copy");
        assertEquals(0, h.openCopies, "the copy of a drop that waits is deleted");

        h.antivirusSilent = false;
        h.source.released = 0;
        h.scans = 0;
        ScanWatchedFolderResult later = h.service.scan(principal, CorrelationId.generate());
        assertEquals(1, later.accepted(), "the next scan takes it once the antivirus answers");
        assertEquals(0, later.rejected());
        assertEquals(1, h.scans, "scanned once, by the intake gate before the drop joins its case");
        assertEquals(List.of("second.pdf"), h.markedUploads, "the upload gets the gate's mark, so it does not scan again");
        assertEquals(0, h.openCopies, "the copies are deleted once the drop is taken in");
    }

    /**
     * Owner 2026-11-28 09:45/09:55 (replaces "accepted with nothing processed"): a drop whose files were all received
     * before is refused on the existing "already received" path: LV-INT-017, a DUPLICATE record, the duplicates count,
     * the folder's "already received" place and the audit line. Nothing is recorded in the case.
     */
    @Test
    void theSamePackageResentIsRefusedAsAlreadyReceived() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-resent", doc("first.pdf", "first")));

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertAlreadyReceived(h, result);
    }

    @Test
    void aResendForACaseInReviewIsRefusedAtOnceNotKeptWaiting() {
        Harness h = new Harness(PackageStatus.IN_REVIEW, candidate("drop-resent", doc("first.pdf", "first")));

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertAlreadyReceived(h, result);
        assertEquals(0, h.source.released);
        assertEquals(PackageStatus.IN_REVIEW, h.pkg.status());
    }

    /**
     * Owner 2026-11-28 09:45: the same file a month after the case's files and case-field values were deleted. Its
     * fingerprint is still kept, the contract is found by its keyed fingerprint (the values made a new record), and the
     * resend is refused as "already received" and counted there.
     */
    @Test
    void aResendAMonthAfterTheFilesWereDeletedIsStillRecognisedAndCountedAsADuplicate() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-month-later", doc("first.pdf", "first")))
                .filesAndValuesDeleted();

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertAlreadyReceived(h, result);
        assertTrue(h.lifecycle.purgedAt().isPresent(), "nothing reopened for a refused resend");
    }

    /**
     * Owner 2026-11-28 09:45: a changed document for the same contract a month after the files were deleted joins the
     * same case as its next version; identical ones are skipped. The case takes the new record of values, its contract
     * fingerprint, a new keep period, shows on the dashboard again, and its history says the earlier files were deleted.
     */
    @Test
    void aChangedDocumentAMonthAfterTheFilesWereDeletedJoinsTheSameCase() {
        Harness h = new Harness(PackageStatus.COMPLETED,
                candidate("drop-month-later", doc("first.pdf", "first"), doc("second.pdf", "second, re-signed")))
                .filesAndValuesDeleted();

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertEquals(1, result.accepted());
        assertEquals(0, h.creates, "the same case, never a new one");
        assertEquals(List.of("second.pdf"), h.uploaded);
        assertEquals(List.of(DocumentVersionRecognition.Outcome.SKIPPED_IDENTICAL, DocumentVersionRecognition.Outcome.NEW_DOCUMENT),
                h.recordedOutcomes);
        assertEquals(Optional.of(BusinessRecordId.of(h.arrivalRecord)), h.pkg.businessRecordId(),
                "the case shows and delivers the values of this batch");
        assertEquals(List.of("K-current"), h.remembered);
        assertEquals(1, h.earlierFilesDeleted, "the history says the earlier files were deleted");
        assertEquals(1, h.shown, "back on the dashboard");
        assertTrue(h.lifecycle.purgedAt().isEmpty(), "its own keep period starts at its own delivery");
        assertEquals(PackageStatus.SUBMITTED, h.pkg.status());
    }

    /**
     * Task 0223 (owner 5 Dec): with "Accept duplicate documents" on, the same package resent is a new case of its own.
     * It does not join the contract's open case, nothing is skipped as a copy, and it is not refused.
     */
    @Test
    void withDuplicatesAcceptedTheSamePackageResentIsANewCase() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-resent", doc("first.pdf", "first")), true);

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertEquals(1, result.accepted());
        assertEquals(0, result.duplicates());
        assertEquals(1, h.creates, "a new case");
        assertEquals(List.of("first.pdf"), h.uploadedToNewCase, "the file received before is taken again");
        assertTrue(h.uploaded.isEmpty(), "nothing joins the contract's case");
        assertEquals(0, h.opened, "no batch opened in the contract's case");
        assertTrue(h.recordedOutcomes.isEmpty(), "nothing skipped as a copy");
        assertEquals(PackageStatus.COMPLETED, h.pkg.status(), "the contract's case is untouched");
        assertEquals(1, h.dispatched);
        assertEquals(IntakeDisposition.ACCEPTED, h.source.disposition);
        assertEquals(IntakeObservationStatus.ACCEPTED, h.observations.latest.status());
    }

    /** Task 0223: on, a drop for a contract whose case is in Review is its own case at once; it does not wait. */
    @Test
    void withDuplicatesAcceptedADropForACaseInReviewIsANewCaseAndDoesNotWait() {
        Harness h = new Harness(PackageStatus.IN_REVIEW, candidate("drop-2", doc("second.pdf", "second")), true);

        ScanWatchedFolderResult result = h.service.scan(principal, CorrelationId.generate());

        assertEquals(1, result.accepted());
        assertEquals(0, result.waitingForTrigger());
        assertEquals(0, h.source.released);
        assertEquals(1, h.creates);
        assertEquals(PackageStatus.IN_REVIEW, h.pkg.status());
    }

    /**
     * Task 0223: on or off, the same drop seen again (the same folder with the same content, as when the folder leaves an
     * accepted drop in place) makes no second case: it is recorded once as a duplicate.
     */
    @Test
    void withDuplicatesAcceptedTheSameDropSeenAgainMakesNoSecondCase() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-left-in-place", doc("first.pdf", "first")), true);

        assertEquals(1, h.service.scan(principal, CorrelationId.generate()).accepted());
        ScanWatchedFolderResult again = h.service.scan(principal, CorrelationId.generate());

        assertEquals(0, again.accepted());
        assertEquals(1, again.duplicates());
        assertEquals(1, h.creates, "still one case");
        assertEquals(IntakeObservationStatus.DUPLICATE, h.observations.latest.status());
    }

    /**
     * Task 0223: on, the same files in two drops make two cases. Each case's intake fingerprint holds its drop, so the
     * fingerprint stays unique per entity, and neither is the bare content fingerprint the observations keep.
     */
    @Test
    void withDuplicatesAcceptedTheSameFilesInTwoDropsMakeTwoCasesWithTheirOwnFingerprints() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-a", doc("first.pdf", "first")), true);

        h.service.scan(principal, CorrelationId.generate());
        String content = h.observations.latest.fingerprint();
        h.source.candidate = candidate("drop-b", doc("first.pdf", "first"));
        h.service.scan(principal, CorrelationId.generate());

        assertEquals(2, h.creates);
        assertEquals(2, new HashSet<>(h.caseFingerprints).size(), "one fingerprint per case");
        assertFalse(h.caseFingerprints.contains(content));
        assertEquals(content, h.observations.latest.fingerprint(), "the drop's record keeps the content fingerprint");
    }

    /** Task 0223: off, the same package resent is refused as already received, exactly as before 0223. */
    @Test
    void withDuplicatesRefusedTheSamePackageResentIsStillAlreadyReceived() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-resent", doc("first.pdf", "first")), false);

        assertAlreadyReceived(h, h.service.scan(principal, CorrelationId.generate()));
    }

    /**
     * Task 0227 (owner 5 Dec): with "Accept a drop folder name used before" on (and duplicates accepted), the same drop
     * dropped again after its earlier drop was accepted and moved away is a new case, apart from the earlier one; and a
     * third time, a third. Each record keeps where its folder went.
     */
    @Test
    void repeatedNameAfterTheEarlierDropMovedAwayIsANewCaseEachTime() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-again", doc("first.pdf", "first")), true)
                .repeatedNames(true, FolderDisposition.MOVED);

        assertEquals(1, h.service.scan(principal, CorrelationId.generate()).accepted());
        IntakeObservation first = h.observations.latest;
        assertEquals(FolderDisposition.MOVED, first.folderDisposition(), "the disposition is recorded");
        ScanWatchedFolderResult again = h.service.scan(principal, CorrelationId.generate());
        IntakeObservation second = h.observations.latest;
        h.service.scan(principal, CorrelationId.generate());

        assertEquals(1, again.accepted());
        assertEquals(0, again.duplicates());
        assertEquals(3, h.creates, "a new case each time");
        assertEquals(3, new HashSet<>(h.caseFingerprints).size(), "each case its own fingerprint");
        assertNotEquals(first.id(), second.id(), "a record of its own");
        assertNotEquals(first.packageId(), second.packageId(), "never the earlier case");
        assertEquals(IntakeObservationStatus.ACCEPTED, second.status());
        assertEquals(first.fingerprint(), second.fingerprint(), "the record keeps the content fingerprint");
    }

    /**
     * Task 0227: the earlier drop's folder still in the root (left, copied), not moved (not applied, a failed move), or
     * not known (a record from before 0227): the same drop seen again is a duplicate, as before (fail closed).
     */
    @Test
    void repeatedNameWithTheEarlierFolderNotMovedAwayIsADuplicate() {
        for (FolderDisposition where : new FolderDisposition[] {FolderDisposition.LEFT, FolderDisposition.COPIED,
                FolderDisposition.NOT_APPLIED, null}) {
            Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-left", doc("first.pdf", "first")), true)
                    .repeatedNames(true, where);
            h.service.scan(principal, CorrelationId.generate());
            ScanWatchedFolderResult again = h.service.scan(principal, CorrelationId.generate());
            assertEquals(0, again.accepted(), String.valueOf(where));
            assertEquals(1, again.duplicates(), String.valueOf(where));
            assertEquals(1, h.creates, where + ": still one case");
            assertEquals(IntakeObservationStatus.DUPLICATE, h.observations.latest.status());
        }
        Harness failed = new Harness(PackageStatus.COMPLETED, candidate("drop-failed", doc("first.pdf", "first")), true)
                .repeatedNames(true, FolderDisposition.MOVED);
        failed.source.failing = true;
        failed.service.scan(principal, CorrelationId.generate());
        assertEquals(FolderDisposition.FAILED, failed.observations.latest.folderDisposition());
        failed.source.failing = false;
        assertEquals(1, failed.service.scan(principal, CorrelationId.generate()).duplicates(), "a failed move");
        assertEquals(1, failed.creates);

        Harness older = new Harness(PackageStatus.COMPLETED, candidate("drop-older", doc("first.pdf", "first")), true)
                .repeatedNames(true, FolderDisposition.MOVED);
        older.service.scan(principal, CorrelationId.generate());
        older.observations.latest = older.observations.latest.withFolderDisposition(null); // a record from before 0227
        assertEquals(1, older.service.scan(principal, CorrelationId.generate()).duplicates(), "not known");
        assertEquals(1, older.creates);
    }

    /** Task 0227: off, or with duplicates refused, the same drop moved away and dropped again is a duplicate, as before. */
    @Test
    void repeatedNameNeedsBothSettings() {
        Harness off = new Harness(PackageStatus.COMPLETED, candidate("drop-off", doc("first.pdf", "first")), true)
                .repeatedNames(false, FolderDisposition.MOVED);
        off.service.scan(principal, CorrelationId.generate());
        assertEquals(1, off.service.scan(principal, CorrelationId.generate()).duplicates());
        assertEquals(1, off.creates);

        Harness noDuplicates = new Harness(PackageStatus.COMPLETED, candidate("drop-nodup", doc("first.pdf", "first")), true)
                .repeatedNames(true, FolderDisposition.MOVED);
        noDuplicates.service.scan(principal, CorrelationId.generate());
        noDuplicates.service.withDuplicateSetting(t -> false); // the same files are then "already received"
        assertEquals(1, noDuplicates.service.scan(principal, CorrelationId.generate()).duplicates());
        assertEquals(1, noDuplicates.creates);
        assertEquals(IntakeObservationStatus.DUPLICATE, noDuplicates.observations.latest.status());
    }

    /** Task 0227: other content under the same name already went on before 0227 (the setting doesn't touch it). */
    @Test
    void repeatedNameOffStillTakesOtherContentUnderTheSameName() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-same-name", doc("first.pdf", "first")), true)
                .repeatedNames(false, FolderDisposition.LEFT);
        h.service.scan(principal, CorrelationId.generate());
        h.source.candidate = candidate("drop-same-name", doc("other.pdf", "other"));
        assertEquals(1, h.service.scan(principal, CorrelationId.generate()).accepted());
        assertEquals(2, h.creates);
    }

    /**
     * Task 0227: a repeated drop whose case was made but whose record was not written (a crash) finds its own case again
     * on the retry, never a third one and never the earlier drop's.
     */
    @Test
    void aRetryOfARepeatedDropAfterACrashFindsItsOwnCase() {
        Harness h = new Harness(PackageStatus.COMPLETED, candidate("drop-crash", doc("first.pdf", "first")), true)
                .repeatedNames(true, FolderDisposition.MOVED);
        h.service.scan(principal, CorrelationId.generate());
        IntakeObservation earlier = h.observations.latest;
        h.service.scan(principal, CorrelationId.generate());
        PackageId repeated = h.observations.latest.packageId();
        h.observations.latest = earlier; // the repeated drop's own record was never written

        assertEquals(1, h.service.scan(principal, CorrelationId.generate()).accepted());
        assertEquals(2, h.creates, "no third case");
        assertEquals(repeated, h.observations.latest.packageId(), "its own case");
    }

    private void assertAlreadyReceived(Harness h, ScanWatchedFolderResult result) {
        assertEquals(0, result.accepted());
        assertEquals(1, result.duplicates(), "counted where duplicates are counted");
        assertEquals(IntakeDisposition.DUPLICATE, h.source.disposition, "the folder's \"already received\" place");
        assertEquals(IntakeObservationStatus.DUPLICATE, h.observations.latest.status());
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.DUPLICATE_INTAKE, h.observations.latest.reasonCode());
        assertEquals(h.pkg.id(), h.observations.latest.packageId(), "the case it was received for");
        assertTrue(h.audits.stream().anyMatch(a -> a.action() == com.securedoc.platform.domain.audit.AuditAction.INTAKE_DUPLICATE
                && a.detail().contains("code=LV-INT-017")), "the audit line, with LV-INT-017");
        assertTrue(h.uploaded.isEmpty());
        assertTrue(h.recordedOutcomes.isEmpty(), "nothing recorded in the case");
        assertEquals(0, h.opened, "no batch opened");
        assertEquals(0, h.dispatched);
        assertEquals(0, h.creates);
    }

    private final class Harness {
        final DocumentPackage pkg;
        final SourceStub source;
        final ObservationStub observations = new ObservationStub();
        final List<String> uploaded = new ArrayList<>();
        /** Task 0223: files uploaded into a new case, and each new case's intake fingerprint. */
        final List<String> uploadedToNewCase = new ArrayList<>();
        final List<String> caseFingerprints = new ArrayList<>();
        final Map<PackageId, DocumentPackage> made = new HashMap<>();
        final List<DocumentVersionRecognition.Outcome> recordedOutcomes = new ArrayList<>();
        final WatchedFolderIntakeService service;
        final UUID arrivalRecord = UUID.randomUUID();
        final List<String> remembered = new ArrayList<>();
        final List<com.securedoc.platform.domain.audit.AuditRecord> audits = new ArrayList<>();
        final PackageLifecycle lifecycle = PackageLifecycle.create(PackageId.generate(), tenantId);
        boolean erased;
        int creates;
        int dispatched;
        int opened;
        int earlierFilesDeleted;
        int shown;
        /** Task 0125: the storage asks to try again in a few seconds (a server stopped a moment ago). */
        boolean storageSettling;
        boolean antivirusSilent;
        int scans;
        int copiesMade;
        int openCopies;
        final List<String> markedUploads = new ArrayList<>();

        /** The case was delivered long ago; retention deleted its files and its case-field values since. */
        Harness filesAndValuesDeleted() {
            lifecycle.markFinalPurged(Instant.now().minus(Duration.ofDays(24)));
            erased = true;
            return this;
        }

        Harness(PackageStatus status, WatchedFolderCandidate candidate) {
            this(status, candidate, null);
        }

        /** Task 0223: {@code acceptDuplicates} null builds the service without the setting (as before 0223). */
        Harness(PackageStatus status, WatchedFolderCandidate candidate, Boolean acceptDuplicates) {
            lifecycle.recordSuccessfulExport(1, Instant.now().minus(Duration.ofDays(31)),
                    com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy.defaults(tenantId));
            source = new SourceStub(candidate);
            Document first = Document.create(tenantId, PackageId.generate(), FileName.of("first.pdf"),
                    MimeType.of("application/pdf"), 5, Checksum.sha256(sha("first")), DocumentType.PDF);
            first.startExtraction();
            first.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
            first.startRedaction();
            first.completeProcessing();
            pkg = DocumentPackage.reconstitute(PackageId.generate(), tenantId, PackageType.FOLDER_INTAKE,
                    BusinessRecordId.of(record), "fingerprint-of-drop-1", "folder:drop-1", actorId, Instant.now(), status,
                    PackageMetadata.empty(), new ArrayList<>(List.of(first)), Instant.now());
            PackageRepository packages = new PackageRepository() {
                @Override public void save(DocumentPackage p) { }
                @Override public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId t) {
                    return id.equals(pkg.id()) ? Optional.of(pkg) : Optional.ofNullable(made.get(id));
                }
                @Override public List<DocumentPackage> findByTenantId(TenantId t, int offset, int limit) { return List.of(pkg); }
                @Override public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId t, String f) {
                    return made.values().stream().filter(p -> p.intakeFingerprint().filter(f::equals).isPresent()).findFirst();
                }
                @Override public List<DocumentPackage> findByStatus(PackageStatus s, int limit) { return List.of(); }
            };
            UUID firstId = first.id().value();
            CaseBatchStore store = new CaseBatchStore() {
                final List<DocumentVersionRecognition.Known> known = new ArrayList<>(List.of(new DocumentVersionRecognition.Known(
                        firstId, firstId, 1, sha("first"), 5, CaseBatchService.nameHash("first.pdf"), null, null, null)));
                @Override public List<DocumentVersionRecognition.Known> knownVersions(TenantId t, PackageId p) { return known; }
                @Override public Optional<PackageId> openCaseFor(TenantId t, UUID r) {
                    return !erased && r.equals(record) ? Optional.of(pkg.id()) : Optional.empty();
                }
                @Override public Optional<PackageId> openCaseForContract(TenantId t, List<String> keys) {
                    return keys.contains("K-old") ? Optional.of(pkg.id()) : Optional.empty();
                }
                @Override public void rememberContract(TenantId t, PackageId p, String key) { remembered.add(key); }
                @Override public void markEarlierFilesDeleted(TenantId t, UUID b) { earlierFilesDeleted++; }
                @Override public Batch openBatch(TenantId t, PackageId p, String s, Instant at) {
                    opened++;
                    return new Batch(UUID.randomUUID(), 2);
                }
                @Override public Optional<BatchState> latestBatch(TenantId t, PackageId p) { return Optional.empty(); }
                @Override public Set<String> recordedFiles(TenantId t, UUID b) { return Set.of(); }
                @Override public void markNothingNew(TenantId t, UUID b) { }
                @Override public void recordFile(TenantId t, PackageId p, UUID b, ReceivedFile f) { recordedOutcomes.add(f.outcome()); }
                @Override public void setVersion(TenantId t, UUID d, UUID b, DocumentVersionRecognition.Result r,
                                                 String pdf, String xmp, String src) { }
            };
            PackageLifecycleRepository lifecycles = new PackageLifecycleRepository() {
                @Override public Optional<PackageLifecycle> findByPackageIdAndTenantId(PackageId p, TenantId t) {
                    return Optional.of(lifecycle);
                }
                @Override public void save(PackageLifecycle l) { }
                @Override public List<PackageLifecycle> findDueRedactedPurge(Instant now, int limit) { return List.of(); }
                @Override public List<PackageLifecycle> findDueFinalPurge(Instant now, int limit) { return List.of(); }
            };
            UploadDocumentUseCase upload = (command, p) -> {
                if (com.securedoc.platform.application.intake.accept.IntakeAcceptGate.marked(command.content(),
                        command.asReceived())) {
                    markedUploads.add(command.fileName());
                }
                if (storageSettling) {
                    throw new com.securedoc.platform.application.exception.TechnicalDependencyException(
                            com.securedoc.platform.application.exception.TechnicalDependency.STORAGE,
                            com.securedoc.platform.application.exception.TechnicalFailureCode.STORAGE_NODES_SETTLING, true,
                            "LexaVault is starting; try again in a few seconds", null);
                }
                if (!command.isForNextBatch()) {
                    // Task 0223: a file of a new case.
                    DocumentPackage target = made.get(command.packageId());
                    byte[] bytes;
                    try (InputStream in = command.content().openStream()) { bytes = in.readAllBytes(); }
                    catch (java.io.IOException e) { throw new IllegalStateException(e); }
                    Document d = Document.create(tenantId, target.id(), FileName.of(command.fileName()),
                            MimeType.of(command.mimeType()), bytes.length, Checksum.sha256(CaseBatchService.sha256(bytes)),
                            DocumentType.PDF);
                    target.addDocument(d);
                    uploadedToNewCase.add(command.fileName());
                    return UploadDocumentResult.of(d.id(), ArtifactId.generate(), d.status());
                }
                uploaded.add(command.fileName());
                Document d = Document.createWithId(command.nextBatchDocumentId(), tenantId, pkg.id(), FileName.of(command.fileName()),
                        MimeType.of("application/pdf"), command.contentLength(), Checksum.sha256(sha(command.fileName())),
                        DocumentType.PDF, command.sensitivityLevel());
                pkg.addBatchDocument(d);
                return UploadDocumentResult.of(d.id(), ArtifactId.generate(), d.status());
            };
            SubmitPackageUseCase submit = (command, p) -> {
                if (!command.nextBatch()) { made.get(command.packageId()).submit(); return; }
                pkg.submitNextBatch();
            };
            CreatePackageUseCase create = (command, p) -> {
                creates++;
                if (acceptDuplicates == null || !acceptDuplicates) throw new AssertionError("a drop for an open case makes no new case");
                DocumentPackage created = DocumentPackage.reconstitute(PackageId.generate(), tenantId, PackageType.FOLDER_INTAKE,
                        BusinessRecordId.of(record), command.intakeFingerprint(), command.sourceReference(), actorId,
                        Instant.now(), PackageStatus.CREATED, PackageMetadata.empty(), new ArrayList<>(), Instant.now());
                made.put(created.id(), created);
                caseFingerprints.add(command.intakeFingerprint());
                return new CreatePackageResult(created.id(), BusinessRecordId.of(record), PackageStatus.CREATED, Instant.now());
            };
            CaseBatchIntake batches = new CaseBatchIntake(store, packages, lifecycles, upload, submit,
                    in -> PdfFileIdentityPort.PdfIdentity.NONE, Clock.systemUTC()).withVisibility(new PackageDashboardVisibilityPort() {
                        @Override public void hide(PackageId p, TenantId t, ActorId a, Instant at) { }
                        @Override public void show(PackageId p, TenantId t) { shown++; }
                    });
            service = new WatchedFolderIntakeService(source, new LeaseStub(), observations, packages, create, upload, submit,
                    command -> dispatched++, new AuditService(audits::add), Duration.ofMinutes(15), Duration.ofSeconds(10))
                    .withFileCheck(in -> new PdfIntakeValidationPort.PdfInfo(1))
                    // The installation's antivirus, run by the intake gate; silent when the test says so.
                    .withFileScan((in, length) -> {
                        scans++;
                        return antivirusSilent ? com.securedoc.platform.application.port.out.FileScanPort.Verdict.notScanned()
                                : com.securedoc.platform.application.port.out.FileScanPort.Verdict.clean();
                    })
                    // Work copies as installed: a drop's files are read from the folder once.
                    .withWorkCopies(in -> {
                        byte[] bytes = in.readAllBytes();
                        copiesMade++;
                        openCopies++;
                        return new com.securedoc.platform.application.port.out.WorkCopyPort.WorkCopy() {
                            @Override public java.io.InputStream openStream() { return new java.io.ByteArrayInputStream(bytes); }
                            @Override public long contentLength() { return bytes.length; }
                            @Override public void close() { openCopies--; }
                        };
                    })
                    .withBatches(batches, (t, fields) -> erased ? arrivalRecord : record,
                            (t, fields) -> List.of("K-current", "K-old"));
            if (acceptDuplicates != null) service.withDuplicateSetting(t -> acceptDuplicates);
        }

        /** Task 0227: Accept a drop folder name used before, and where the stub source puts each folder. */
        Harness repeatedNames(boolean on, FolderDisposition where) {
            service.withRepeatedNameSetting(t -> on);
            source.where = where;
            return this;
        }
    }

    private WatchedFolderCandidate candidate(String sourceReference, WatchedFolderDocument... documents) {
        return new WatchedFolderCandidate(sourceReference, true, true, null,
                Map.of("Contract Number", "779001126104"), Map.of(), List.of(documents));
    }

    private static WatchedFolderDocument doc(String fileName, String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        return new WatchedFolderDocument(fileName, "application/pdf", new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(bytes); }
            @Override public long contentLength() { return bytes.length; }
        });
    }

    private static String sha(String content) {
        return CaseBatchService.sha256(content.getBytes(StandardCharsets.UTF_8));
    }

    private static final class SourceStub implements WatchedFolderSourcePort {
        private WatchedFolderCandidate candidate;
        private IntakeDisposition disposition;
        private int released;
        private SourceStub(WatchedFolderCandidate candidate) { this.candidate = candidate; }
        @Override public List<WatchedFolderCandidate> discover() { return List.of(candidate); }
        @Override public Optional<WatchedFolderCandidate> claim(String sourceReference, WatchedFolderScanLease lease, Instant claimedAt) {
            return Optional.of(candidate);
        }
        @Override public int recoverStaleClaims(WatchedFolderScanLease lease, Duration staleAfter, Instant currentTime) { return 0; }
        /** Task 0227: where the folder goes (null: the port's default, not applied); {@code failing}: the move fails. */
        private FolderDisposition where;
        private boolean failing;
        @Override public void applyDisposition(String sourceReference, IntakeDisposition disposition, WatchedFolderScanLease lease) {
            this.disposition = disposition;
        }
        @Override public FolderDisposition applyDispositionReporting(String sourceReference, IntakeDisposition disposition,
                                                                     WatchedFolderScanLease lease) {
            this.disposition = disposition;
            if (failing) throw new IllegalStateException("synthetic move failure");
            return where == null ? FolderDisposition.NOT_APPLIED : where;
        }
        @Override public void release(String sourceReference, WatchedFolderScanLease lease) { released++; }
    }

    private static final class ObservationStub implements IntakeObservationRepository {
        private IntakeObservation latest;
        @Override public Optional<IntakeObservation> findByTenantAndSource(TenantId tenantId, String sourceReference) {
            return Optional.ofNullable(latest).filter(o -> o.sourceReference().equals(sourceReference));
        }
        @Override public void save(IntakeObservation observation) { latest = observation; }
        @Override public List<IntakeObservation> findRecentByTenant(TenantId tenantId, int limit) {
            return latest == null ? List.of() : List.of(latest);
        }
    }

    private static final class LeaseStub implements WatchedFolderLeasePort {
        @Override public Optional<LeaseSnapshot> acquireOrRenew(String leaseName, String ownerId, Duration leaseDuration) { return Optional.empty(); }
        @Override public Optional<LeaseSnapshot> current(String leaseName) { return Optional.empty(); }
        @Override public Instant currentTime() { return Instant.parse("2026-11-28T12:00:00Z"); }
        @Override public boolean isCurrent(String leaseName, String ownerId, long fencingToken) { return true; }
        @Override public boolean release(String leaseName, String ownerId, long fencingToken) { return true; }
    }
}
