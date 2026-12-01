package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.pipeline.PipelineStage;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Task 0152: the {@code CASE_FINISHED} line, written when a case leaves processing. Codes, counts, ids and times only:
 * never a value, a name, page text, a file name or an exception message.
 *
 * <pre>CASE_FINISHED case=&lt;id&gt; outcome=REVIEW documents=2 pages=7
 *   time=TEXT:wait=120ms/work=3400ms,FIND:... reasons=FINAL_CHECK:SSN,LOW_CONFIDENCE:BANK_ACCOUNT_NUMBER</pre>
 */
final class CaseFinishedLine {

    /** Codes only: anything else (a reason a reader could make up) is left out. */
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
    /** At most this many Review reasons on one line; more are counted. */
    static final int MAX_REASONS = 20;

    private CaseFinishedLine() {
    }

    /** The outcome word for a case that left processing into {@code after}; null when it has not left it. */
    static String outcome(PackageStatus before, PackageStatus after) {
        if (after == null || before == after) return null;
        if (before != PackageStatus.PROCESSING && before != PackageStatus.SUBMITTED) return null;
        return switch (after) {
            case PENDING_REVIEW, IN_REVIEW -> "REVIEW";
            case PENDING_FINAL_APPROVAL -> "APPROVAL";
            case COMPLETED, APPROVED, VAULTED -> "EXPORTED";
            case FAILED -> "STOPPED";
            case CANCELLED, REJECTED -> "CLOSED";
            default -> null;
        };
    }

    /**
     * Why the case waits for a person, as codes, from its findings that wait for a decision: the final or second check's
     * kinds, a page check's reason, a placement's reason, else the score ({@code VISION_SCORE:<kind>} for the vision
     * model, {@code LOW_CONFIDENCE:<kind>} otherwise). {@code FIELD_CHECK} when nothing waits but the case does
     * (only the case field check holds a case whose documents are all done).
     * <p>Task 0156: when the case-field check holds the case, its outcome codes: {@code FIELD_CHECK:DIFFERENT},
     * {@code FIELD_CHECK:CLOSE_UNCONFIRMED} (beside any findings that wait).
     */
    static List<String> reviewReasons(List<Finding> waitingForAPerson, boolean everyDocumentDone) {
        return reviewReasons(waitingForAPerson, everyDocumentDone, List.of());
    }

    static List<String> reviewReasons(List<Finding> waitingForAPerson, boolean everyDocumentDone,
                                      List<String> fieldCheckReasons) {
        TreeSet<String> reasons = new TreeSet<>();
        for (String code : fieldCheckReasons == null ? List.<String>of() : fieldCheckReasons) {
            if (CODE.matcher(code).matches()) reasons.add("FIELD_CHECK:" + code);
        }
        for (Finding finding : waitingForAPerson) {
            String detector = finding.detectorSource().detectorName();
            String version = finding.detectorSource().version();
            if ("final-check".equals(detector) || "second-check".equals(detector)) {
                String prefix = "final-check".equals(detector) ? "FINAL_CHECK:" : "SECOND_CHECK:";
                for (String kind : (version == null ? "" : version).split(",")) {
                    if (CODE.matcher(kind).matches()) reasons.add(prefix + kind);
                }
                continue;
            }
            FindingPlacement placement = finding.placement();
            String reason = placement == null ? null : placement.reason();
            if (finding.entityType() == EntityType.UNREAD_PAGE) {
                reasons.add("PAGE_CHECK:" + code(reason != null ? reason : version, "UNREAD"));
            } else if (reason != null) {
                reasons.add(code(reason, "PERSON") + ":" + finding.entityType().name());
            } else if (placement != null && placement.reader() == FindingPlacement.Reader.VISION) {
                reasons.add("VISION_SCORE:" + finding.entityType().name());
            } else {
                reasons.add("LOW_CONFIDENCE:" + finding.entityType().name());
            }
        }
        if (reasons.isEmpty() && everyDocumentDone) reasons.add("FIELD_CHECK");
        return List.copyOf(reasons);
    }

    static String line(PackageId packageId, String outcome, int documents, int pages,
                       Map<PipelineStage, CaseTimings.Spent> time, List<String> reasons, String lvCode, String reference) {
        StringBuilder out = new StringBuilder("CASE_FINISHED case=").append(packageId.value())
                .append(" outcome=").append(outcome)
                .append(" documents=").append(documents)
                .append(" pages=").append(pages)
                .append(" time=");
        if (time.isEmpty()) {
            out.append("not-on-this-server");
        } else {
            StringBuilder stages = new StringBuilder();
            for (PipelineStage stage : PipelineStage.values()) {
                CaseTimings.Spent spent = time.get(stage);
                if (spent == null) continue;
                if (!stages.isEmpty()) stages.append(',');
                stages.append(stage.name()).append(":wait=").append(spent.waitingMs()).append("ms/work=")
                        .append(spent.workingMs()).append("ms");
            }
            out.append(stages);
        }
        if ("REVIEW".equals(outcome)) {
            List<String> shown = reasons.size() > MAX_REASONS ? reasons.subList(0, MAX_REASONS) : reasons;
            out.append(" reasons=").append(shown.isEmpty() ? "NONE" : String.join(",", shown));
            if (reasons.size() > MAX_REASONS) out.append(",+").append(reasons.size() - MAX_REASONS).append("_MORE");
        }
        if ("STOPPED".equals(outcome)) {
            out.append(" code=").append(lvCode == null ? "unknown" : code(lvCode.replace('-', '_'), "unknown").replace('_', '-'))
                    .append(" ref=").append(reference == null || !reference.matches("[A-Za-z0-9-]{1,40}") ? "none" : reference);
        }
        return out.toString();
    }

    private static String code(String value, String fallback) {
        return value != null && CODE.matcher(value).matches() ? value : fallback;
    }
}
