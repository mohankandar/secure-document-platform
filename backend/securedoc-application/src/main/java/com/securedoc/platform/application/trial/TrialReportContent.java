package com.securedoc.platform.application.trial;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Task 0303 (R7): everything the trial report prints, worked out before the PDF is drawn. Counts, kinds, codes, page
 * numbers, times and the words a person typed for the report (hardware); cases and documents by number only. Never a
 * value, a file name or a name read from a document.
 */
public record TrialReportContent(
        String entityName,
        ZoneId zone,
        Instant from,
        Instant to,
        Instant createdAt,
        String hardware,
        Integer monthlyDocuments,
        Totals totals,
        List<KindLine> kinds,
        Pages pages,
        List<CodeLine> stopped,
        List<CodeLine> refused,
        Checks checks,
        Speed speed,
        List<DocumentItems> delivered) {

    /** Where the documents ended (the night kit's buckets, task 0299). */
    public enum Bucket { DELIVERED, IN_REVIEW, STOPPED, CLOSED, WORKING, UNACCOUNTED }

    /**
     * {@code documents}: per bucket, documents (the night kit counts documents). {@code refusedDrops}: drops refused at
     * intake (they made no case, so their documents are not known). {@code doubles}: what was taken in or done twice.
     * {@code deliveredWithoutAPerson}: delivered cases where no item was decided by a person.
     */
    public record Totals(int cases, int documentsIn, int pagesIn, Map<Bucket, Integer> documentsPerBucket,
                         Map<Bucket, Integer> casesPerBucket, int refusedDrops, List<String> doubles, int itemsCovered,
                         int deliveredWithoutAPerson) {

        public int documents(Bucket bucket) {
            return documentsPerBucket.getOrDefault(bucket, 0);
        }

        public int cases(Bucket bucket) {
            return casesPerBucket.getOrDefault(bucket, 0);
        }
    }

    /**
     * One kind: found, covered automatically, covered after a person's decision, kept visible by a person, left
     * uncovered automatically (a rule or a kind the entity does not redact), still waiting for a person.
     */
    public record KindLine(String kind, int found, int coveredAutomatically, int coveredByAPerson, int keptByAPerson,
                           int notCoveredAutomatically, int waiting) { }

    /** One page of a case in Review that waits for a person, with its reasons (codes; words at print). */
    public record PageLine(int caseNumber, int documentNumber, int page, boolean unreadable, List<String> reasons) { }

    /** Reasons across the pages: a page counts once under each reason it carries. */
    public record ReasonCount(String code, int pages) { }

    public record Pages(int needingAPerson, int unreadable, int notDecidedAlone, List<ReasonCount> reasons,
                        List<PageLine> lines, int casesHeldByFieldCheckOnly, int casesTrueReview,
                        int casesSystemReview) {

        /**
         * System reviews per 1,000 cases (the owner's measure, principle 0: target 0), rounded to one decimal; null
         * with no cases. A case is true review when every page waiting in it is one no one can read, by LexaVault's
         * own reason codes; any other case in Review is system review.
         */
        public Double systemReviewsPer1000(int cases) {
            return cases == 0 ? null : Math.round(casesSystemReview * 10000.0 / cases) / 10.0;
        }
    }

    /** Stopped (by LV code) or refused (by reason code): cases or drops, and their documents where known. */
    public record CodeLine(String code, int cases, int documents) { }

    /**
     * The checks on the delivered documents: how many were verified after covering, how many had the final check, how
     * many the second check, and how many failed or were not recorded. {@code pagesSentToAPerson}: pages the final and
     * second checks held for a person over the whole trial (counted in the pages above).
     */
    public record Checks(int deliveredDocuments, int verified, int verificationFailed, int finalChecked,
                         int secondChecked, int notVerified, int pagesSentToAPerson) { }

    /** First case in to last delivery; null {@code minutesPer100} when nothing was delivered. */
    public record Speed(Instant firstIn, Instant lastOut, Double minutesPer100Documents, Double minutesPer100Pages,
                        Estimate atVolume) { }

    /** At the customer's monthly volume: machine hours and pages for a person (an estimate, said to be one). */
    public record Estimate(int monthlyDocuments, double machineHours, int pagesForAPerson, int unreadablePages) { }

    /** A delivered document's items (case and document by number). */
    public record DocumentItems(int caseNumber, int documentNumber, List<Item> items) { }

    /** One item: page, kind, outcome code, how found (paths), decided by (AUTOMATIC or PERSON or null), held reason. */
    public record Item(int page, String kind, String outcome, String foundBy, String decidedBy, String heldReason) { }
}
