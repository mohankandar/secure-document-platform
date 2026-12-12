package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.review.ReviewReasons;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Task 0303 (R7): what the trial report reads. Reads only, always for one entity (tenant), and never a value, a file
 * name or a name read from a document: states, counts, codes, kinds, page numbers and times.
 */
public interface TrialReportReadPort {

    /**
     * One case made in the period. {@code stopCode}: the newest LV code on its stage jobs, else the last incident
     * reason (as the night kit reads it); null when none. {@code openJobs}: its jobs still READY, RUNNING or waiting to
     * retry. {@code exportCycleTwice}: an export cycle recorded twice.
     */
    record CaseRow(UUID id, String status, int documents, int pages, int exportRecords, boolean exportCycleTwice,
                   String stopCode, int openJobs, Instant createdAt, Instant lastExportedAt) { }

    /** A watched-folder drop refused (REJECTED) or seen before (DUPLICATE) in the period, with no case. */
    record RefusedDrop(String status, String reasonCode) { }

    /** A document of one of the cases, numbered in its case by when it was taken in (1, 2, ...). */
    record DocumentRow(UUID id, UUID packageId, int number, int pages) { }

    /** One finding of the cases' documents: kind, review state, who decided, why it was held; never its value. */
    record FindingRow(UUID documentId, int page, String kind, String status, String foundBy, String decidedBy,
                      String heldReason, ReviewReasons.Waiting waiting) { }

    /** One check audit row on a document (final check, second check, redaction verification). */
    record CheckRow(UUID documentId, String action, String outcome, String detail) { }

    List<CaseRow> cases(UUID tenantId, Instant from, Instant toExclusive);

    List<RefusedDrop> refusedDrops(UUID tenantId, Instant from, Instant toExclusive);

    /** Drops in the period that made more than one case (a double). */
    int dropsWithSeveralCases(UUID tenantId, Instant from, Instant toExclusive);

    List<DocumentRow> documents(UUID tenantId, Collection<UUID> packageIds);

    List<FindingRow> findings(UUID tenantId, Collection<UUID> packageIds);

    List<CheckRow> checks(UUID tenantId, Collection<UUID> packageIds);

    /** Text, find and redact jobs of the cases done twice for one document part (a double). */
    int stageJobsDoneTwice(UUID tenantId, Collection<UUID> packageIds);
}
