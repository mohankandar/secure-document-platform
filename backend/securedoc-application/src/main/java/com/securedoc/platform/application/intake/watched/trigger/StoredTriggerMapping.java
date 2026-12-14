package com.securedoc.platform.application.intake.watched.trigger;

import com.securedoc.platform.domain.identity.ActorId;

import java.time.Instant;
import java.util.Objects;

/** Task 0293: one saved version of a folder's trigger file mapping. Never changed once saved. */
public record StoredTriggerMapping(int version, TriggerFileRule rule, Integer restoredFrom, ActorId createdBy,
                                   Instant createdAt) {
    public StoredTriggerMapping {
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
