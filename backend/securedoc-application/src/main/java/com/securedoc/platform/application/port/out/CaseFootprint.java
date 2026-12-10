package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.footprint.FootprintEvent;

/**
 * Task 0311 (R15): adds one event to a case's footprint (case_footprint_events, changelog 114). It joins the caller's
 * transaction, so the event and the change it records are kept or lost together; the database fills the hash chain.
 * Insert only: there is no way to change or remove an event (and the app's database user has no right to).
 */
public interface CaseFootprint {

    void record(FootprintEvent event);

    /** For wiring where the footprint is not set up (tests, tools): records nothing. */
    CaseFootprint NONE = event -> { };
}
