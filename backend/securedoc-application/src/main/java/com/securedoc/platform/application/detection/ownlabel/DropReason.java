package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0368 (design chat 13 Dec 17:45/18:45): why the own-label rule drops a candidate (no finding). Every drop names
 * one, so a trace or a log line says why a value was let go. Not a {@link ReasonCode}: those say why a person decides,
 * and their callers read "no reason" as covered.
 */
public enum DropReason {
    /** A masked value ("XXX-XX-1234"): nothing readable to cover. */
    MASKED,
    /** A value of a weak shape under the label of something else, and no label of its own. */
    OTHER_LABEL,
    /** A value of a weak shape with no label at all. */
    NO_LABEL,
    /** Task 0188: an ITIN under the label of something else only. */
    ITIN_UNDER_OTHER_LABEL,
    /** Task 0235 (3): a strong shape alone on its line under the caption of another sensitive kind: that kind's value. */
    OTHER_KINDS_CAPTION,
    /** The characters are no value of the kind ("not this kind"). */
    NOT_THIS_KIND,
    /** The final check: a last four with no SSN label of its own. */
    LAST_FOUR_FINAL_CHECK,
    /** Task 0313 (b): a date with a role label beside it (expiry, issue, validity). */
    DATE_ROLE
}
