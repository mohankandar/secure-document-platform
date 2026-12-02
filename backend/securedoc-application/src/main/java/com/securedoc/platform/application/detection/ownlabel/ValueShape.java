package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0162 (owner decisions D1, D3): what a value's own characters show for one kind. The shape is half of the
 * decision; the own label is the other half ({@link OwnLabelRule}).
 */
public enum ValueShape {
    /**
     * A shape that is rarely anything else (D3): an issuable SSN written 3-2-4, a card number with a valid check digit
     * and an issuer prefix, a routing number with a valid ABA check digit. With no label it still goes to a person.
     */
    STRONG,
    /** A valid value of the kind (a real date, an account-length number, a licence format). Weak: no label, no finding. */
    VALID,
    /** Masked by the sender (only the last digits shown): nothing sensitive left to cover. */
    MASKED,
    /** Not a valid value of the kind (month 13, a failed check digit, too few digits). */
    NONE
}
