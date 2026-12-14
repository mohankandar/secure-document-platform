package com.securedoc.platform.application.lifecycle.hold;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Task 0361: where the delivery holds are kept. A lifted hold stays, with its lifted time; nothing is deleted. */
public interface DeliveryHoldStore {

    /** No store set up: no hold is in force, and none can be set (never one kept only in memory). */
    DeliveryHoldStore NONE = new DeliveryHoldStore() {
        @Override
        public List<DeliveryHold> active() {
            return List.of();
        }

        @Override
        public void add(DeliveryHold hold) {
            throw new IllegalStateException("No delivery hold store is set up");
        }

        @Override
        public boolean lift(UUID id, Instant liftedAt, String liftedBy) {
            return false;
        }
    };

    /** The holds in force (not lifted), oldest first. */
    List<DeliveryHold> active();

    void add(DeliveryHold hold);

    /** Lifts a hold in force; false when there is none with this id. */
    boolean lift(UUID id, Instant liftedAt, String liftedBy);
}
