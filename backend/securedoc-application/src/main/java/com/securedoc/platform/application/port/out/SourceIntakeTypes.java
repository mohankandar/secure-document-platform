package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.IntakeType;

/**
 * Task 0307 (R12): the intake type each source brings, by the source key a case is made with (the same key as case
 * priorities: an inbound connection's id, or {@code folder:<key>} for the installed folder). No key (an upload), an
 * unknown key or a source with no setting is LIVE: today's behaviour exactly.
 */
public interface SourceIntakeTypes {
    IntakeType of(TenantId tenantId, String sourceKey);

    /** Sets a source's type; false when the key names no source of this entity. */
    boolean set(TenantId tenantId, String sourceKey, IntakeType type, ActorId by);

    static SourceIntakeTypes allLive() {
        return new SourceIntakeTypes() {
            @Override public IntakeType of(TenantId tenantId, String sourceKey) { return IntakeType.LIVE; }
            @Override public boolean set(TenantId tenantId, String sourceKey, IntakeType type, ActorId by) { return false; }
        };
    }
}
