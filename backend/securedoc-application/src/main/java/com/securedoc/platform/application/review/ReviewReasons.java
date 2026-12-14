package com.securedoc.platform.application.review;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingPlacement;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Why an item waits for a person, as the product's own codes (task 0152's {@code CASE_FINISHED} line, moved here by
 * task 0303 so the trial report gives the same reasons): the final or second check's kinds
 * ({@code FINAL_CHECK:<kind>}, {@code SECOND_CHECK:<kind>}), a page check's cause ({@code PAGE_CHECK:<cause>}), a
 * placement's reason ({@code <reason>:<kind>}), else the score ({@code VISION_SCORE:<kind>} for the vision model,
 * {@code LOW_CONFIDENCE:<kind>} otherwise). Codes only: anything that is not one (a reason a reader could make up) is
 * left out or replaced by a fixed word. Never a value.
 */
public final class ReviewReasons {

    /** Codes only. */
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    /**
     * Page-check causes that mean the page itself could not be read (task 0303 Q3: a page held only by these is a page
     * no one can read, and would need a person anyway). A page held because a model said nothing on a readable page,
     * or because a setting is off, is not one: LexaVault could not decide it alone.
     */
    static final Set<String> UNREADABLE_CAUSES = Set.of("UNREAD", "PAGE_CHECK", "TEXT_NOT_READABLE", "READ_IN_PART");

    private ReviewReasons() {
    }

    /** One item that waits for a person, as stored: names and codes only. */
    public record Waiting(String kind, String detectorName, String detectorVersion, String placementReason,
                          String reader) {

        public static Waiting of(Finding finding) {
            FindingPlacement placement = finding.placement();
            return new Waiting(finding.entityType().name(),
                    finding.detectorSource() == null ? null : finding.detectorSource().detectorName(),
                    finding.detectorSource() == null ? null : finding.detectorSource().version(),
                    placement == null ? null : placement.reason(),
                    placement == null ? null : placement.reader().name());
        }
    }

    /** The codes of one waiting item (several for a check that found several kinds on its page). */
    public static List<String> of(Waiting item) {
        List<String> out = new ArrayList<>();
        String detector = item.detectorName();
        String version = item.detectorVersion();
        if ("final-check".equals(detector) || "second-check".equals(detector)) {
            String prefix = "final-check".equals(detector) ? "FINAL_CHECK:" : "SECOND_CHECK:";
            for (String kind : (version == null ? "" : version).split(",")) {
                if (CODE.matcher(kind).matches()) out.add(prefix + kind);
            }
            return out;
        }
        String reason = item.placementReason();
        if (EntityType.UNREAD_PAGE.name().equals(item.kind())) {
            out.add("PAGE_CHECK:" + code(reason != null ? reason : version, "UNREAD"));
        } else if (reason != null) {
            out.add(code(reason, "PERSON") + ":" + code(item.kind(), "UNKNOWN"));
        } else if (FindingPlacement.Reader.VISION.name().equals(item.reader())) {
            out.add("VISION_SCORE:" + code(item.kind(), "UNKNOWN"));
        } else {
            out.add("LOW_CONFIDENCE:" + code(item.kind(), "UNKNOWN"));
        }
        return out;
    }

    /**
     * Why a case waits for a person, from its findings that wait for a decision. {@code FIELD_CHECK} when nothing waits
     * but the case does (only the case field check holds a case whose documents are all done). Task 0156: when the
     * case-field check holds the case, its outcome codes ({@code FIELD_CHECK:DIFFERENT}, ...) beside any findings.
     */
    public static List<String> ofCase(List<Finding> waitingForAPerson, boolean everyDocumentDone,
                                      List<String> fieldCheckReasons) {
        TreeSet<String> reasons = new TreeSet<>();
        for (String code : fieldCheckReasons == null ? List.<String>of() : fieldCheckReasons) {
            if (code != null && CODE.matcher(code).matches()) reasons.add("FIELD_CHECK:" + code);
        }
        for (Finding finding : waitingForAPerson) reasons.addAll(of(Waiting.of(finding)));
        if (reasons.isEmpty() && everyDocumentDone) reasons.add("FIELD_CHECK");
        return List.copyOf(reasons);
    }

    /** True when the code says the page could not be read (see {@link #UNREADABLE_CAUSES}). */
    public static boolean unreadable(String code) {
        if (code == null) return false;
        if (code.equals("FINAL_CHECK:UNREAD") || code.equals("SECOND_CHECK:UNREAD")) return true;
        return code.startsWith("PAGE_CHECK:") && UNREADABLE_CAUSES.contains(code.substring("PAGE_CHECK:".length()));
    }

    private static String code(String value, String fallback) {
        return value != null && CODE.matcher(value).matches() ? value : fallback;
    }
}
