package com.securedoc.platform.application.port.out;

/**
 * Task 0104: writes the rows the case store still holds back in this transaction to the database, so a plain SQL
 * statement right after can see them (the batch tables refer to cases and documents made moments before). Never commits.
 */
public interface PendingWrites {

    void flush();

    /** Nothing held back (no case store in between, as in tests). */
    PendingWrites NONE = () -> { };
}
