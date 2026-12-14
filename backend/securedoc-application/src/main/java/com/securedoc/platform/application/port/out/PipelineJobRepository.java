package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The pipeline job queue (task 0027; task 0028 added the retry fields). Times (claims, next tries, failures) are the
 * store's own clock, so every server agrees.
 */
public interface PipelineJobRepository {

    /** Marks a job that waits because of its destination (paused), not because of its own failures. */
    String WAITING_FOR_DESTINATION = "DESTINATION_PAUSED";
    /** Marks a job that waits because no destination could be reached (LexaVault's own network). */
    String WAITING_FOR_NETWORK = "DESTINATIONS_UNREACHABLE";

    /**
     * Adds the job unless one already exists for the same tenant, stage, case, export cycle, destination and item.
     *
     * @return true when the job was added
     */
    boolean enqueue(PipelineJob job);

    Optional<PipelineJob> findByTenantIdAndId(TenantId tenantId, UUID id);

    List<PipelineJob> findByTenantIdAndPackageId(TenantId tenantId, PackageId packageId);

    /** The export jobs (EXPORT and SPLIT_EXPORT) of these cases, in one query (the Cases list). */
    List<PipelineJob> findExportJobsByPackageIds(TenantId tenantId, Collection<PackageId> packageIds);

    /** Oldest first. */
    List<PipelineJob> findByTenantIdAndStatus(TenantId tenantId, PipelineJobStatus status, int limit);

    /**
     * Task 0137 (LV-024): the tenant's jobs of one status counted per destination and last code, by the store (no
     * list cap): the count, the earliest first failure (the last change when the job never failed), the oldest
     * creation and the earliest last change.
     */
    record StatusGroup(UUID destinationId, String lvCode, int count, java.time.Instant firstFailedAt,
                       java.time.Instant oldestCreatedAt, java.time.Instant firstChangedAt) { }

    /** Task 0137: see {@link StatusGroup}. This default counts {@link #findByTenantIdAndStatus} (the stores of the unit tests). */
    default List<StatusGroup> countByStatusGrouped(TenantId tenantId, PipelineJobStatus status) {
        Map<List<Object>, List<PipelineJob>> byKey = new java.util.LinkedHashMap<>();
        for (PipelineJob job : findByTenantIdAndStatus(tenantId, status, Integer.MAX_VALUE)) {
            byKey.computeIfAbsent(java.util.Arrays.asList(
                            job.destinationId() == null ? null : job.destinationId().value(), job.lastLvCode()),
                    k -> new java.util.ArrayList<>()).add(job);
        }
        List<StatusGroup> groups = new java.util.ArrayList<>();
        byKey.forEach((key, jobs) -> groups.add(new StatusGroup((UUID) key.get(0), (String) key.get(1), jobs.size(),
                jobs.stream().map(j -> j.firstFailedAt() != null ? j.firstFailedAt() : j.updatedAt())
                        .filter(java.util.Objects::nonNull).min(java.util.Comparator.naturalOrder()).orElse(null),
                jobs.stream().map(PipelineJob::createdAt).filter(java.util.Objects::nonNull)
                        .min(java.util.Comparator.naturalOrder()).orElse(null),
                jobs.stream().map(PipelineJob::updatedAt).filter(java.util.Objects::nonNull)
                        .min(java.util.Comparator.naturalOrder()).orElse(null))));
        return groups;
    }

    /**
     * Task 0137 (LV-024): the tenant's jobs of one status for one destination (null: jobs without one) and, unless
     * {@code lvCode} is null, with that last code; oldest first, at most {@code limit}.
     */
    default List<PipelineJob> findByStatusAndDestination(TenantId tenantId, PipelineJobStatus status,
                                                         IntegrationConnectionId destinationId, String lvCode,
                                                         int limit) {
        return findByTenantIdAndStatus(tenantId, status, Integer.MAX_VALUE).stream()
                .filter(j -> java.util.Objects.equals(j.destinationId(), destinationId))
                .filter(j -> lvCode == null || lvCode.equals(j.lastLvCode()))
                .limit(Math.max(1, limit)).toList();
    }

    /**
     * Claims the next due job of the stages: READY (always due, whatever the clock says; task 0038) or WAITING_RETRY
     * whose next try is due, whose destination is WORKING (or has no state), is not waiting for a 429's Retry-After,
     * and runs fewer jobs than its worker limit ({@code perDestinationLimit} less its 429 reduction, never below 1). In
     * priority order, then queue order; a destination's jobs are taken in its own queue order, also when workers
     * claim at the same moment. The claim gets a new token.
     */
    Optional<PipelineJob> claimNext(Set<PipelineStage> stages, String owner, Duration lease, int perDestinationLimit);

    /** In {@code openBulkSources}: no source is marked Bulk, so nothing is held back for a window. */
    String EVERY_BULK_SOURCE = "*";

    /**
     * Task 0079: as {@link #claimNext(Set, String, Duration, int)}, where a BULK job is taken only if its source is in
     * {@code openBulkSources} (and, being last in order, only when no other job of the stages is due). Without them (the
     * other form) BULK jobs are taken whatever their source.
     */
    default Optional<PipelineJob> claimNext(Set<PipelineStage> stages, String owner, Duration lease,
                                            int perDestinationLimit, Set<String> openBulkSources) {
        return claimNext(stages, owner, lease, perDestinationLimit);
    }

    /** Claims one given job if it is in one of the statuses (a resend or an IT action). The claim gets a new token. */
    Optional<PipelineJob> claim(TenantId tenantId, UUID id, Set<PipelineJobStatus> from, String owner, Duration lease);

    /** Extends a claim. False when the claim is no longer current (another worker took the job). */
    boolean renew(UUID id, long claimToken, Duration lease);

    /** True while the job is RUNNING under this token and its claim has not run out. */
    boolean claimIsCurrent(UUID id, long claimToken);

    /**
     * Saves a worker's result, only if the job is still RUNNING under this token. The claim is cleared.
     *
     * @return false when the claim is no longer current: nothing was saved
     */
    boolean finish(UUID id, long claimToken, Finish result);

    /** The task 0027 form: not a resend, not rebuilt now, not counted as a failure. */
    default boolean finish(UUID id, long claimToken, PipelineJobStatus status, int attempts, Duration retryDelay,
                           String lastLvCode, String lastDetail) {
        return finish(id, claimToken, new Finish(status, attempts, retryDelay, lastLvCode, lastDetail, false, false,
                false));
    }

    /**
     * RUNNING jobs whose claim ran out go back to READY, counting the lost run as an attempt and as a claim expiry; a
     * job whose claim has then run out {@code maxClaimExpiries} times goes to NEEDS_IT with {@code exhaustedLvCode}.
     * Returns the jobs as they are now.
     */
    List<PipelineJob> releaseExpiredClaims(int maxClaimExpiries, String exhaustedLvCode, int limit);

    /**
     * Task 0048: as {@link #releaseExpiredClaims(int, String, int)}, for jobs of these stages only, so each stage's
     * sweep handles its own jobs (export jobs and Text/Find/Redact jobs have their own settings and follow-up). This
     * default releases every stage (a store that holds export jobs only).
     */
    default List<PipelineJob> releaseExpiredClaims(Set<PipelineStage> stages, int maxClaimExpiries,
                                                   String exhaustedLvCode, int limit) {
        return releaseExpiredClaims(maxClaimExpiries, exhaustedLvCode, limit);
    }

    /**
     * Task 0301 (F2): how a claim that ran out is counted.
     *
     * @param maxAttempts     claims that ran out <em>alone</em> (the job hung, or was its server's only job) before NEEDS_IT
     *                        with {@code exhaustedLvCode}, counted as before ({@code claim_expiries})
     * @param maxWithServer   claims that ran out <em>together with the rest of their server process</em> (the server
     *                        stopped), in a row, before NEEDS_IT with {@code exhaustedLvCode}: the cap for a job that takes
     *                        its server down each time it runs
     * @param together        claims of one process that ran out within this of each other ran out together; a live
     *                        process renews every claim each third of the lease, so this is that renewal interval
     * @param exhaustedLvCode the code a job gets when it goes to NEEDS_IT
     */
    record ClaimRelease(int maxAttempts, int maxWithServer, Duration together, String exhaustedLvCode) {
        public ClaimRelease {
            if (maxAttempts < 1 || maxWithServer < 1) throw new IllegalArgumentException("caps must be >= 1");
            java.util.Objects.requireNonNull(together, "together");
            if (together.isNegative()) throw new IllegalArgumentException("together must not be negative");
        }
    }

    /**
     * Task 0301 (F2): as {@link #releaseExpiredClaims(Set, int, String, int)}, but a job is blamed for a claim that ran
     * out only when it ran out alone. When other claims of the same server process (the last part of
     * {@code claim_owner}) ran out within {@link ClaimRelease#together()} of it, the server stopped: the job goes back to
     * READY using no attempt and no claim expiry ({@code last_detail = CLAIM_EXPIRED_WITH_SERVER:<n in a row>}), and to
     * NEEDS_IT only at {@link ClaimRelease#maxWithServer()} in a row. A claim is held back while another claim of its
     * process is about to run out, so a stopped server's claims are released together. This default (a store without
     * claim owners) blames every claim, as before.
     */
    default List<PipelineJob> releaseExpiredClaims(Set<PipelineStage> stages, ClaimRelease rule, int limit) {
        return releaseExpiredClaims(stages, rule.maxAttempts(), rule.exhaustedLvCode(), limit);
    }

    /**
     * Task 0048: holds the case's gate lock until the caller's transaction ends, so two servers finishing the last two
     * documents of a case at the same moment decide the case's next step one after the other. Must be called inside a
     * transaction. This default does nothing (a store used by one thread).
     */
    default void lockCaseGate(TenantId tenantId, PackageId packageId) {
    }

    /**
     * Task 0048: true when the case has a stage job (it is processed by the staged pipeline). The JDBC store counts
     * TEXT, FIND, VISION and REDACT; this in-memory default leaves VISION out.
     */
    default boolean hasStageJobs(TenantId tenantId, PackageId packageId) {
        return findByTenantIdAndPackageId(tenantId, packageId).stream()
                .anyMatch(job -> job.stage() == PipelineStage.TEXT || job.stage() == PipelineStage.FIND
                        || job.stage() == PipelineStage.REDACT);
    }

    /** A case, with its entity. */
    record CaseRef(TenantId tenantId, PackageId packageId) { }

    /**
     * Task 0049: cases whose stage jobs all finished at least {@code quietFor} ago, that are still being processed (or
     * were redacted after a review) and have no export job for that run: a server stopped after a job's result was
     * saved and before the case's gate ran. Running the gate again decides the same.
     */
    default List<CaseRef> findCasesWaitingForTheirGate(Duration quietFor, int limit) {
        return List.of();
    }

    /** Task 0049: true while any TEXT, FIND, VISION or REDACT job of any case is still to be done. */
    default boolean hasOpenStageJobs() {
        return false;
    }

    /**
     * Task 0049: removes the TEXT, FIND and REDACT jobs of one case run, when the case starts again (a technical retry
     * keeps the run's number, so a finished job would stop the same job from being queued). A worker still on one of
     * them can no longer save its result. The audit trail keeps the record. This default removes nothing.
     */
    default int removeStageJobs(TenantId tenantId, PackageId packageId, int exportCycle) {
        return 0;
    }

    /** Sets a job that is not running from one status to another, due now. False when it was not in {@code from}. */
    boolean changeStatus(TenantId tenantId, UUID id, PipelineJobStatus from, PipelineJobStatus to, int attempts,
                         String lastLvCode, String lastDetail);

    /**
     * The destination came back: its jobs that waited for it (WAITING_RETRY marked {@link #WAITING_FOR_DESTINATION}
     * or {@link #WAITING_FOR_NETWORK}) become READY and due now, so they go out in their original order. Jobs on their
     * own retry schedule keep it.
     */
    int makeDueNow(TenantId tenantId, IntegrationConnectionId destinationId);

    /** The network came back: the tenant's jobs marked {@link #WAITING_FOR_NETWORK} become READY and due now. */
    int makeNetworkWaitersDueNow(TenantId tenantId);

    /**
     * Resend all for one destination: its WAITING_FOR_YOU jobs become READY, due now, marked as a resend. Returns
     * their ids in their original order (oldest first). Task 0310 (R14): never a SPLIT_EXPORT job.
     */
    List<UUID> resendAll(TenantId tenantId, IntegrationConnectionId destinationId);

    /**
     * Task 0310 (R14, Q2): SPLIT_EXPORT jobs left in WAITING_FOR_YOU by an earlier release go to NEEDS_IT (nobody but
     * IT acts on a routed document). At most {@code limit}; returns them as they are now.
     */
    List<PipelineJob> moveWaitingSplitsToIt(int limit);

    /**
     * The number of different cases whose export jobs to this destination failed since {@code within} ago (the
     * "answering but failing" rule).
     */
    int countRecentlyFailingCases(TenantId tenantId, IntegrationConnectionId destinationId, Duration within);

    /** NEEDS_IT jobs of this destination with this code, other than {@code exceptJobId} (the grouped IT alert). */
    int countNeedsIt(TenantId tenantId, IntegrationConnectionId destinationId, String lvCode, UUID exceptJobId);

    /** Task 0029: the tenant's export jobs still to be done (not DONE or STOPPED), counted per destination id. */
    Map<UUID, Integer> countOpenByDestination(TenantId tenantId);

    /** Task 0036: the same jobs counted per destination id and status (Support's "Waiting": each state on its own). */
    Map<UUID, Map<PipelineJobStatus, Integer>> countOpenByDestinationAndStatus(TenantId tenantId);

    /**
     * Task 0152: every entity's open jobs (READY, RUNNING, WAITING_RETRY, PAUSED) counted per stage and status, for
     * the PIPELINE_STATUS line. Empty where the store can't count.
     */
    default Map<com.securedoc.platform.domain.pipeline.PipelineStage, Map<PipelineJobStatus, Integer>> countOpenByStage() {
        return Map.of();
    }

    /**
     * Task 0345: per stage, across every entity and server, the work a worker could claim now and nobody does.
     *
     * @param waiting          jobs due and claimable now: READY, or WAITING_RETRY past its time; a Bulk job only while its
     *                         source's window is open (the claim's own rule), an export only to an open destination
     * @param oldestWaitingSince the oldest of those became due: READY since its {@code updated_at}, a retry since its
     *                         {@code next_attempt_at}; null when none
     * @param running          jobs RUNNING under a claim that has not run out (a dead server's run-out claims are not work)
     */
    record StageWait(int waiting, java.time.Instant oldestWaitingSince, int running) {
    }

    /**
     * Task 0345: {@link StageWait} per stage that has any; the open Bulk sources as the claim takes them
     * ({@link #EVERY_BULK_SOURCE} for every one; empty for none). Empty where the store can't count.
     */
    default Map<PipelineStage, StageWait> stageWaits(Set<String> openBulkSources) {
        return Map.of();
    }

    /** Task 0116: the entity's cases with a job waiting for this reason (its detail), e.g. the AI servers. */
    default int countCasesWaiting(TenantId tenantId, String detail) {
        return 0;
    }

    /**
     * A worker's result.
     *
     * @param retryDelay when the next try is due, from now; null for now
     * @param resend     the job stays marked as a resend (it waits for its destination or a 429, and is still one
     *                   attempt by a person)
     * @param rebuilt    the export was rebuilt in this run (once set, it stays set)
     * @param failed     this run failed: the first and last failure times are set
     */
    record Finish(PipelineJobStatus status, int attempts, Duration retryDelay, String lastLvCode, String lastDetail,
                  boolean resend, boolean rebuilt, boolean failed) { }
}
