package com.securedoc.platform.application.intake.watched;

import com.securedoc.platform.domain.document.CaseLimits;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.intake.command.*;
import com.securedoc.platform.application.intake.model.IntakeFailure;
import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.port.in.*;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;

import java.io.InputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import com.securedoc.platform.application.licensing.LicenseEnforcementException;

import java.util.*;

/**
 * One watched-folder intake scan cycle. The active scanner lease is owned outside this use case;
 * per-candidate filesystem claims provide a second fencing layer across lease transitions.
 *
 * R7 makes the create/upload/submit sequence restartable. A recovered source with the same
 * sourceReference + intake fingerprint resumes its existing package instead of being falsely
 * archived as a duplicate. Candidate/persisted documents are reconciled by safe structural
 * metadata plus SHA-256 before a CREATED package is submitted.
 */
public final class WatchedFolderIntakeService implements ScanWatchedFolderUseCase, ListIntakeObservationsQuery {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(WatchedFolderIntakeService.class);
    private final WatchedFolderSourcePort sourcePort;
    private final WatchedFolderLeasePort leasePort;
    private final IntakeObservationRepository observationRepository;
    private final PackageRepository packageRepository;
    private final CreatePackageUseCase createPackageUseCase;
    private final UploadDocumentUseCase uploadDocumentUseCase;
    private final SubmitPackageUseCase submitPackageUseCase;
    private final PackageProcessingDispatcher processingDispatcher;
    private final AuditService auditService;
    private final Duration incompleteVisibility;
    private final Duration staleClaimAfter;
    /** Task 0021: the level Tenant IT set for the folder; every file picked up from it gets that level. */
    private com.securedoc.platform.application.licensing.IntakeLicence licence;
    private com.securedoc.platform.application.intake.IntakeGate gate = com.securedoc.platform.application.intake.IntakeGate.OPEN;
    /** Task 0067: drops one check takes while the queue is long, before its share is taken. */
    static final int DROPS_PER_CHECK = 50;
    private final java.util.function.Function<com.securedoc.platform.domain.identity.TenantId, com.securedoc.platform.domain.document.SensitivityLevel> folderSensitivityLevel;

    public WatchedFolderIntakeService(WatchedFolderSourcePort sourcePort,
                                      WatchedFolderLeasePort leasePort,
                                      IntakeObservationRepository observationRepository,
                                      PackageRepository packageRepository,
                                      CreatePackageUseCase createPackageUseCase,
                                      UploadDocumentUseCase uploadDocumentUseCase,
                                      SubmitPackageUseCase submitPackageUseCase,
                                      PackageProcessingDispatcher processingDispatcher,
                                      AuditService auditService,
                                      Duration incompleteVisibility,
                                      Duration staleClaimAfter) {
        this(sourcePort, leasePort, observationRepository, packageRepository, createPackageUseCase, uploadDocumentUseCase,
                submitPackageUseCase, processingDispatcher, auditService, incompleteVisibility, staleClaimAfter,
                tenant -> com.securedoc.platform.domain.document.SensitivityLevel.STANDARD);
    }

    public WatchedFolderIntakeService(WatchedFolderSourcePort sourcePort,
                                      WatchedFolderLeasePort leasePort,
                                      IntakeObservationRepository observationRepository,
                                      PackageRepository packageRepository,
                                      CreatePackageUseCase createPackageUseCase,
                                      UploadDocumentUseCase uploadDocumentUseCase,
                                      SubmitPackageUseCase submitPackageUseCase,
                                      PackageProcessingDispatcher processingDispatcher,
                                      AuditService auditService,
                                      Duration incompleteVisibility,
                                      Duration staleClaimAfter,
                                      java.util.function.Function<com.securedoc.platform.domain.identity.TenantId, com.securedoc.platform.domain.document.SensitivityLevel> folderSensitivityLevel) {
        this.folderSensitivityLevel = Objects.requireNonNull(folderSensitivityLevel);
        this.sourcePort=Objects.requireNonNull(sourcePort); this.leasePort=Objects.requireNonNull(leasePort);
        this.observationRepository=Objects.requireNonNull(observationRepository);
        this.packageRepository=Objects.requireNonNull(packageRepository); this.createPackageUseCase=Objects.requireNonNull(createPackageUseCase);
        this.uploadDocumentUseCase=Objects.requireNonNull(uploadDocumentUseCase); this.submitPackageUseCase=Objects.requireNonNull(submitPackageUseCase);
        this.processingDispatcher=Objects.requireNonNull(processingDispatcher); this.auditService=Objects.requireNonNull(auditService);
        this.incompleteVisibility=incompleteVisibility==null?Duration.ofMinutes(15):incompleteVisibility;
        this.staleClaimAfter=staleClaimAfter==null?Duration.ofMinutes(5):staleClaimAfter;
    }

    /** Task 0057: the same service on the word of the licence. Without it (tests of the folder itself) nothing is refused. */
    public WatchedFolderIntakeService withLicence(com.securedoc.platform.application.licensing.IntakeLicence licence) {
        this.licence = Objects.requireNonNull(licence);
        return this;
    }

    /** Task 0102: the readable-PDF check every listed file passes before a case is made. Without it the upload checks alone. */
    private PdfIntakeValidationPort fileCheck;
    /** Task 0102: hides a half-made case from the dashboard. Without it a refused drop's case is only cancelled. */
    private PackageDashboardVisibilityPort dashboardVisibility;

    private com.securedoc.platform.domain.document.FileSizeLimit fileSizeLimit = com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT;

    /** The installation's file size limit; a folder file above it is refused before it is read. Without it, the default. */
    public WatchedFolderIntakeService withFileSizeLimit(com.securedoc.platform.domain.document.FileSizeLimit limit) {
        this.fileSizeLimit = Objects.requireNonNull(limit);
        return this;
    }

    private com.securedoc.platform.application.port.out.FileScanPort fileScan =
            com.securedoc.platform.application.port.out.FileScanPort.OFF;

    private com.securedoc.platform.application.port.out.WorkCopyPort workCopies;

    /** Work copies: each file of a drop is read from the folder once, and checked, scanned and stored from its copy. */
    public WatchedFolderIntakeService withWorkCopies(com.securedoc.platform.application.port.out.WorkCopyPort copies) {
        this.workCopies = copies;
        return this;
    }

    /** The installation's antivirus, run by the intake gate on every file of a drop before its case is made. */
    public WatchedFolderIntakeService withFileScan(com.securedoc.platform.application.port.out.FileScanPort scan) {
        this.fileScan = Objects.requireNonNull(scan);
        return this;
    }

    /** Task 0102: a drop is all or nothing; every listed file is checked before the case is made. */
    public WatchedFolderIntakeService withFileCheck(PdfIntakeValidationPort fileCheck) {
        this.fileCheck = Objects.requireNonNull(fileCheck);
        return this;
    }

    /** Task 0102: a case a refused drop left half-made is closed out of the dashboard, kept in reports. */
    /** Task 0154: a cancelled case is closed like a rejected one (its files follow the keep settings from the cancel). */
    private com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases;

    public WatchedFolderIntakeService withCancelledCases(com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases) {
        this.cancelledCases = java.util.Objects.requireNonNull(cancelledCases);
        return this;
    }

    private void closedByCancel(DocumentPackage pkg, com.securedoc.platform.domain.identity.ActorId actor,
                                CorrelationId correlationId) {
        if (cancelledCases != null) cancelledCases.cancelled(pkg.id(), pkg.tenantId(), actor, correlationId);
    }

    public WatchedFolderIntakeService withDashboardVisibility(PackageDashboardVisibilityPort dashboardVisibility) {
        this.dashboardVisibility = Objects.requireNonNull(dashboardVisibility);
        return this;
    }

    /**
     * Task 0104: a drop for a contract that has an open case joins it as its next batch (only new documents and new
     * versions are processed; exact copies are recorded and skipped). Without it every drop makes its own case, as
     * before. {@code recordFor} gives the case-field record a drop's case fields resolve to (refusing a conflict, as a
     * new case would).
     */
    public WatchedFolderIntakeService withBatches(com.securedoc.platform.application.intake.batch.CaseBatchIntake batches,
            java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId, Map<String, String>, java.util.UUID> recordFor) {
        this.batches = Objects.requireNonNull(batches);
        this.recordFor = Objects.requireNonNull(recordFor);
        return this;
    }

    /** As above, with the contract's keyed fingerprints, so a drop still finds a case whose values were erased. */
    public WatchedFolderIntakeService withBatches(com.securedoc.platform.application.intake.batch.CaseBatchIntake batches,
            java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId, Map<String, String>, java.util.UUID> recordFor,
            java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId, Map<String, String>, List<String>> contractKeys) {
        withBatches(batches, recordFor);
        this.contractKeys = Objects.requireNonNull(contractKeys);
        return this;
    }

    private java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId, Map<String, String>, List<String>>
            contractKeys = (tenant, fields) -> List.of();

    private com.securedoc.platform.application.intake.batch.CaseBatchIntake batches;
    private java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId, Map<String, String>, java.util.UUID>
            recordFor;

    /** Task 0223: without the setting, duplicates are refused as before 0223. */
    private java.util.function.Predicate<com.securedoc.platform.domain.identity.TenantId> acceptsDuplicates = tenant -> false;

    /**
     * Task 0223 (owner 5 Dec): the entity's "Accept duplicate documents". On: every drop is its own new case. It never
     * joins the contract's open case, and files received before are neither skipped nor refused. Off: as before 0223.
     * In both, the same drop seen again (the same folder with the same content, as when the folder leaves or copies an
     * accepted drop in place) is recorded as a duplicate once and makes no case.
     */
    public WatchedFolderIntakeService withDuplicateSetting(
            java.util.function.Predicate<com.securedoc.platform.domain.identity.TenantId> acceptsDuplicates) {
        this.acceptsDuplicates = Objects.requireNonNull(acceptsDuplicates);
        return this;
    }

    /** Task 0227: without the setting, a drop seen again under its name is a duplicate, as before 0227. */
    private java.util.function.Predicate<com.securedoc.platform.domain.identity.TenantId> acceptsRepeatedNames = tenant -> false;

    /**
     * Task 0227 (owner 5 Dec): the entity's "Accept a drop folder name used before". On, with Accept duplicate documents
     * on too: a drop with the same name and files as the latest record for that name is a new case when that record was
     * accepted and its folder was moved out of the incoming root. Anything else (left, copied, a failed or unknown move,
     * a duplicate record, either setting off) is a duplicate, as before 0227: a folder still in the root never makes a
     * case on every scan.
     */
    public WatchedFolderIntakeService withRepeatedNameSetting(
            java.util.function.Predicate<com.securedoc.platform.domain.identity.TenantId> acceptsRepeatedNames) {
        this.acceptsRepeatedNames = Objects.requireNonNull(acceptsRepeatedNames);
        return this;
    }

    /** Task 0227: the drop is the same name and files dropped again on purpose, after its earlier drop moved away. */
    private boolean repeatedArrival(com.securedoc.platform.domain.identity.TenantId tenant, IntakeObservation prior) {
        return prior.status() == IntakeObservationStatus.ACCEPTED
                && prior.folderDisposition() == FolderDisposition.MOVED
                && acceptsDuplicates.test(tenant) && acceptsRepeatedNames.test(tenant);
    }

    /**
     * Task 0223: the case's intake fingerprint. Off: the drop's content fingerprint, as before. On: that and the drop's
     * reference, so the same files in another drop make another case (the fingerprint is unique per entity), while the
     * same drop, retried after a crash, still finds its own half-made case.
     */
    private String caseFingerprint(com.securedoc.platform.domain.identity.TenantId tenant, WatchedFolderCandidate candidate,
                                   String fingerprint, IntakeObservation repeatOf) {
        if (fingerprint == null || !acceptsDuplicates.test(tenant)) return fingerprint;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, fingerprint);
            update(digest, "drop=" + dropReference(candidate));
            // Task 0227: a repeated drop is its own case, apart from the earlier drop's; a retry after a crash finds it
            // again, as the earlier record stays the latest until this drop's own is written.
            if (repeatOf != null) update(digest, "after=" + repeatOf.id());
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Task 0067: the same service, taking less while the queue is long and nothing while space is short. */
    public WatchedFolderIntakeService withGate(com.securedoc.platform.application.intake.IntakeGate gate) {
        this.gate = Objects.requireNonNull(gate);
        return this;
    }

    public com.securedoc.platform.application.intake.IntakeGate gate() {
        return gate;
    }

    /** Task 0057: why the folder is not read now; empty when it is. */
    public Optional<LicenseEnforcementException> licenceRefusal(com.securedoc.platform.domain.identity.TenantId tenantId) {
        return licence == null ? Optional.empty() : licence.refusal(tenantId);
    }

    /** Task 0057: as {@link #licenceRefusal}, recorded and thrown (a scan a person asked for). */
    public void requireLicence(AuthenticatedPrincipal principal, CorrelationId correlationId) {
        if (licence != null) licence.requireIntake(principal.tenantId(), principal.actorId(), correlationId);
    }

    @Override
    public ScanWatchedFolderResult scan(AuthenticatedPrincipal principal, CorrelationId correlationId) {
        return scan(principal, correlationId, WatchedFolderScanLease.singleNode());
    }

    public ScanWatchedFolderResult scan(AuthenticatedPrincipal principal,
                                        CorrelationId correlationId,
                                        WatchedFolderScanLease scanLease) {
        Objects.requireNonNull(scanLease, "scanLease");
        // Task 0057: with intake stopped by the licence no drop is claimed, moved or recorded; each waits where it is.
        Optional<LicenseEnforcementException> stopped = licenceRefusal(principal.tenantId());
        if (stopped.isPresent()) throw stopped.get();
        if (!leaseIsCurrent(scanLease)) return new ScanWatchedFolderResult(0, 0, 0, 0, 0);
        sourcePort.recoverStaleClaims(scanLease, staleClaimAfter, authoritativeNow(scanLease));
        List<WatchedFolderCandidate> candidates = sourcePort.discover();
        int waiting=0, accepted=0, rejected=0, duplicates=0;
        // Task 0067: while the queue is long, a check takes a few drops; the others stay where they are.
        int left = gate.slowdown() == 1 ? Integer.MAX_VALUE : gate.share(DROPS_PER_CHECK);
        for (WatchedFolderCandidate discovered : candidates) {
            if (!discovered.triggerPresent()) {
                waiting++;
                recordWaiting(principal, discovered, correlationId);
                continue;
            }

            if (!leaseIsCurrent(scanLease) || licenceRefusal(principal.tenantId()).isPresent()) break;
            if (left-- <= 0 || gate.full()) break;

            Optional<WatchedFolderCandidate> claimed = sourcePort.claim(
                    discovered.sourceReference(), scanLease, authoritativeNow(scanLease));
            if (claimed.isEmpty()) continue;
            WatchedFolderCandidate candidate = claimed.get();

            if (!candidate.manifestValid()) {
                rejected++;
                reject(principal,candidate,
                        candidate.rejectionCode()==null?IntakeRejectionCode.MALFORMED_TRIGGER:candidate.rejectionCode(),
                        null,correlationId,scanLease,null);
                continue;
            }

            // The installation's size limit, from each file's size alone, before anything reads a file (the
            // fingerprint below hashes every file).
            com.securedoc.platform.application.exception.ValidationException tooLarge = tooLarge(candidate);
            if (tooLarge != null) {
                rejected++;
                reject(principal, candidate, IntakeFailure.rejectionCodeOf(tooLarge), null, correlationId, scanLease,
                        IntakeFailure.of(tooLarge));
                continue;
            }

            String fingerprint;
            try {
                fingerprint = fingerprint(principal, candidate);
            } catch (Exception e) {
                // The drop could not be read while hashing: a real I/O fault. The type is kept, never the message.
                rejected++;
                reject(principal,candidate,IntakeRejectionCode.SOURCE_IO_ERROR,null,correlationId,scanLease,
                        new IntakeFailure("SOURCE_IO_ERROR", e.getClass().getSimpleName()));
                continue;
            }

            Optional<IntakeObservation> prior = priorObservation(principal, candidate);
            boolean sameDrop = prior.isPresent() && fingerprint.equals(prior.get().fingerprint());
            IntakeObservation repeatOf = sameDrop && repeatedArrival(principal.tenantId(), prior.get()) ? prior.get() : null;
            if (repeatOf != null) {
                log.info("WATCHED_FOLDER_DROP_REPEATED_NAME drop={}", dropReference(candidate));
            } else if (sameDrop
                    && (prior.get().status() == IntakeObservationStatus.ACCEPTED
                        || prior.get().status() == IntakeObservationStatus.DUPLICATE)) {
                if (!leaseStillCurrent(scanLease)) continue;
                duplicates++;
                // Task 0023 C2/#41: the same content was taken in before. Record it once (a drop left in place is
                // seen again on every scan, and is not recorded again while its latest record is this duplicate).
                IntakeObservation recorded = null;
                if (prior.get().status() == IntakeObservationStatus.ACCEPTED) {
                    recorded = record(principal,candidate,IntakeObservationStatus.DUPLICATE,
                            IntakeRejectionCode.DUPLICATE_INTAKE,fingerprint,prior.get().packageId(),correlationId,null);
                }
                applyDispositionBestEffort(candidate.sourceReference(), IntakeDisposition.DUPLICATE, scanLease, recorded);
                continue;
            }

            PackageId packageId;
            String caseFingerprint = caseFingerprint(principal.tenantId(), candidate, fingerprint, repeatOf);
            try {
                packageId = resolveCreateOrResume(principal, candidate, fingerprint, caseFingerprint, repeatOf != null,
                        correlationId, scanLease);
                requireCurrentLease(scanLease);
            } catch (CaseBusyException busy) {
                // Task 0104: the contract's case is processing or in Review: the drop goes back to wait for its turn,
                // untouched and unrecorded; a later scan takes it once the running batch is delivered.
                waiting++;
                log.info("WATCHED_FOLDER_DROP_WAITS_FOR_CASE drop={}", dropReference(candidate));
                try {
                    sourcePort.release(candidate.sourceReference(), scanLease);
                } catch (RuntimeException releaseFailure) {
                    log.warn("WATCHED_FOLDER_RELEASE_FAILED drop={} exceptionType={}", dropReference(candidate),
                            releaseFailure.getClass().getSimpleName());
                }
                continue;
            } catch (DuplicateCandidateException duplicate) {
                if (!leaseStillCurrent(scanLease)) continue;
                duplicates++;
                IntakeObservation recorded = record(principal,candidate,IntakeObservationStatus.DUPLICATE,
                        IntakeRejectionCode.DUPLICATE_INTAKE,fingerprint,duplicate.caseId,correlationId,null);
                applyDispositionBestEffort(candidate.sourceReference(), IntakeDisposition.DUPLICATE, scanLease, recorded);
                continue;
            } catch (LicenseEnforcementException stoppedMeanwhile) {
                // Task 0057: the licence stopped intake while this drop was being taken in. It is not refused: the claim
                // is left, so a later scan recovers it and goes on with the case it made, if it made one.
                log.warn("WATCHED_FOLDER_DROP_LEFT_FOR_LATER reasonCode={}", stoppedMeanwhile.errorCode());
                break;
            } catch (LostScanLeaseException lostLease) {
                // Do not terminally dispose a candidate after losing the distributed generation.
                // The next owner will recover the claim and resume the persisted package.
                continue;
            } catch (RuntimeException e) {
                if (!leaseStillCurrent(scanLease)) continue;
                if (e instanceof com.securedoc.platform.application.exception.TechnicalDependencyException waits
                        && (waits.failureCode() == com.securedoc.platform.application.exception.TechnicalFailureCode.STORAGE_NODES_SETTLING
                        || waits.failureCode() == com.securedoc.platform.application.exception.TechnicalFailureCode.ANTIVIRUS_UNAVAILABLE)) {
                    // Task 0125: a server stopped a moment ago and still counts: the drop goes back, untouched, and a
                    // later scan takes it (its half-made case is resumed by its fingerprint). Not a refusal.
                    // The same when the antivirus did not answer: never taken in unscanned, never refused for it.
                    waiting++;
                    boolean antivirus = waits.failureCode()
                            == com.securedoc.platform.application.exception.TechnicalFailureCode.ANTIVIRUS_UNAVAILABLE;
                    log.info(antivirus ? "WATCHED_FOLDER_DROP_WAITS_FOR_ANTIVIRUS drop={} code=LV-SYS-019"
                            : "WATCHED_FOLDER_DROP_WAITS_FOR_STORAGE drop={} code=LV-SYS-016", dropReference(candidate));
                    try {
                        sourcePort.release(candidate.sourceReference(), scanLease);
                    } catch (RuntimeException releaseFailure) {
                        log.warn("WATCHED_FOLDER_RELEASE_FAILED drop={} exceptionType={}", dropReference(candidate),
                                releaseFailure.getClass().getSimpleName());
                    }
                    continue;
                }
                rejected++;
                // Task 0023 C2: the real reason (identifier, licence, capability, inactive tenant, storage, file, ...).
                boolean recoveryConflict = e instanceof RecoveryConflictException;
                IntakeRejectionCode reason = recoveryConflict
                        ? IntakeRejectionCode.RECOVERY_CONFLICT : IntakeFailure.rejectionCodeOf(e);
                IntakeFailure cause = recoveryConflict
                        ? new IntakeFailure(IntakeRejectionCode.RECOVERY_CONFLICT.name(), e.getClass().getSimpleName())
                        : IntakeFailure.of(e);
                // Task 0102: before the refusal is recorded and the folder moved, so a crash in between retries both.
                closeHalfMadeCase(principal, candidate, caseFingerprint, reason, correlationId);
                reject(principal,candidate,reason,fingerprint,correlationId,scanLease,cause);
                continue;
            }

            IntakeObservation recorded =
                    record(principal,candidate,IntakeObservationStatus.ACCEPTED,null,fingerprint,packageId,correlationId,null);
            accepted++;
            applyDispositionBestEffort(candidate.sourceReference(), IntakeDisposition.ACCEPTED, scanLease, recorded);
            triggerProcessingIfSubmitted(packageId, principal, correlationId);
        }
        return new ScanWatchedFolderResult(candidates.size(),waiting,accepted,rejected,duplicates);
    }

    private PackageId resolveCreateOrResume(AuthenticatedPrincipal principal,
                                            WatchedFolderCandidate candidate,
                                            String contentFingerprint,
                                            String fingerprint,
                                            boolean repeatedName,
                                            CorrelationId correlationId,
                                            WatchedFolderScanLease scanLease) {
        Optional<DocumentPackage> existing = packageRepository.findByTenantIdAndIntakeFingerprint(
                principal.tenantId(), fingerprint);
        boolean newArrival = !fingerprint.equals(contentFingerprint);
        if (newArrival && existing.isEmpty() && !repeatedName) {
            // Task 0223: a case this drop half-made before the setting was switched on is still its own. Task 0227: not
            // for a drop repeated under its name, whose earlier case (found by the same files) is never its own.
            existing = packageRepository.findByTenantIdAndIntakeFingerprint(principal.tenantId(), contentFingerprint)
                    .filter(p -> sameWatchedSource(p, candidate));
        }
        if (existing.isPresent() && sameWatchedSource(existing.get(), candidate)) {
            return resumeExisting(principal, candidate, existing.get(), correlationId, scanLease);
        }
        // Task 0104: the contract has an open case: this drop is its next batch (also a resend of the same files, whose
        // copies are recorded and skipped), never a new case and never refused. Task 0223: not while the entity accepts
        // duplicates; then every drop is its own case.
        Optional<PackageId> joined = newArrival ? Optional.empty() : joinOpenCase(principal, candidate, correlationId, scanLease);
        if (joined.isPresent()) return joined.get();
        if (existing.isPresent()) {
            return resumeExisting(principal, candidate, existing.get(), correlationId, scanLease);
        }

        // Task 0038: a drop with more files than a case holds is refused before a case is made.
        if (candidate.documents().size() > CaseLimits.MAX_FILES_PER_CASE) {
            throw new com.securedoc.platform.application.exception.ValidationException(
                    com.securedoc.platform.domain.error.LvErrorCode.INT_029, "The folder drop has more than "
                    + CaseLimits.MAX_FILES_PER_CASE + " files");
        }
        // Every listed file must be one the case can take, or no case is made (all or nothing). The files come back marked,
        // so their upload does not check or scan them again.
        WatchedFolderCandidate checked = checkEveryFile(principal, candidate, correlationId);
        try {
            return createAndTake(principal, candidate, checked, fingerprint, correlationId, scanLease);
        } finally {
            closeWorkCopies(checked);
        }
    }

    private PackageId createAndTake(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate,
                                    WatchedFolderCandidate checked, String fingerprint, CorrelationId correlationId,
                                    WatchedFolderScanLease scanLease) {
        requireCurrentLease(scanLease);
        PackageId createdPackageId;
        try {
            createdPackageId = createPackageUseCase.execute(
                    CreatePackageCommand.watchedFolder(candidate.businessIdentifiers(), candidate.metadata(), fingerprint,
                            dropReference(candidate), correlationId,
                            // Task 0293: the level the folder's trigger file gave, else the folder's own.
                            com.securedoc.platform.domain.document.SensitivityLevel.Received.of(
                                    candidate.level() != null ? candidate.level()
                                            : folderSensitivityLevel.apply(principal.tenantId())))
                            .withPriority(candidate.priority(), prioritySource(
                                    folderKey)), principal).packageId();
        } catch (RuntimeException createFailure) {
            // A competing transaction may have won the unique fingerprint insert after our pre-check.
            // Re-read and classify the winner rather than translating the race to SOURCE_IO_ERROR.
            Optional<DocumentPackage> winner = packageRepository.findByTenantIdAndIntakeFingerprint(
                    principal.tenantId(), fingerprint);
            if (winner.isPresent()) {
                return resumeExisting(principal, checked, winner.get(), correlationId, scanLease);
            }
            throw createFailure;
        }

        DocumentPackage created = packageRepository.findByIdAndTenantId(createdPackageId, principal.tenantId())
                .orElseThrow(() -> new IllegalStateException("Created watched-folder package is not readable"));
        return resumeExisting(principal, checked, created, correlationId, scanLease);
    }

    /**
     * Task 0104: joins the drop to its contract's open case as the next batch. Empty when batches are off or the contract
     * has no open case (a new case is made, as before). A case busy with another batch makes the drop wait
     * ({@link CaseBusyException}); the drop's files are checked first, as for a new case (all or nothing).
     */
    private Optional<PackageId> joinOpenCase(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate,
                                             CorrelationId correlationId, WatchedFolderScanLease scanLease) {
        if (batches == null || recordFor == null) return Optional.empty();
        var contract = new com.securedoc.platform.application.intake.batch.CaseBatchIntake.Contract(
                recordFor.apply(principal.tenantId(), candidate.businessIdentifiers()),
                contractKeys.apply(principal.tenantId(), candidate.businessIdentifiers()));
        Optional<DocumentPackage> open = batches.openCase(principal.tenantId(), contract, prioritySource(folderKey));
        if (open.isEmpty()) return Optional.empty();
        WatchedFolderCandidate drop = candidate;
        if (!com.securedoc.platform.application.intake.batch.CaseBatchIntake.busy(open.get())) {
            if (candidate.documents().size() > CaseLimits.MAX_FILES_PER_CASE) {
                throw new com.securedoc.platform.application.exception.ValidationException(
                        com.securedoc.platform.domain.error.LvErrorCode.INT_029, "The folder drop has more than "
                        + CaseLimits.MAX_FILES_PER_CASE + " files");
            }
            drop = checkEveryFile(principal, candidate, correlationId);
        }
        try {
            return joinChecked(principal, candidate, drop, open.get(), correlationId, scanLease, contract);
        } finally {
            if (drop != candidate) closeWorkCopies(drop);
        }
    }

    private Optional<PackageId> joinChecked(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate,
                                            WatchedFolderCandidate drop, DocumentPackage open,
                                            CorrelationId correlationId, WatchedFolderScanLease scanLease,
                                            com.securedoc.platform.application.intake.batch.CaseBatchIntake.Contract contract) {
        requireCurrentLease(scanLease);
        var files = drop.documents().stream()
                .map(d -> new com.securedoc.platform.application.intake.batch.CaseBatchIntake.IncomingFile(
                        d.fileName(), d.mimeType(), d.content(), d.sourceDocumentId(), d.replaces()))
                .toList();
        var result = batches.join(principal, open, "WATCHED_FOLDER", files, correlationId, contract);
        if (result.kind() == com.securedoc.platform.application.intake.batch.CaseBatchIntake.Kind.BUSY) {
            throw new CaseBusyException();
        }
        if (result.kind() == com.securedoc.platform.application.intake.batch.CaseBatchIntake.Kind.ALL_COPIES) {
            // Owner 2026-11-28: every file was received before (also months ago, after its files were deleted): the
            // existing "already received" path (LV-INT-017), counted where duplicates are counted.
            log.info("WATCHED_FOLDER_DROP_ALL_COPIES drop={} packageId={} files={}", dropReference(candidate),
                    result.packageId(), result.skipped());
            throw new DuplicateCandidateException(result.packageId());
        }
        log.info("WATCHED_FOLDER_DROP_JOINED_CASE drop={} packageId={} batch={} processed={} skipped={}",
                dropReference(candidate), result.packageId(), result.batchNumber(), result.processed(), result.skipped());
        return Optional.of(result.packageId());
    }

    private PackageId resumeExisting(AuthenticatedPrincipal principal,
                                     WatchedFolderCandidate candidate,
                                     DocumentPackage existing,
                                     CorrelationId correlationId,
                                     WatchedFolderScanLease scanLease) {
        if (!sameWatchedSource(existing, candidate)) {
            throw new DuplicateCandidateException();
        }

        List<CandidateDocument> expected = candidateDocuments(candidate);
        DocumentPackage current = existing;

        if (current.status() == PackageStatus.CREATED) {
            List<WatchedFolderDocument> missing = missingDocumentsOrThrow(current, expected);
            for (WatchedFolderDocument document : missing) {
                requireCurrentLease(scanLease);
                var uploaded = uploadDocumentUseCase.execute(UploadDocumentCommand.of(current.id(), document.fileName(),
                        document.mimeType(), document.content(), correlationId,
                        // Every file gets the folder's level, which the case already holds (so a resumed drop never mixes levels).
                        current.sensitivityLevel()), principal);
                // Task 0104: the sender's own id for the file, so a later drop can name it.
                if (batches != null && uploaded != null && document.sourceDocumentId() != null) {
                    batches.rememberSourceDocumentId(principal.tenantId(), uploaded.documentId(), document.sourceDocumentId());
                }
            }

            current = packageRepository.findByIdAndTenantId(current.id(), principal.tenantId())
                    .orElseThrow(() -> new IllegalStateException("Recovered watched-folder package disappeared"));
            assertExactDocumentSet(current, expected);

            if (current.status() == PackageStatus.CREATED) {
                requireCurrentLease(scanLease);
                try {
                    submitPackageUseCase.execute(SubmitPackageCommand.of(current.id(), correlationId), principal);
                } catch (RuntimeException submitFailure) {
                    DocumentPackage after = packageRepository.findByIdAndTenantId(current.id(), principal.tenantId())
                            .orElseThrow(() -> submitFailure);
                    if (after.status() == PackageStatus.CREATED) throw submitFailure;
                    assertExactDocumentSet(after, expected);
                }
            }
        } else {
            // Recovery after submit but before observation/disposition is an accepted original intake,
            // not a duplicate. Verify it is complete before finalizing the source.
            assertExactDocumentSet(current, expected);
        }
        return current.id();
    }

    /** LV-INT-004 for the first file above the installation's size limit, judged by its size alone; else null. */
    private com.securedoc.platform.application.exception.ValidationException tooLarge(WatchedFolderCandidate candidate) {
        for (WatchedFolderDocument document : candidate.documents()) {
            if (fileSizeLimit.refuses(document.content().contentLength())) {
                return new com.securedoc.platform.application.exception.ValidationException(
                        com.securedoc.platform.domain.error.LvErrorCode.INT_004,
                        "The file is larger than " + fileSizeLimit.shown());
            }
        }
        return null;
    }

    /**
     * Every file of the drop passes the intake gate (a PDF, not empty, within the size limit, a PDF the server
     * can open with no password, at most {@link CaseLimits#MAX_PAGES_PER_FILE} pages, then the installation's antivirus)
     * before the case exists. The first failure is thrown as the upload would throw it, so the refusal keeps the same LV
     * code; the antivirus not answering makes the drop wait. Returns the drop with its files marked, so their upload does
     * not check or scan them again.
     */
    private WatchedFolderCandidate checkEveryFile(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate,
                                                  CorrelationId correlationId) {
        // The size limit first (a drop resumed or joined is checked here too): a file above it is never read.
        com.securedoc.platform.application.exception.ValidationException tooLarge = tooLarge(candidate);
        if (tooLarge != null) throw tooLarge;
        if (fileCheck == null) return candidate;
        var gate = new com.securedoc.platform.application.intake.accept.IntakeAcceptGate(fileCheck, fileSizeLimit, fileScan,
                auditService).withWorkCopies(workCopies);
        // A virus found is recorded against the drop: there is no case yet. The drop's reference, never a file's name.
        var who = new com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Audit(principal.tenantId(),
                principal.actorId(), "WatchedFolderDrop", dropReference(candidate), correlationId);
        List<WatchedFolderDocument> marked = new java.util.ArrayList<>(candidate.documents().size());
        try {
            for (WatchedFolderDocument document : candidate.documents()) {
                var checked = gate.check(com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source.FOLDER,
                        document.mimeType(), document.content(), null,
                        com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits.NONE, who);
                marked.add(new WatchedFolderDocument(document.fileName(), document.mimeType(), checked,
                        document.sourceDocumentId(), document.replaces()));
            }
        } catch (RuntimeException e) {
            closeWorkCopies(marked); // the files checked before the one refused
            throw e;
        }
        return candidate.withDocuments(marked);
    }

    /** Deletes the work copies of a drop's checked files, once the drop is taken in or refused. */
    private static void closeWorkCopies(WatchedFolderCandidate drop) {
        closeWorkCopies(drop.documents());
    }

    private static void closeWorkCopies(List<WatchedFolderDocument> documents) {
        for (WatchedFolderDocument document : documents) {
            if (document.content() instanceof com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked c) {
                c.close();
            }
        }
    }

    /**
     * Task 0102: a refused drop leaves no case. One it made before the refusal (a file that failed during upload, a crash
     * between making the case and taking its files) is still CREATED: it is hidden from the dashboard first, then
     * cancelled, both repeatable, so a crash between the two is finished by the retry of the claimed drop. Kept for reports.
     */
    private void closeHalfMadeCase(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate, String fingerprint,
                                   IntakeRejectionCode reason, CorrelationId correlationId) {
        if (fingerprint == null) return;
        try {
            Optional<DocumentPackage> made = packageRepository.findByTenantIdAndIntakeFingerprint(principal.tenantId(), fingerprint)
                    .filter(p -> p.status() == PackageStatus.CREATED && sameWatchedSource(p, candidate));
            if (made.isEmpty()) return;
            DocumentPackage halfMade = made.get();
            if (dashboardVisibility != null) {
                dashboardVisibility.hide(halfMade.id(), principal.tenantId(), principal.actorId(), Instant.now());
            }
            halfMade.cancel();
            packageRepository.save(halfMade);
            closedByCancel(halfMade, principal.actorId(), correlationId);
            auditService.recordSuccess(principal.tenantId(), principal.actorId(), AuditAction.PACKAGE_CANCELLED,
                    "DocumentPackage", halfMade.id().toString(), halfMade.id(), correlationId,
                    "Refused at intake: reasonCode=" + reason + ", drop=" + dropReference(candidate));
        } catch (RuntimeException closeFailure) {
            // The refusal is still recorded; the case stays CREATED and the upgrade step's rule finds it.
            log.warn("WATCHED_FOLDER_HALF_MADE_CASE_NOT_CLOSED drop={} exceptionType={}", dropReference(candidate),
                    closeFailure.getClass().getSimpleName());
        }
    }

    private boolean sameWatchedSource(DocumentPackage existing, WatchedFolderCandidate candidate) {
        // A case made before task 0023 holds the drop folder's own name; later cases hold the drop reference.
        return existing.packageType() == PackageType.FOLDER_INTAKE
                && existing.sourceReference()
                        .filter(ref -> ref.equals(dropReference(candidate)) || ref.equals(candidate.sourceReference()))
                        .isPresent();
    }

    /** Task 0023 B3: the folder key plus a short hash of the drop folder name; the name itself is never stored. */
    private String dropReference(WatchedFolderCandidate candidate) {
        return WatchedFolderDropReference.of(folderKey, candidate.sourceReference()); // 0274: the folder's own key
    }

    /** The drop's latest observation; one recorded before task 0023 is found under the drop folder's own name. */
    private Optional<IntakeObservation> priorObservation(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate) {
        Optional<IntakeObservation> current = observationRepository.findByTenantAndSource(
                principal.tenantId(), dropReference(candidate));
        return current.isPresent() ? current
                : observationRepository.findByTenantAndSource(principal.tenantId(), candidate.sourceReference());
    }

    private List<WatchedFolderDocument> missingDocumentsOrThrow(DocumentPackage existing,
                                                                 List<CandidateDocument> expected) {
        Map<DocumentSignature,Integer> remaining = signatureCounts(expected.stream()
                .map(CandidateDocument::signature).toList());
        for (Document document : existing.documents()) {
            DocumentSignature persisted = persistedSignature(document);
            Integer count = remaining.get(persisted);
            if (count == null || count == 0) {
                throw new RecoveryConflictException("Persisted watched-folder document does not match recovered source");
            }
            if (count == 1) remaining.remove(persisted); else remaining.put(persisted, count - 1);
        }

        List<WatchedFolderDocument> missing = new ArrayList<>();
        Map<DocumentSignature,Integer> availablePersisted = signatureCounts(existing.documents().stream()
                .map(this::persistedSignature).toList());
        for (CandidateDocument candidate : expected) {
            int count = availablePersisted.getOrDefault(candidate.signature(), 0);
            if (count > 0) {
                if (count == 1) availablePersisted.remove(candidate.signature());
                else availablePersisted.put(candidate.signature(), count - 1);
            } else {
                missing.add(candidate.document());
            }
        }
        return missing;
    }

    private void assertExactDocumentSet(DocumentPackage existing, List<CandidateDocument> expected) {
        Map<DocumentSignature,Integer> expectedCounts = signatureCounts(expected.stream()
                .map(CandidateDocument::signature).toList());
        Map<DocumentSignature,Integer> actualCounts = signatureCounts(existing.documents().stream()
                .map(this::persistedSignature).toList());
        if (!expectedCounts.equals(actualCounts)) {
            throw new RecoveryConflictException("Recovered watched-folder package document set is incomplete or conflicting");
        }
    }

    private Map<DocumentSignature,Integer> signatureCounts(List<DocumentSignature> signatures) {
        Map<DocumentSignature,Integer> counts = new HashMap<>();
        for (DocumentSignature signature : signatures) counts.merge(signature, 1, Integer::sum);
        return counts;
    }

    private List<CandidateDocument> candidateDocuments(WatchedFolderCandidate candidate) {
        List<CandidateDocument> result = new ArrayList<>();
        for (WatchedFolderDocument document : candidate.documents()) {
            result.add(new CandidateDocument(document, candidateSignature(document)));
        }
        return result;
    }

    private DocumentSignature candidateSignature(WatchedFolderDocument document) {
        return new DocumentSignature(document.fileName(), document.mimeType(), document.content().contentLength(),
                sha256(document.content()));
    }

    private DocumentSignature persistedSignature(Document document) {
        if (!"SHA-256".equalsIgnoreCase(document.checksum().algorithm())) {
            throw new RecoveryConflictException("Recovered watched-folder document uses an unsupported checksum algorithm");
        }
        return new DocumentSignature(document.fileName().value(), document.mimeType().value(), document.sizeBytes(),
                document.checksum().value().toLowerCase(Locale.ROOT));
    }

    private String sha256(UploadContent content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = content.openStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) >= 0) if (n > 0) digest.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception e) {
            throw new RecoveryConflictException("Unable to verify recovered watched-folder document", e);
        }
    }

    private void triggerProcessingIfSubmitted(PackageId packageId,
                                              AuthenticatedPrincipal principal,
                                              CorrelationId correlationId) {
        try {
            Optional<DocumentPackage> current = packageRepository.findByIdAndTenantId(packageId, principal.tenantId());
            if (current.isEmpty() || current.get().status() != PackageStatus.SUBMITTED) return;
            processingDispatcher.dispatch(TriggerPackageProcessingCommand.of(packageId, principal.tenantId(),
                    principal.actorId(), correlationId));
        } catch (RuntimeException dispatchFailure) {
            // Processing owns its technical failure state; do not rewrite an accepted intake as rejected.
            log.warn("WATCHED_FOLDER_DISPATCH_FAILED packageId={} reasonCode=DISPATCH_FAILED exceptionType={}",
                    packageId, dispatchFailure.getClass().getSimpleName());
        }
    }

    private boolean leaseIsCurrent(WatchedFolderScanLease scanLease) {
        if (scanLease.fencingToken() == 0L) return true;
        return leasePort.isCurrent(scanLease.leaseName(), scanLease.ownerId(), scanLease.fencingToken());
    }

    private boolean leaseStillCurrent(WatchedFolderScanLease scanLease) {
        if (scanLease.fencingToken() == 0L) return true;
        try {
            return leasePort.isCurrent(scanLease.leaseName(), scanLease.ownerId(), scanLease.fencingToken());
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private void requireCurrentLease(WatchedFolderScanLease scanLease) {
        if (scanLease.fencingToken() == 0L) return;
        try {
            if (!leasePort.isCurrent(scanLease.leaseName(), scanLease.ownerId(), scanLease.fencingToken())) {
                throw new LostScanLeaseException();
            }
        } catch (LostScanLeaseException e) {
            throw e;
        } catch (RuntimeException unavailable) {
            throw new LostScanLeaseException();
        }
    }

    private Instant authoritativeNow(WatchedFolderScanLease scanLease) {
        if (scanLease.fencingToken() == 0L) return Instant.now();
        try {
            return leasePort.currentTime();
        } catch (RuntimeException unavailable) {
            throw new LostScanLeaseException();
        }
    }

    @Override
    public List<IntakeObservation> listVisible(AuthenticatedPrincipal principal, int limit) {
        Instant now=Instant.now();
        return observationRepository.findRecentByTenant(principal.tenantId(),limit).stream()
                .filter(o -> o.status()!=IntakeObservationStatus.WAITING_FOR_TRIGGER || !now.isBefore(o.visibleAfter()))
                .toList();
    }

    private void recordWaiting(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate, CorrelationId cid) {
        Optional<IntakeObservation> existing=priorObservation(principal,candidate);
        if(existing.isPresent() && existing.get().status()==IntakeObservationStatus.WAITING_FOR_TRIGGER) return;
        Instant now=Instant.now();
        UUID id=UUID.randomUUID();
        Instant firstSeen=now;
        IntakeObservation observation=new IntakeObservation(id,principal.tenantId(),dropReference(candidate),
                IntakeObservationStatus.WAITING_FOR_TRIGGER,null,null,null,firstSeen,firstSeen.plus(incompleteVisibility),now)
                .withTriggerMappingVersion(candidate.triggerMappingVersion());
        observationRepository.save(observation);
        auditService.recordSuccess(principal.tenantId(),principal.actorId(),AuditAction.INTAKE_WAITING_FOR_TRIGGER,
                "WatchedFolderIntake",observation.id().toString(),cid,"Watched folder observed without trigger");
    }

    private void reject(AuthenticatedPrincipal principal,
                        WatchedFolderCandidate candidate,
                        IntakeRejectionCode code,
                        String fingerprint,
                        CorrelationId cid,
                        WatchedFolderScanLease scanLease,
                        IntakeFailure cause) {
        // Logged with the drop reference, the code and the exception type only (task 0023 C2, B3).
        log.warn("WATCHED_FOLDER_DROP_REJECTED drop={} reasonCode={}{}", dropReference(candidate), code,
                cause == null ? "" : " causeCode=" + cause.code() + " exceptionType=" + cause.exceptionType());
        IntakeObservation recorded = record(principal,candidate,IntakeObservationStatus.REJECTED,code,fingerprint,null,cid,cause);
        applyDispositionBestEffort(candidate.sourceReference(), IntakeDisposition.REJECTED, scanLease, recorded);
    }

    private IntakeObservation record(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate, IntakeObservationStatus status,
                        IntakeRejectionCode code, String fingerprint, PackageId packageId, CorrelationId cid,
                        IntakeFailure cause) {
        Instant now=Instant.now();
        Optional<IntakeObservation> latest=priorObservation(principal,candidate);
        Optional<IntakeObservation> waiting=latest.filter(o -> o.status() == IntakeObservationStatus.WAITING_FOR_TRIGGER);
        Instant first=waiting.map(IntakeObservation::firstSeenAt).orElse(now);
        Instant visible=waiting.map(IntakeObservation::visibleAfter).orElse(now);
        UUID id=waiting.map(IntakeObservation::id).orElse(UUID.randomUUID());
        IntakeObservation saved = new IntakeObservation(id,principal.tenantId(),dropReference(candidate),
                status,code,fingerprint,packageId,first,visible,now)
                // Task 0293: the mapping version the drop was read with (null: the installed default).
                .withTriggerMappingVersion(candidate.triggerMappingVersion());
        observationRepository.save(saved);
        AuditAction action=switch(status){
            case ACCEPTED->AuditAction.INTAKE_ACCEPTED;
            case REJECTED->AuditAction.INTAKE_REJECTED;
            case DUPLICATE->AuditAction.INTAKE_DUPLICATE;
            default->AuditAction.INTAKE_WAITING_FOR_TRIGGER;
        };
        // Task 0025: a refusal, duplicate or wait records its LexaVault code first (the cause's own when known).
        com.securedoc.platform.domain.error.LvErrorCode lvCode = status == IntakeObservationStatus.ACCEPTED ? null
                : status == IntakeObservationStatus.WAITING_FOR_TRIGGER ? com.securedoc.platform.domain.error.LvErrorCode.INT_030
                : cause != null && cause.lvCode() != com.securedoc.platform.domain.error.LvErrorCode.SYS_001 ? cause.lvCode()
                : com.securedoc.platform.application.error.LvErrorCodes.forIntakeRejection(code);
        String detail=(lvCode==null?"":"code="+lvCode.code()+", detail="+(code==null?status:code)+", ")
                +"Intake status="+status+(code==null?"":", reasonCode="+code)
                +(cause==null?"":", causeCode="+cause.code()+", exceptionType="+cause.exceptionType())
                +", drop="+dropReference(candidate);
        auditService.recordSuccess(principal.tenantId(),principal.actorId(),action,
                "WatchedFolderIntake",id.toString(),cid,detail);
        return saved;
    }

    /**
     * Task 0227: the folder's disposition is stored on the record just written ({@code recorded}; null when none was).
     * A crash between the record and this leaves it unknown, which never counts as moved (fail closed).
     */
    private void applyDispositionBestEffort(String sourceReference,
                                            IntakeDisposition disposition,
                                            WatchedFolderScanLease scanLease,
                                            IntakeObservation recorded) {
        FolderDisposition where;
        try {
            where = sourcePort.applyDispositionReporting(sourceReference, disposition, scanLease);
        } catch (RuntimeException dispositionFailure) {
            where = FolderDisposition.FAILED;
            // Acceptance/rejection/duplicate is already durably recorded. Source post-processing failure must not
            // rewrite the business intake outcome; operational health exposes source/storage failures separately.
            log.warn("WATCHED_FOLDER_DISPOSITION_FAILED drop={} disposition={} reasonCode=DISPOSITION_FAILED exceptionType={}",
                    WatchedFolderDropReference.of(sourceReference), disposition, dispositionFailure.getClass().getSimpleName());
        }
        if (recorded == null || where == null) return;
        try {
            observationRepository.save(recorded.withFolderDisposition(where));
        } catch (RuntimeException saveFailure) {
            // The record stays without a disposition: unknown, so the drop seen again is a duplicate (fail closed).
            log.warn("WATCHED_FOLDER_DISPOSITION_NOT_RECORDED drop={} exceptionType={}",
                    WatchedFolderDropReference.of(sourceReference), saveFailure.getClass().getSimpleName());
        }
    }

    private java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId, Map<String, String>, List<Map<String, String>>>
            fieldsForDigest = (tenant, fields) -> List.of(fields);

    /** Task 0061: the case fields as they may take part in a plain digest. */
    public WatchedFolderIntakeService withCaseFields(com.securedoc.platform.application.casefields.CaseFieldService caseFields) {
        this.fieldsForDigest = caseFields::forDigest;
        return this;
    }

    /** The drop's fingerprint; after a key rotation the one by an older key when a case with it exists. */
    private String fingerprint(AuthenticatedPrincipal principal, WatchedFolderCandidate candidate) throws Exception {
        List<MessageDigest> digests = new java.util.ArrayList<>();
        for (Map<String, String> fields : fieldsForDigest.apply(principal.tenantId(), candidate.businessIdentifiers())) {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            update(digest, principal.tenantId().toString());
            fields.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(e->{update(digest,e.getKey().trim().toLowerCase(Locale.ROOT));update(digest,e.getValue().trim().toUpperCase(Locale.ROOT));});
            candidate.metadata().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(e->{update(digest,e.getKey().trim());update(digest,e.getValue().trim());});
            digests.add(digest);
        }
        for(WatchedFolderDocument doc:candidate.documents().stream().sorted(Comparator.comparing(WatchedFolderDocument::fileName)).toList()){
            for (MessageDigest digest : digests) {
                update(digest,doc.fileName()); update(digest,Long.toString(doc.content().contentLength()));
            }
            try(InputStream in=doc.content().openStream()){
                byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))>=0){if(n>0)for (MessageDigest digest : digests) digest.update(buf,0,n);}
            }
        }
        List<String> fingerprints = digests.stream().map(d -> HexFormat.of().formatHex(d.digest())).toList();
        return fingerprints.stream().skip(1).filter(f -> packageRepository
                        .findByTenantIdAndIntakeFingerprint(principal.tenantId(), f).isPresent())
                .findFirst().orElse(fingerprints.getFirst());
    }

    private static void update(MessageDigest digest,String value){
        digest.update(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        digest.update((byte)0);
    }

    private record CandidateDocument(WatchedFolderDocument document, DocumentSignature signature) {}
    private record DocumentSignature(String fileName, String mimeType, long sizeBytes, String sha256) {}

    private static final class DuplicateCandidateException extends RuntimeException {
        /** The case the drop's files were all received for before (task 0104), or null. */
        private final PackageId caseId;

        private DuplicateCandidateException() {
            this(null);
        }

        private DuplicateCandidateException(PackageId caseId) {
            this.caseId = caseId;
        }
    }
    /** Task 0104: the contract's open case is busy with another batch; the drop waits. */
    private static final class CaseBusyException extends RuntimeException {}
    private static final class LostScanLeaseException extends RuntimeException {}
    private static final class RecoveryConflictException extends RuntimeException {
        private RecoveryConflictException(String message) { super(message); }
        private RecoveryConflictException(String message, Throwable cause) { super(message, cause); }
    }

    /** Task 0274: the folder this service reads: {@code installed}, or an entity's own folder (connection:<id>). */
    private String folderKey = WatchedFolderSettingsService.INSTALLED_FOLDER;

    public String folderKey() {
        return folderKey;
    }

    /**
     * Task 0274: the same service for another folder (an entity's own watched folder): its key, its files and its level.
     * Every other setting (licence, gate, checks, batches, duplicate settings) is the same. The installed folder's service
     * is unchanged.
     */
    public WatchedFolderIntakeService forFolder(String folderKey, WatchedFolderSourcePort source,
            java.util.function.Function<com.securedoc.platform.domain.identity.TenantId,
                    com.securedoc.platform.domain.document.SensitivityLevel> level) {
        if (folderKey == null || folderKey.isBlank() || folderKey.contains("/")) {
            throw new IllegalArgumentException("A folder key is required and has no '/'");
        }
        WatchedFolderIntakeService copy = new WatchedFolderIntakeService(source, leasePort, observationRepository,
                packageRepository, createPackageUseCase, uploadDocumentUseCase, submitPackageUseCase, processingDispatcher,
                auditService, incompleteVisibility, staleClaimAfter, level);
        copy.licence = licence;
        copy.gate = gate;
        copy.fileCheck = fileCheck;
        copy.fileScan = fileScan;
        copy.workCopies = workCopies;
        copy.fileSizeLimit = fileSizeLimit;
        copy.dashboardVisibility = dashboardVisibility;
        copy.cancelledCases = cancelledCases;
        copy.batches = batches;
        copy.recordFor = recordFor;
        copy.contractKeys = contractKeys;
        copy.acceptsDuplicates = acceptsDuplicates;
        copy.acceptsRepeatedNames = acceptsRepeatedNames;
        copy.folderKey = folderKey;
        return copy;
    }

    /**
     * Task 0274: the source a case's priority and bulk setting are read under: {@code folder:installed} for the installed
     * folder; an entity's own folder is its connection, like every other connection.
     */
    public static String prioritySource(String folderKey) {
        return folderKey.startsWith(CONNECTION_PREFIX) ? folderKey.substring(CONNECTION_PREFIX.length())
                : com.securedoc.platform.application.intake.CasePriorityService.folder(folderKey);
    }

    private static final String CONNECTION_PREFIX = "connection:";
}
