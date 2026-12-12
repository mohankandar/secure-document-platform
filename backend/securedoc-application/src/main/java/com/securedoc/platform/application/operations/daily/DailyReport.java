package com.securedoc.platform.application.operations.daily;

import java.time.Instant;
import java.util.List;

/**
 * Task 0081: "Daily intake and delivery". Counts, LV codes and the names IT gave to connections only: never a person, a file
 * name or content. Task 0115: {@code notDeliveredFilesDeleted} counts the cases of the period whose files were deleted
 * before they were delivered (files are kept at most 7 days after a failure).
 */
public record DailyReport(Instant generatedAt, Instant from, Instant to, boolean includesNow, boolean refusalsCounted,
                          List<Quiet> quiet, Received received, Exported exported, NotExported notExported,
                          Attention attention, List<Reason> reasons, List<Destination> destinations,
                          List<Source> sources, Handled handled, List<Level> levels, long waitingForTrigger,
                          Versions versions, long notDeliveredFilesDeleted, Routed routed) {

    public DailyReport {
        routed = routed == null ? Routed.NONE : routed;
    }

    /** Before task 0310: no routed-document counts. */
    public DailyReport(Instant generatedAt, Instant from, Instant to, boolean includesNow, boolean refusalsCounted,
                       List<Quiet> quiet, Received received, Exported exported, NotExported notExported,
                       Attention attention, List<Reason> reasons, List<Destination> destinations,
                       List<Source> sources, Handled handled, List<Level> levels, long waitingForTrigger,
                       Versions versions, long notDeliveredFilesDeleted) {
        this(generatedAt, from, to, includesNow, refusalsCounted, quiet, received, exported, notExported, attention, reasons,
                destinations, sources, handled, levels, waitingForTrigger, versions, notDeliveredFilesDeleted, Routed.NONE);
    }

    /**
     * Task 0310 (R14): the routed (split) documents made in the period, by where they stand now. {@code maybeReceived}
     * waits for IT to check the destination; {@code needsIt} could not be sent; {@code reconciled} was closed by IT.
     */
    public record Routed(long delivered, long retrying, long maybeReceived, long needsIt, long reconciled,
                         /* Task 0312 (R13): of these, the splits also sent to the document store: confirmed by the
                            store, still on their way, or stopped with IT. */
                         long storeSent, long storeWaiting, long storeFailed) {
        public static final Routed NONE = new Routed(0, 0, 0, 0, 0, 0, 0, 0);

        /** Before task 0312: nothing also sent to the document store. */
        public Routed(long delivered, long retrying, long maybeReceived, long needsIt, long reconciled) {
            this(delivered, retrying, maybeReceived, needsIt, reconciled, 0, 0, 0);
        }
    }

    public DailyReport(Instant generatedAt, Instant from, Instant to, boolean includesNow, boolean refusalsCounted,
                       List<Quiet> quiet, Received received, Exported exported, NotExported notExported,
                       Attention attention, List<Reason> reasons, List<Destination> destinations,
                       List<Source> sources, Handled handled, List<Level> levels, long waitingForTrigger) {
        this(generatedAt, from, to, includesNow, refusalsCounted, quiet, received, exported, notExported, attention, reasons,
                destinations, sources, handled, levels, waitingForTrigger, Versions.NONE, 0);
    }

    /** Task 0124: as before 0115, with the version counts. */
    public DailyReport(Instant generatedAt, Instant from, Instant to, boolean includesNow, boolean refusalsCounted,
                       List<Quiet> quiet, Received received, Exported exported, NotExported notExported,
                       Attention attention, List<Reason> reasons, List<Destination> destinations,
                       List<Source> sources, Handled handled, List<Level> levels, long waitingForTrigger, Versions versions) {
        this(generatedAt, from, to, includesNow, refusalsCounted, quiet, received, exported, notExported, attention, reasons,
                destinations, sources, handled, levels, waitingForTrigger, versions, 0);
    }

    /**
     * Task 0124 (one case per contract): of the period, batches that joined a case already there, documents that came as
     * a new version, and files skipped as exact copies of a file the case already had.
     */
    public record Versions(long laterBatches, long newVersions, long skippedCopies) {
        public static final Versions NONE = new Versions(0, 0, 0);
    }

    /** The lowest and highest count of the same weekday in the four weeks before; null when there is none to tell. */
    public record Usual(long low, long high) { }

    /** A source system that usually sends by now and has not. */
    public record Quiet(String sourceKey, String name, Instant lastReceivedAt, long usualMinutes) { }

    public record Received(long cases, long documents, long pages, long urgent, Usual usual) { }

    public record Exported(long cases, long documents, long pages, long splitDocuments, long urgent, Usual usual) { }

    /** Cases whose export is open now, whenever they were received. */
    public record NotExported(long cases, long ready, long waitingToRetry, long destinationPaused, long waitingForYou,
                              long urgent, Long oldestWaitingSeconds) { }

    /** Refused and rejected: of the period. Stopped and export failed: as they are now. */
    public record Attention(long refused, long stopped, long exportFailed, long rejected) {
        public long total() {
            return refused + stopped + exportFailed;
        }
    }

    public enum Where { REFUSED_AT_INTAKE, STOPPED_IN_PROCESSING, EXPORT_FAILED, REJECTED }

    public record Reason(String code, Where where, long cases) { }

    /** A split destination counts documents, another one cases. */
    public record Destination(String key, String name, boolean split, boolean paused, long exported, long documents,
                              long pages, long failed, long waitingToRetry) { }

    public record Source(String key, String name, Instant lastReceivedAt, long received, long duplicates, long refused,
                         long exported, long inProgress, long stopped, boolean quiet) { }

    public record Handled(long noPerson, long afterReview, long byHand, long inProgress, long stopped, long rejected) { }

    /** Documents. */
    public record Level(String level, long received, long exported) { }

    /** A source system as the filter offers it. */
    public record SourceName(String key, String name) { }
}
