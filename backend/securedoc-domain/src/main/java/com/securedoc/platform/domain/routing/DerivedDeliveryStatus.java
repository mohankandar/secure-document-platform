package com.securedoc.platform.domain.routing;

/** Delivery lifecycle for a derived redacted document. Independent of the master export status. */
public enum DerivedDeliveryStatus {
    PENDING,
    DELIVERING,
    RETRY_PENDING,
    DELIVERED,
    ATTENTION_REQUIRED,
    /** Task 0310 (R14): the body was sent and no clear answer came back; never sent again blindly, IT reconciles. */
    UNCONFIRMED,
    /** Task 0310: an UNCONFIRMED delivery closed by a person (the destination has it, or it was sent by hand). */
    RECONCILED
}
