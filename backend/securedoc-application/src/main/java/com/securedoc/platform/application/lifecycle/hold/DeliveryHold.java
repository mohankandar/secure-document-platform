package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A hold on deliveries, set by LexaVault's Platform operations or by the customer's IT admin for its own entity. While
 * it covers a case, nothing of the case is delivered and its approver can't release it. Only someone in the role that
 * set it lifts it. Codes and ids only, never a value: the reason is a fixed code, never free text.
 *
 * @param scope       ALL cases; one ENTITY's cases; or the cases that started with one ENGINE value
 * @param tenantId    the entity, for ENTITY; null otherwise
 * @param engineKey   the engine choice's key (for example {@code clerk}), for ENGINE; null otherwise
 * @param engineValue the value, for ENGINE; null otherwise
 * @param investigation the leak investigation it belongs to, if any
 * @param setter        the role that set it, and so the only role that lifts it
 * @param reason        why it was set
 */
public record DeliveryHold(UUID id, Scope scope, TenantId tenantId, String engineKey, String engineValue,
                           UUID investigation, Instant setAt, String setBy, Setter setter, Reason reason) {

    public enum Scope { ALL, ENTITY, ENGINE }

    /** Who may set and lift holds. An IT admin holds only its own entity. */
    public enum Setter { PLATFORM_OPERATIONS, IT_ADMIN }

    /** Why a hold is set or lifted: fixed codes, so no document value can be typed into the record. */
    public enum Reason { SUSPECTED_LEAK, ENGINE_PROBLEM, CUSTOMER_REQUEST, MAINTENANCE, OTHER }

    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("[a-z0-9][a-z0-9.-]{0,63}");

    public DeliveryHold {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(setAt, "setAt");
        Objects.requireNonNull(setBy, "setBy");
        Objects.requireNonNull(setter, "setter");
        Objects.requireNonNull(reason, "reason");
        if (setter == Setter.IT_ADMIN && scope != Scope.ENTITY) {
            throw new IllegalArgumentException("An IT admin holds one entity's deliveries, never all or an engine's");
        }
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
                + (investigation == null ? "" : ", investigation=" + investigation)
                + ", setter=" + setter + ", reason=" + reason;
    }
}
