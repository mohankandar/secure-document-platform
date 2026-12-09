package com.securedoc.platform.application.review.model;

import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;

/**
 * Why a finding is held for a person (task 0163 D1), in one place: Review shows it, and task 0294 stores it with the
 * person's decision so the redaction record says why the item was held at that time, not against today's policy.
 */
public final class HeldReasons {

    /** Task 0294: a page to check (nothing on it could be read). */
    public static final String PAGE_UNREADABLE = "PAGE_UNREADABLE";

    private HeldReasons() {
    }

    public static ReviewReason of(Finding finding, ReviewMode mode) {
        if (!finding.location().hasBoundingBox()) return ReviewReason.LOCATION_UNCERTAIN;
        // Task 0163 (D1): a finding a rule or a placement step sent to a person, not a score under the threshold.
        if (mode == ReviewMode.REVIEW_ALL) return ReviewReason.POLICY_REVIEW;
        if (finding.placement() != null && finding.placement().reason() != null) return ReviewReason.LOW_CONFIDENCE;
        return ReviewReason.POLICY_REVIEW;
    }

    /** Task 0294: notes the reason on the finding just before a person decides it. */
    public static void note(Finding finding, ReviewMode mode) {
        finding.noteHeldReason(finding.entityType() == EntityType.UNREAD_PAGE ? PAGE_UNREADABLE : of(finding, mode).name());
    }
}
