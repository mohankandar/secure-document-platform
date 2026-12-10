package com.securedoc.platform.application.detection.kinds;

import java.time.LocalDate;

/**
 * Task 0317: a proof check, a plug-in the kinds list names ({@code kind.<KEY>.proof}). One interface for every check
 * (Luhn, ABA, the SSN and ITIN rules, the passport/ID zone now; mod-97 and the 11-test later). Pure: no settings, no
 * I/O; a value lives in memory for the call and is never logged.
 */
public interface ProofCheck {

    /** What a check says about one value. */
    enum Result {
        /** The value is of the check's form and its proof passes. */
        PASSED,
        /** About the right form, but the proof fails (a misread, or another number). */
        FAILED,
        /** Masked by the sender (only the last digits shown): nothing sensitive left. */
        MASKED,
        /** No value of the check's form is there. */
        NOT_THIS,
        /** The check has nothing to prove (label-only kinds, pictures, names). */
        NO_PROOF
    }

    /** The name the kinds list uses. */
    String name();

    Result check(String valueText, LocalDate today);
}
