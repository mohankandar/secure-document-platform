package com.securedoc.platform.application.review.result;

import java.util.List;
import java.util.Set;

/**
 * Task 0295 (owner 9 Dec 01:19, design chat 01:22; design {@code docs/work/0295-design.md} §7): which of two kinds a
 * Review item is.
 * <ul>
 *   <li>{@link #TRUE_REVIEW}: the page itself cannot be read where a value should be. The vision page check found its
 *   text unreadable, or a label stands with nothing any reader read after it (no letter or digit at the place) and the
 *   vision reader did not read one there either. The reviewer is told "Unreadable on the scan: check the paper original
 *   if needed".</li>
 *   <li>{@link #SYSTEM_REVIEW}: anything else: the value is readable, but the checks could not decide. "LexaVault could
 *   not confirm: please decide".</li>
 * </ul>
 * When unsure, system review: it is the gap the product must close, so it is never hidden as true review. Not yet shown
 * on screen: its split is first measured against the test sets' human-readable answer key (design §7).
 */
public enum ReviewKind {
    TRUE_REVIEW,
    SYSTEM_REVIEW;

    /** Hold reasons that say no value was read after its label. */
    static final Set<String> NOTHING_READ = Set.of("UNREADABLE_AFTER_LABEL", "LABEL_WITHOUT_VALUE");
    /** The vision page check's reason for a page whose text no reader can read. */
    static final String PAGE_NOT_READABLE = "TEXT_NOT_READABLE";

    /** The kind of an item from what it already holds (reason codes, readers, the text at its place). */
    public static ReviewKind of(String reasonCode, String pageCheck, List<String> foundBy, ReviewFoundText foundText) {
        if (PAGE_NOT_READABLE.equals(pageCheck)) return TRUE_REVIEW;
        if (reasonCode == null || !NOTHING_READ.contains(reasonCode)) return SYSTEM_REVIEW;
        if (foundBy != null && foundBy.contains("VISION")) return SYSTEM_REVIEW;
        String text = foundText == null ? "" : foundText.text();
        return text.chars().anyMatch(Character::isLetterOrDigit) ? SYSTEM_REVIEW : TRUE_REVIEW;
    }
}
