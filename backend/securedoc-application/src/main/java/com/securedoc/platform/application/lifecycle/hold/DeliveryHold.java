package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0361 (leak playbook GAP 1a/1b): a hold on deliveries set by LexaVault's Platform Operations. While it covers a
 * case, nothing of the case is delivered and its approver can't release it. Codes and ids only, never a value.
 *
 * @param scope       ALL cases; one ENTITY's cases; or the cases that started with one ENGINE value
 * @param tenantId    the entity, for ENTITY; null otherwise
 * @param engineKey   the engine choice's key (for example {@code clerk}), for ENGINE; null otherwise
 * @param engineValue the value, for ENGINE; null otherwise
 * @param investigation the leak investigation it belongs to, if any (GAP 4)
 */
public record DeliveryHold(UUID id, Scope scope, TenantId tenantId, String engineKey, String engineValue,
                           UUID investigation, Instant setAt, String setBy) {

    public enum Scope { ALL, ENTITY, ENGINE }

    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("[a-z0-9][a-z0-9.-]{0,63}");

    public DeliveryHold {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(setAt, "setAt");
        Objects.requireNonNull(setBy, "setBy");
        switch (scope) {
            case ALL -> {
                if (tenantId != null || engineKey != null || engineValue != null) throw invalid();
            }
            case ENTITY -> {
                if (tenantId == null || engineKey != null || engineValue != null) throw invalid();
            }
            case ENGINE -> {
                if (tenantId != null || engineKey == null || engineValue == null
                        || !CODE.matcher(engineKey).matches() || !CODE.matcher(engineValue).matches()) {
                    throw invalid();
                }
            }
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("A delivery hold names all cases, one entity, or one engine key and value");
    }

    /** The audit's words for it: codes and ids only. */
    public String describe() {
        return "hold=" + id + ", scope=" + scope
                + (tenantId == null ? "" : ", entity=" + tenantId.value())
                + (engineKey == null ? "" : ", engine=" + engineKey + "=" + engineValue)
                + (investigation == null ? "" : ", investigation=" + investigation);
    }
}
